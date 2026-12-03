package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.kgf.biz.domain.bo.ChannelBo;
import org.dromara.kgf.biz.domain.vo.ChannelCreatedVo;
import org.dromara.kgf.biz.domain.vo.ChannelVo;
import org.dromara.kgf.biz.service.KgfChannelService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 分发渠道：达人与网点。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/channel")
public class KgfChannelController {

    private final KgfChannelService channelService;

    /** 渠道列表；channelType 取 promoter / outlet，不传返回全部。 */
    @SaCheckPermission("kgf:dist:list")
    @GetMapping("/list")
    public R<List<ChannelVo>> list(@RequestParam(value = "channelType", required = false) String channelType) {
        return R.ok(channelService.list(channelType));
    }

    /** 新建渠道，返回 id 与渠道码（网点码用于下单归因）。 */
    @SaCheckPermission("kgf:dist:add")
    @PostMapping
    public R<ChannelCreatedVo> create(@RequestBody ChannelBo bo) {
        return R.ok(channelService.create(bo));
    }
}
