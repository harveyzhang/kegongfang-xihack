package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.kgf.biz.domain.KgfChannel;
import org.dromara.kgf.biz.domain.bo.ChannelBo;
import org.dromara.kgf.biz.domain.vo.ChannelCreatedVo;
import org.dromara.kgf.biz.domain.vo.ChannelVo;
import org.dromara.kgf.biz.mapper.KgfChannelMapper;
import org.dromara.kgf.biz.support.Codes;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/** 分发渠道：达人（promoter）与网点（outlet）的列表与新建。 */
@Service
@RequiredArgsConstructor
public class KgfChannelService {

    static final Set<String> PLATFORMS = Set.of("douyin", "xiaohongshu", "shipinhao", "other");
    private static final int CODE_ATTEMPTS = 8;

    private final KgfChannelMapper channelMapper;

    public List<ChannelVo> list(String channelType) {
        return channelMapper.selectList(new LambdaQueryWrapper<KgfChannel>()
                .eq(StringUtils.isNotBlank(channelType), KgfChannel::getChannelType, channelType)
                .orderByAsc(KgfChannel::getChannelType)
                .orderByAsc(KgfChannel::getCreateTime)
                .orderByAsc(KgfChannel::getId))
            .stream().map(ChannelVo::from).toList();
    }

    /** 新建渠道并生成全局唯一的 8 位渠道码（唯一索引兜底，冲突时换码重试）。 */
    public ChannelCreatedVo create(ChannelBo bo) {
        if (bo == null) {
            throw new ServiceException("缺少渠道信息");
        }
        String type = bo.getChannelType() == null ? "" : bo.getChannelType().strip();
        if (!KgfChannel.PROMOTER.equals(type) && !KgfChannel.OUTLET.equals(type)) {
            throw new ServiceException("渠道类型只能是 promoter（达人）或 outlet（网点）");
        }
        String name = bo.getName() == null ? "" : bo.getName().strip();
        if (name.isEmpty()) {
            throw new ServiceException("请填写渠道名称");
        }
        if (name.length() > 100) {
            throw new ServiceException("渠道名称不能超过 100 个字");
        }
        String platform = null;
        if (KgfChannel.PROMOTER.equals(type)) {
            platform = bo.getPlatform() == null ? "" : bo.getPlatform().strip();
            if (!PLATFORMS.contains(platform)) {
                throw new ServiceException("达人渠道须选择平台：douyin、xiaohongshu、shipinhao 或 other");
            }
        }
        if (bo.getBindUserId() != null && bo.getBindUserId() <= 0) {
            throw new ServiceException("绑定账号不正确");
        }

        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            KgfChannel channel = new KgfChannel();
            channel.setChannelType(type);
            channel.setName(Texts.truncate(name, 100));
            channel.setPlatform(platform);
            channel.setBindUserId(bo.getBindUserId());
            channel.setCode(Codes.random());
            try {
                channelMapper.insert(channel);
                return new ChannelCreatedVo(channel.getId(), channel.getCode());
            } catch (DuplicateKeyException e) {
                // 渠道码撞了：换一个再试
            }
        }
        throw new ServiceException("生成渠道码失败，请重试");
    }
}
