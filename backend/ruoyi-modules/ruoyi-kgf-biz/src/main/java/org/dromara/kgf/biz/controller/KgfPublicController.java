package org.dromara.kgf.biz.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.utils.ServletUtils;
import org.dromara.common.ratelimiter.annotation.RateLimiter;
import org.dromara.common.ratelimiter.enums.LimitType;
import org.dromara.kgf.biz.domain.bo.PlaceOrderBo;
import org.dromara.kgf.biz.domain.bo.TrackBo;
import org.dromara.kgf.biz.domain.vo.FeaturedVo;
import org.dromara.kgf.biz.domain.vo.LicenseVo;
import org.dromara.kgf.biz.domain.vo.OrderResultVo;
import org.dromara.kgf.biz.domain.vo.PublicCourseVo;
import org.dromara.kgf.biz.domain.vo.TrackResultVo;
import org.dromara.kgf.biz.domain.vo.VerifyVo;
import org.dromara.kgf.biz.service.KgfOrderService;
import org.dromara.kgf.biz.service.KgfPublicService;
import org.dromara.kgf.biz.service.KgfTrackService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


/**
 * 课工坊免登录接口；路径已在 security.excludes 中放行。只读已发布数据，带限流。
 * 媒体支持 Range 请求（手机浏览器播放音频需要），由 Spring 对 Resource 响应自动处理。
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/public")
public class KgfPublicController {

    private final KgfPublicService publicService;
    private final KgfTrackService trackService;
    private final KgfOrderService orderService;

    @GetMapping("/ping")
    public R<String> ping() {
        return R.ok("pong", "kgf-ok");
    }

    /** 首页「体验数字人课程」要跳转的课程；还没有已发布课程时 data 为 null。 */
    @RateLimiter(time = 60, count = 120, limitType = LimitType.IP)
    @GetMapping("/course/featured")
    public R<FeaturedVo> featured() {
        return R.ok(publicService.featured());
    }

    /** 数字人课程页数据；lang 取 zh / en / ja（默认 zh）。 */
    @RateLimiter(time = 60, count = 120, limitType = LimitType.IP)
    @GetMapping("/course/{id}")
    public R<PublicCourseVo> course(@PathVariable Long id, @RequestParam(value = "lang", required = false) String lang) {
        return R.ok(publicService.course(id, lang));
    }

    /** 语音与形象的字节流；仅限已发布课程的语音与预设形象，其余返回 404。 */
    @RateLimiter(time = 60, count = 600, limitType = LimitType.IP)
    @GetMapping("/media/{mediaId}")
    public ResponseEntity<Resource> media(@PathVariable Long mediaId) {
        KgfPublicService.MediaPayload payload = publicService.media(mediaId);
        if (payload == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(payload.contentType()))
            .cacheControl(CacheControl.noStore())
            .body(new ByteArrayResource(payload.bytes()));
    }

    /** 存证核验：内容哈希、整链、签名三项检查。 */
    @RateLimiter(time = 60, count = 120, limitType = LimitType.IP)
    @GetMapping("/verify/{entryId}")
    public R<VerifyVo> verify(@PathVariable Long entryId) {
        return R.ok(publicService.verify(entryId));
    }

    /** 点击追踪：同一会话同一追踪码只记一次；IP 与 UA 只存加盐哈希。追踪码无效或重复时 counted 为 false。 */
    @RateLimiter(time = 60, count = 120, limitType = LimitType.IP)
    @PostMapping("/track")
    public R<TrackResultVo> track(@RequestBody TrackBo bo) {
        return R.ok(trackService.track(bo.getTrackCode(), bo.getSessionId(), ServletUtils.getClientIP(),
            ServletUtils.getRequest().getHeader("User-Agent")));
    }

    /** 下单（模拟已付）：归因、四方分账；授权类订单同时写存证条目（object_type=license）。 */
    @RateLimiter(time = 60, count = 30, limitType = LimitType.IP)
    @PostMapping("/order")
    public R<OrderResultVo> order(@RequestBody PlaceOrderBo bo) {
        return R.ok(orderService.placeOrder(bo));
    }

    /** 授权证书数据；只有授权类订单有证书。 */
    @RateLimiter(time = 60, count = 120, limitType = LimitType.IP)
    @GetMapping("/license/{orderNo}")
    public R<LicenseVo> license(@PathVariable String orderNo) {
        return R.ok(orderService.license(orderNo));
    }
}
