package org.dromara.kgf.biz.qa;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.support.LedgerCrypto;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 进程内短会话：容量、IP、时间、次数、预算和并发均由服务端控制；重启后旧会话失效。 */
@Component
public class QaSessionStore {
    private static final long TTL = 30 * 60_000L;
    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final KgfQaProperties props;
    private final String salt = UUID.randomUUID().toString();
    private final Clock clock;
    private int concurrent;

    @org.springframework.beans.factory.annotation.Autowired
    public QaSessionStore(KgfQaProperties props) { this(props, Clock.systemUTC()); }
    QaSessionStore(KgfQaProperties props, Clock clock) { this.props = props; this.clock = clock; }

    public static final class Session {
        public final String id = UUID.randomUUID().toString();
        public final Long courseId;
        public final String language;
        public final String tenantId;
        private final String ipHash;
        public final long expiresAt;
        private final ArrayDeque<Long> questions = new ArrayDeque<>();
        private final Map<String, String> segments = new LinkedHashMap<>();
        private final Map<String, Integer> speechAttempts = new LinkedHashMap<>();
        private BigDecimal reserved = BigDecimal.ZERO;
        private int totalQuestions;
        private int asrCalls;
        private boolean answering;
        private Session(Long courseId, String language, String tenantId, String ipHash, long now) {
            this.courseId = courseId; this.language = language; this.tenantId = tenantId; this.ipHash = ipHash; expiresAt = now + TTL;
        }
    }

    public synchronized Session create(Long courseId, String language, String tenantId, String ip) {
        long now = clock.millis();
        sessions.values().removeIf(session -> session.expiresAt <= now && !session.answering);
        String hash = hash(ip);
        if (sessions.size() >= Math.max(1, Math.min(1000, props.getMaxSessions()))) throw new ServiceException("问答会话已满，请稍后重试");
        if (sessions.values().stream().filter(session -> session.ipHash.equals(hash)).count() >= 3) throw new ServiceException("此网络的问答会话创建过多，请使用已有会话或稍后重试");
        Session session = new Session(courseId, language, tenantId, hash, now);
        sessions.put(session.id, session);
        return session;
    }

    public synchronized Session require(String token, Long courseId, String ip) {
        Session session = sessions.get(token);
        if (session == null || session.expiresAt <= clock.millis() || !session.courseId.equals(courseId) || !session.ipHash.equals(hash(ip))) {
            throw new ServiceException("问答会话已失效，请重新连接");
        }
        return session;
    }

    public synchronized Lease reserve(Session session, String operation, BigDecimal cost) {
        if (session.expiresAt <= clock.millis()) throw new ServiceException("问答会话已过期");
        if (concurrent >= Math.max(1, Math.min(8, props.getMaxConcurrent()))) throw new ServiceException("问答服务正忙，请稍后重试");
        BigDecimal budget = props.getSessionBudgetYuan();
        if (cost == null || cost.signum() <= 0 || budget == null || budget.signum() <= 0 || session.reserved.add(cost).compareTo(budget.min(BigDecimal.valueOf(5))) > 0) {
            throw new ServiceException("本次会话的费用额度已用完");
        }
        if ("ask".equals(operation)) {
            long since = clock.millis() - 60_000;
            List<Session> network = sessions.values().stream().filter(row -> row.ipHash.equals(session.ipHash)).toList();
            network.forEach(row -> { while (!row.questions.isEmpty() && row.questions.peekFirst() <= since) row.questions.removeFirst(); });
            if (network.stream().mapToInt(row -> row.questions.size()).sum() >= 6) throw new ServiceException("每分钟最多提问 6 次，请稍后重试");
            if (session.answering) throw new ServiceException("上一个回答尚未停止");
            if (session.totalQuestions >= 12) throw new ServiceException("本次会话已达到 12 问上限");
            session.questions.addLast(clock.millis()); session.totalQuestions++; session.answering = true;
        }
        if ("asr".equals(operation) && session.asrCalls++ >= 12) throw new ServiceException("本次会话语音识别次数已用完");
        session.reserved = session.reserved.add(cost);
        concurrent++;
        return new Lease(session, "ask".equals(operation));
    }

    public final class Lease implements AutoCloseable {
        private final Session session;
        private final boolean answer;
        private boolean closed;
        private Lease(Session session, boolean answer) { this.session = session; this.answer = answer; }
        @Override public void close() {
            synchronized (QaSessionStore.this) {
                if (closed) return;
                closed = true; concurrent--; if (answer) session.answering = false;
            }
        }
    }

    public synchronized String storeSegment(Session session, String text) {
        if (text.isBlank() || text.length() > 400) throw new ServiceException("回答片段无效");
        if (session.segments.size() >= 120) {
            String first = session.segments.keySet().iterator().next();
            session.segments.remove(first); session.speechAttempts.remove(first);
        }
        String id = UUID.randomUUID().toString(); session.segments.put(id, text); return id;
    }

    public synchronized String speechSegment(Session session, String id) {
        String text = session.segments.get(id);
        if (text == null) throw new ServiceException("回答片段已失效，请使用页面上已有文字");
        int attempts = session.speechAttempts.getOrDefault(id, 0);
        if (attempts >= 2) throw new ServiceException("此片段已达到朗读次数上限，文字仍可阅读");
        session.speechAttempts.put(id, attempts + 1); return text;
    }

    private String hash(String ip) { return LedgerCrypto.sha256Hex(salt + "|" + (ip == null ? "unknown" : ip)); }
}
