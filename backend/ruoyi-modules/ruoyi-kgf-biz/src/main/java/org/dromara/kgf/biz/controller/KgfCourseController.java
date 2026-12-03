package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.kgf.biz.domain.bo.PublishBo;
import org.dromara.kgf.biz.domain.bo.UpdateLessonsBo;
import org.dromara.kgf.biz.domain.vo.CourseDetailVo;
import org.dromara.kgf.biz.domain.vo.CourseIdVo;
import org.dromara.kgf.biz.domain.vo.CourseListVo;
import org.dromara.kgf.biz.domain.vo.CourseProgressVo;
import org.dromara.kgf.biz.domain.vo.MediaCheckVo;
import org.dromara.kgf.biz.domain.vo.TamperVo;
import org.dromara.kgf.biz.domain.vo.VoicePreviewVo;
import org.dromara.kgf.biz.service.KgfCourseLifecycle;
import org.dromara.kgf.biz.service.KgfCourseService;
import org.dromara.kgf.biz.support.DocumentTextExtractor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** 课程后台接口：创建（上传资料或粘贴文本）、列表、详情、进度、审核编辑、发布、下架 / 上架 / 删除。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/course")
public class KgfCourseController {

    /** 上传文件大小上限（字节）；文本资料远小于此。 */
    private static final long MAX_FILE_BYTES = DocumentTextExtractor.MAX_BINARY_BYTES;

    private final KgfCourseService courseService;
    private final KgfCourseLifecycle lifecycle;

    /** 上传资料并开始生成：multipart 的 file（.md / .txt / .docx / .pdf）或 text，加 title。 */
    @SaCheckPermission("kgf:course:add")
    @PostMapping("/generate")
    public R<CourseIdVo> generate(@RequestParam(value = "file", required = false) MultipartFile file,
                                  @RequestParam(value = "text", required = false) String text,
                                  @RequestParam(value = "title", required = false) String title,
                                  @RequestParam(value = "avatarMediaId", required = false) Long avatarMediaId,
                                  @RequestParam(value = "voiceId", required = false) String voiceId) throws IOException {
        String content = text;
        String fileName = null;
        if (file != null && !file.isEmpty()) {
            fileName = file.getOriginalFilename();
            content = extractFile(file);
        }
        if (content == null || content.isBlank()) {
            throw new ServiceException("请上传资料文件或粘贴文本");
        }
        return R.ok(new CourseIdVo(courseService.createAndStart(title, fileName, content, avatarMediaId, voiceId)));
    }

    /** 只提取原文供用户检查，不调用模型、不创建课程。 */
    @SaCheckPermission("kgf:course:add")
    @PostMapping("/source-preview")
    public R<SourcePreview> sourcePreview(@RequestParam("file") MultipartFile file) throws IOException {
        String text = extractFile(file);
        return R.ok(new SourcePreview(text, text.length()));
    }

    public record SourcePreview(String text, int characters) { }

    private static String extractFile(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new ServiceException("请选择非空资料文件");
        if (file.getSize() > MAX_FILE_BYTES) throw new ServiceException("文件过大，请控制在 10 MB 以内");
        try {
            return DocumentTextExtractor.extract(file.getOriginalFilename(), file.getBytes());
        } catch (IllegalArgumentException e) {
            throw new ServiceException(e.getMessage());
        }
    }

    @SaCheckPermission("kgf:course:list")
    @GetMapping("/list")
    public TableDataInfo<CourseListVo> list(@RequestParam(value = "status", required = false) String status,
                                            PageQuery pageQuery) {
        return courseService.list(status, pageQuery);
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/{id}")
    public R<CourseDetailVo> detail(@PathVariable Long id) {
        return R.ok(courseService.detail(id));
    }

    @SaCheckPermission("kgf:course:query")
    @GetMapping("/{id}/progress")
    public R<CourseProgressVo> progress(@PathVariable Long id) {
        return R.ok(courseService.progress(id));
    }

    /** 审核编辑：只改中文课节（标题、讲稿、知识点、测验）与讲师形象。 */
    @SaCheckPermission("kgf:course:edit")
    @PutMapping("/{id}/lessons")
    public R<Void> updateLessons(@PathVariable Long id, @RequestBody UpdateLessonsBo bo) {
        courseService.updateLessons(id, bo);
        return R.ok();
    }

    /** 确认发布：flagged 的课程须带 confirmFlagged=true；阻断级合规问题一律拒绝。异步执行，前端轮询 progress。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/publish")
    public R<Void> publish(@PathVariable Long id, @RequestBody(required = false) PublishBo bo) {
        courseService.publish(id, bo);
        return R.ok();
    }

    /** 篡改演示：on=true 改动第 1 课讲稿首字（核验失败），on=false 还原（核验通过）。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/tamper-demo")
    public R<TamperVo> tamperDemo(@PathVariable Long id, @RequestParam("on") boolean on) {
        return R.ok(new TamperVo(courseService.tamper(id, on)));
    }

    /** 语音自检：对已有语音重新核对字节与识别回测，不重新合成；同步返回，约需一分钟。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/media/check")
    public R<List<MediaCheckVo>> checkMedia(@PathVariable Long id) {
        return R.ok(courseService.checkMedia(id));
    }

    /** 生成几秒试听音频；只允许待审核课程，结果不写正式课程媒体。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/voice-preview")
    public R<VoicePreviewVo> voicePreview(@PathVariable Long id,
                                          @RequestParam String lang,
                                          @RequestParam String voiceId,
                                          @RequestParam(value = "text", required = false) String text) {
        return R.ok(courseService.previewVoice(id, lang, voiceId, text));
    }

    /** 确认最近一次试听；确认后发布接口才会启动全量语音合成。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/voice-preview/confirm")
    public R<Void> confirmVoicePreview(@PathVariable Long id,
                                       @RequestParam String lang,
                                       @RequestParam String voiceId,
                                       @RequestParam String fingerprint) {
        courseService.confirmVoicePreview(id, lang, voiceId, fingerprint);
        return R.ok();
    }

    /** 下架：已发布 → 已下架。公开页提示「课程已下架」，不再精选；存证、订单、结算全部保留，核验页仍可核验。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/offline")
    public R<Void> offline(@PathVariable Long id) {
        lifecycle.offline(id);
        return R.ok();
    }

    /** 重新上架：已下架 → 已发布；不重新合成、不新增版本。 */
    @SaCheckPermission("kgf:course:publish")
    @PostMapping("/{id}/online")
    public R<Void> online(@PathVariable Long id) {
        lifecycle.online(id);
        return R.ok();
    }

    /** 删除：只允许 failed / review / offline 且没有任何订单的课程；存证链条目永不删除。 */
    @SaCheckPermission("kgf:course:remove")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        lifecycle.delete(id);
        return R.ok();
    }
}
