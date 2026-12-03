package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.biz.config.KgfOrderProperties;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.vo.TrackResultVo;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.dromara.kgf.biz.support.Texts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * 公开点击追踪：同一 session_id + track_code 只记一次；IP 与 UA 只存加盐 SHA-256。
 * 公开请求没有租户上下文，所以按追踪码找到链接后，用链接所属的租户写入点击。
 */
@Service
@RequiredArgsConstructor
public class KgfTrackService {

    static final int MAX_SESSION_LENGTH = 64;

    private final KgfDistLinkMapper linkMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfOrderProperties properties;

    public TrackResultVo track(String trackCode, String sessionId, String ip, String userAgent) {
        String code = normalizeCode(trackCode);
        String session = sessionId == null ? "" : sessionId.strip();
        if (code.isEmpty() || session.isEmpty() || session.length() > MAX_SESSION_LENGTH) {
            return new TrackResultVo(false);
        }
        KgfDistLink link = TenantHelper.ignore(() -> linkMapper.selectOne(
            new LambdaQueryWrapper<KgfDistLink>().eq(KgfDistLink::getTrackCode, code)));
        if (link == null) {
            return new TrackResultVo(false);
        }
        boolean counted = TenantHelper.dynamic(link.getTenantId(), () -> record(code, session, ip, userAgent));
        return new TrackResultVo(counted);
    }

    private boolean record(String code, String session, String ip, String userAgent) {
        long existing = clickMapper.selectCount(new LambdaQueryWrapper<KgfClickEvent>()
            .eq(KgfClickEvent::getTrackCode, code).eq(KgfClickEvent::getSessionId, session));
        if (existing > 0) {
            return false;
        }
        KgfClickEvent event = new KgfClickEvent();
        event.setTrackCode(code);
        event.setSessionId(session);
        event.setIpHash(hash(ip));
        event.setUaHash(hash(Texts.truncate(userAgent, 500)));
        try {
            clickMapper.insert(event);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    /** 加盐 SHA-256（小写十六进制）；没有值时为 null。 */
    String hash(String value) {
        return StringUtils.isBlank(value) ? null : LedgerCrypto.sha256Hex(properties.getTrackSalt() + "|" + value);
    }

    static String normalizeCode(String trackCode) {
        return trackCode == null ? "" : trackCode.strip().toUpperCase(Locale.ROOT);
    }
}
