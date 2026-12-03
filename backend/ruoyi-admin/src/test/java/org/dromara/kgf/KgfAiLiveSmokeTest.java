package org.dromara.kgf;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.oss.entity.UploadResult;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.tenant.helper.TenantHelper;
import org.dromara.kgf.ai.domain.KgfAiRun;
import org.dromara.kgf.ai.mapper.KgfAiRunMapper;
import org.dromara.kgf.ai.minimax.AsrClient;
import org.dromara.kgf.ai.minimax.ChatClient;
import org.dromara.kgf.ai.minimax.ImageClient;
import org.dromara.kgf.ai.minimax.AiApiException;
import org.dromara.kgf.ai.minimax.MusicClient;
import org.dromara.kgf.ai.minimax.SpeechClient;
import org.dromara.kgf.ai.minimax.VideoClient;
import org.dromara.kgf.ai.minimax.asr.AsrRequest;
import org.dromara.kgf.ai.minimax.asr.AsrResult;
import org.dromara.kgf.ai.minimax.chat.ChatMessage;
import org.dromara.kgf.ai.minimax.chat.ChatRequest;
import org.dromara.kgf.ai.minimax.chat.ChatResult;
import org.dromara.kgf.ai.minimax.image.ImageRequest;
import org.dromara.kgf.ai.minimax.image.ImageResult;
import org.dromara.kgf.ai.minimax.music.MusicRequest;
import org.dromara.kgf.ai.minimax.music.MusicResult;
import org.dromara.kgf.ai.minimax.speech.SpeechRequest;
import org.dromara.kgf.ai.minimax.speech.SpeechResult;
import org.dromara.kgf.ai.minimax.video.VideoRequest;
import org.dromara.kgf.ai.minimax.video.VideoTask;
import org.dromara.kgf.ai.run.AiCallMeta;
import org.dromara.kgf.ai.support.JsonBlock;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1 真实冒烟：六个 MiniMax 客户端各调用一次（写 kgf_ai_run），产物落盘到 KGF_SMOKE_DIR，并验证对象存储可写。
 * 只在 KGF_LIVE_SMOKE=true 时运行；默认 Key 为 Token Plan 订阅 Key（按刊例价扣套餐额度，6 秒 768P 视频约 3 元等值）。
 * 对话、语音合成、图片、对象存储必须成功；语音识别、视频、音乐依赖套餐权益，被拒时如实记录并标为跳过（计划2裁定 P2-R3）。
 */
@SpringBootTest
@Tag("dev")
@EnabledIfEnvironmentVariable(named = "KGF_LIVE_SMOKE", matches = "true")
class KgfAiLiveSmokeTest {

    private static final String TENANT = "000000";
    /** 产物目录：环境变量 KGF_SMOKE_DIR，其次系统属性 kgf.smoke.dir，默认系统临时目录下的 kgf-smoke。 */
    private static final Path OUT = Path.of(firstNonBlank(System.getenv("KGF_SMOKE_DIR"), System.getProperty("kgf.smoke.dir"),
        Path.of(System.getProperty("java.io.tmpdir"), "kgf-smoke").toString()));
    /** 套餐权益被拒的特征：HTTP 401 / 403 / 410，或错误码 1004、2049、2056；其余错误是客户端缺陷，必须让测试失败。 */
    private static final Set<Integer> REFUSAL_HTTP = Set.of(401, 403, 410);
    private static final Set<String> REFUSAL_CODES = Set.of("1004", "2049", "2056");

    @Autowired
    private ChatClient chatClient;
    @Autowired
    private SpeechClient speechClient;
    @Autowired
    private AsrClient asrClient;
    @Autowired
    private ImageClient imageClient;
    @Autowired
    private VideoClient videoClient;
    @Autowired
    private MusicClient musicClient;
    @Autowired
    private KgfAiRunMapper runMapper;

    @BeforeAll
    static void prepareOutputDir() throws IOException {
        Files.createDirectories(OUT);
    }

    @Test
    void chatReturnsParsableJsonAndWritesOneRun() throws IOException {
        long before = runs("smoke.chat");
        ChatResult result = TenantHelper.dynamic(TENANT, () -> chatClient.chat(AiCallMeta.scene("smoke.chat"),
            new ChatRequest(List.of(
                ChatMessage.system("你是职业培训课程编辑。只输出一个 JSON 对象，不要输出任何其它文字。"),
                ChatMessage.user("为虚构企业「示例连锁企业」的《门店开业前安全检查》写课程标题和 3 个要点，"
                    + "格式：{\"title\":\"…\",\"points\":[\"…\"]}")),
                0.2, 1024, false)));
        JsonNode json = new ObjectMapper().readTree(JsonBlock.extractObject(result.content()));
        assertTrue(json.hasNonNull("title"));
        assertTrue(json.path("points").isArray());
        write("smoke-chat.json", result.content().getBytes(StandardCharsets.UTF_8));
        assertEquals(before + 1, runs("smoke.chat"));
    }

    @Test
    void speechReturnsAudioWithSubtitles() {
        SpeechResult result = TenantHelper.dynamic(TENANT, () -> speechClient.synthesize(AiCallMeta.scene("smoke.speech"),
            SpeechRequest.of("欢迎来到课工坊。今天我们学习门店开业前的安全检查。", "zh")));
        assertTrue(result.audio().length > 1000);
        assertTrue(result.durationMs() > 0);
        assertFalse(result.subtitles().isEmpty());
        write("smoke-speech.mp3", result.audio());
        write("smoke-speech-subtitles.json", JsonUtils.toJsonString(result.subtitles()).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void asrTranscribesSynthesizedSpeech() {
        SpeechResult speech = TenantHelper.dynamic(TENANT, () -> speechClient.synthesize(AiCallMeta.scene("smoke.asr.source"),
            SpeechRequest.of("这门课适合门店店长和新员工。", "zh")));
        AsrResult result = orAbortIfRefused("asr", () -> TenantHelper.dynamic(TENANT,
            () -> asrClient.transcribe(AiCallMeta.scene("smoke.asr"),
                new AsrRequest(speech.audio(), "question.mp3", "audio/mpeg", "zh"))));
        assertTrue(result.text().contains("店长"), () -> "识别结果：" + result.text());
        assertTrue(result.durationSeconds() > 0);
        write("smoke-asr.txt", result.text().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void imageReturnsPicture() {
        ImageResult result = TenantHelper.dynamic(TENANT, () -> imageClient.generate(AiCallMeta.scene("smoke.image"),
            ImageRequest.of("亲和的职业培训讲师，半身像，扁平插画风格，纯色浅背景，正面微笑", "3:4")));
        byte[] image = result.images().get(0);
        assertTrue(image.length > 1000);
        write("smoke-image." + imageExt(image), image);
    }

    @Test
    void videoTaskSucceeds() throws InterruptedException {
        String taskId = orAbortIfRefused("video", () -> TenantHelper.dynamic(TENANT,
            () -> videoClient.create(AiCallMeta.scene("smoke.video"),
                VideoRequest.text("明亮整洁的连锁门店清晨开业前，店员按清单检查灭火器和安全通道，镜头平稳推进，写实风格", 6))));
        write("smoke-video-task.txt", taskId.getBytes(StandardCharsets.UTF_8));
        VideoTask task = TenantHelper.dynamic(TENANT, () -> videoClient.query(taskId));
        long deadline = System.currentTimeMillis() + Duration.ofMinutes(15).toMillis();
        while (!task.finished() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10_000);
            task = TenantHelper.dynamic(TENANT, () -> videoClient.query(taskId));
        }
        VideoTask last = task;
        assertTrue(last.succeeded(), () -> "视频任务未成功：" + last);
        write("smoke-video.mp4", TenantHelper.dynamic(TENANT, () -> videoClient.download(last)));
    }

    @Test
    void musicReturnsInstrumentalTrack() {
        MusicResult result = orAbortIfRefused("music", () -> TenantHelper.dynamic(TENANT,
            () -> musicClient.generate(AiCallMeta.scene("smoke.music"),
                new MusicRequest("轻快温暖的钢琴与弦乐纯音乐，适合职业培训课程背景，节奏舒缓，低存在感"))));
        assertTrue(result.audio().length > 1000);
        write("smoke-music.mp3", result.audio());
    }

    @Test
    void ossStoresArtifact() {
        UploadResult upload = OssFactory.instance()
            .uploadSuffix("kgf-smoke".getBytes(StandardCharsets.UTF_8), ".txt", "text/plain");
        assertNotNull(upload.getUrl());
        write("smoke-oss-url.txt", upload.getUrl().getBytes(StandardCharsets.UTF_8));
    }

    private long runs(String scene) {
        return TenantHelper.dynamic(TENANT, () -> runMapper.selectCount(
            Wrappers.<KgfAiRun>lambdaQuery().eq(KgfAiRun::getScene, scene)));
    }

    /**
     * 依赖套餐权益的能力（语音识别、视频、音乐）：被 MiniMax 拒绝时把错误写入 smoke-&lt;能力&gt;-error.txt 并标为跳过，不伪造成功。
     */
    private static <T> T orAbortIfRefused(String capability, Supplier<T> call) {
        try {
            return call.get();
        } catch (AiApiException e) {
            if (!REFUSAL_HTTP.contains(e.getHttpStatus()) && !REFUSAL_CODES.contains(e.getCode())) {
                throw e;
            }
            write("smoke-" + capability + "-error.txt", e.getMessage().getBytes(StandardCharsets.UTF_8));
            return Assumptions.abort(capability + " 不可用：" + e.getMessage());
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static void write(String name, byte[] bytes) {
        try {
            Files.write(OUT.resolve(name), bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String imageExt(byte[] image) {
        return (image[0] & 0xFF) == 0x89 && image[1] == 0x50 ? "png" : "jpg";
    }
}
