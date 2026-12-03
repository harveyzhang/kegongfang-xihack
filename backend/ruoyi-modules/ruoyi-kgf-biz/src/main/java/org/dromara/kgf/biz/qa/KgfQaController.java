package org.dromara.kgf.biz.qa;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.utils.ServletUtils;
import org.dromara.common.ratelimiter.annotation.RateLimiter;
import org.dromara.common.ratelimiter.enums.LimitType;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/** 默认关闭的公开课程答疑；所有供应商请求前重新验证发布与资产授权。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/kgf/public/course/{courseId}/qa")
public class KgfQaController {
    private final KgfQaService service;
    public record SessionBo(String lang) { }
    public record AskBo(String sessionId, String question) { }
    public record SpeechBo(String sessionId, String segmentId) { }

    @GetMapping("/status")
    public R<KgfQaService.Availability> status() { return R.ok(service.availability()); }

    @RateLimiter(time = 60, count = 3, limitType = LimitType.IP)
    @PostMapping("/session")
    public R<Map<String, Object>> session(@PathVariable Long courseId, @RequestBody SessionBo bo) {
        var session = service.create(courseId, bo.lang(), networkPeer());
        return R.ok(Map.of("sessionId", session.id, "expiresAt", session.expiresAt));
    }

    @RateLimiter(time = 60, count = 6, limitType = LimitType.IP)
    @PostMapping("/stream")
    public ResponseEntity<SseEmitter> stream(@PathVariable Long courseId, @RequestBody AskBo bo) {
        var prepared = service.prepare(courseId, bo.sessionId(), bo.question(), networkPeer());
        var emitter = new SseEmitter(65_000L);
        var cancelled = new AtomicBoolean();
        emitter.onCompletion(() -> cancelled.set(true));
        emitter.onTimeout(() -> cancelled.set(true));
        emitter.onError(error -> cancelled.set(true));
        var heartbeat = Thread.ofVirtual().start(() -> {
            try {
                while (!cancelled.get()) { Thread.sleep(1000); emitter.send(SseEmitter.event().comment("keepalive")); }
            } catch (Exception ignored) { cancelled.set(true); }
        });
        Thread.ofVirtual().start(() -> {
            try {
                service.answer(prepared, (event, data) -> {
                    if (cancelled.get()) throw new CancellationException();
                    try { emitter.send(SseEmitter.event().name(event).data(data)); }
                    catch (Exception e) { cancelled.set(true); throw new CancellationException(); }
                }, cancelled::get);
            } catch (Exception error) {
                if (!cancelled.get()) {
                    try { emitter.send(SseEmitter.event().name("error").data(Map.of("message", "回答中断，已接收的文字保留，请稍后重试"))); }
                    catch (Exception ignored) { }
                }
            } finally { cancelled.set(true); heartbeat.interrupt(); emitter.complete(); }
        });
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore()).header("X-Accel-Buffering", "no").body(emitter);
    }

    @RateLimiter(time = 60, count = 6, limitType = LimitType.IP)
    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Map<String, String>> transcribe(@PathVariable Long courseId, @RequestParam String sessionId, @RequestPart MultipartFile file) {
        return R.ok(Map.of("text", service.transcribe(courseId, sessionId, file, networkPeer())));
    }

    @RateLimiter(time = 60, count = 24, limitType = LimitType.IP)
    @PostMapping("/speech")
    public ResponseEntity<byte[]> speech(@PathVariable Long courseId, @RequestBody SpeechBo bo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("audio/mpeg"))
            .body(service.speech(courseId, bo.sessionId(), bo.segmentId(), networkPeer()));
    }

    /** 默认只信任真实连接地址；匿名用户传入的 X-Forwarded-For 不能改变付费限额桶。 */
    private static String networkPeer() { return ServletUtils.getRequest().getRemoteAddr(); }
}
