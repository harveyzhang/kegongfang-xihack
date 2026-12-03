package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * MiniMax 声音复刻接口。仅负责供应商契约，不代替本人授权、媒体解码、任务持久化或费用门禁。
 * 有副作用的请求均只提交一次；TIMEOUT、IO、5xx 或异常回执须由业务层按结果不明核对。
 * 官方契约：https://platform.minimax.cn/docs/api-reference/voice-cloning-clone
 */
@Component
@RequiredArgsConstructor
public class VoiceCloneClient {

    /** 按十进制 20 MB 设保守上限；上层仍须解码确认格式及 10 秒至 5 分钟的真实时长。 */
    private static final int MAX_AUDIO_BYTES = 20_000_000;
    private static final Pattern VOICE_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{6,254}[A-Za-z0-9]");
    private static final Pattern FILE_ID = Pattern.compile("[1-9][0-9]{0,18}");

    private final MiniMaxTransport transport;

    /** 上传复刻原音，不接收外部文件名或 URL，也不声称已验证音频内容及授权。 */
    public long uploadCloneAudio(byte[] audio, String contentType) {
        if (audio == null || audio.length == 0 || audio.length > MAX_AUDIO_BYTES) {
            throw new IllegalArgumentException("复刻音频须为非空文件，大小不超过 20 MB");
        }
        String extension;
        String mime;
        switch (contentType == null ? "" : contentType) {
            case "audio/mpeg" -> {
                extension = "mp3";
                mime = "audio/mpeg";
            }
            case "audio/mp4", "audio/x-m4a" -> {
                extension = "m4a";
                mime = "audio/mp4";
            }
            case "audio/wav", "audio/x-wav" -> {
                extension = "wav";
                mime = "audio/wav";
            }
            default -> throw new IllegalArgumentException("复刻音频只支持 MP3、M4A、WAV");
        }
        JsonNode root = transport.postMultipartOnce(Capability.SPEECH, "/v1/files/upload",
            Map.of("purpose", "voice_clone"), "file", "clone-input." + extension, mime, audio, Map.of());
        requireSuccess(root);
        JsonNode file = root.path("file");
        if (file.has("purpose") && !"voice_clone".equals(file.path("purpose").asText())) {
            throw badResponse(root, "上传回执的文件用途不匹配");
        }
        return uploadedFileId(root, file.path("file_id"));
    }

    /**
     * 仅复刻，不传 text/model，避免隐式触发付费试听。返回请求中的音色 ID 和成功回执，
     * 不表示音色已激活或已试听；官方响应不要求返回 voice_id。
     */
    public CloneReceipt cloneVoice(long fileId, String voiceId) {
        if (fileId <= 0) throw new IllegalArgumentException("复刻音频 fileId 必须为正整数");
        requireVoiceId(voiceId);
        JsonNode root = transport.postJsonOnce(Capability.SPEECH, "/v1/voice_clone",
            Map.of("file_id", fileId, "voice_id", voiceId));
        requireSuccess(root);
        if (root.has("voice_id")) requireMatchingVoiceId(root, voiceId);
        validateSensitiveResult(root);
        return new CloneReceipt(voiceId);
    }

    /**
     * 只查询已激活的克隆音色目录。官方说明新克隆须正式用于一次 TTS 才可查询；
     * false 仅表示尚未列出，不能据此判定克隆失败、资源不存在或可以安全重建。
     */
    public boolean isListedClonedVoice(String voiceId) {
        requireVoiceId(voiceId);
        JsonNode root = transport.postJson(Capability.SPEECH, "/v1/get_voice", Map.of("voice_type", "voice_cloning"));
        requireSuccess(root);
        JsonNode voices = root.path("voice_cloning");
        if (!voices.isArray()) throw badResponse(root, "克隆音色目录不是数组");
        boolean found = false;
        for (JsonNode voice : voices) {
            JsonNode id = voice.path("voice_id");
            if (!id.isTextual() || id.asText().isBlank()) throw badResponse(root, "克隆音色目录缺少有效 ID");
            found |= voiceId.equals(id.asText());
        }
        return found;
    }

    /** 仅删除克隆音色；调用方必须先验证租户/本人归属。删除后该 ID 不可再次使用。 */
    public void deleteClonedVoice(String voiceId) {
        requireVoiceId(voiceId);
        JsonNode root = transport.postJsonOnce(Capability.SPEECH, "/v1/delete_voice",
            Map.of("voice_type", "voice_cloning", "voice_id", voiceId));
        requireSuccess(root);
        requireMatchingVoiceId(root, voiceId);
    }

    /** 删除复刻原音文件；调用方须验证归属，结果不明时保留原 fileId，不自动重发。 */
    public void deleteCloneFile(long fileId) {
        if (fileId <= 0) throw new IllegalArgumentException("复刻音频 fileId 必须为正整数");
        JsonNode root = transport.postJsonOnce(Capability.SPEECH, "/v1/files/delete",
            Map.of("file_id", fileId, "purpose", "voice_clone"));
        requireSuccess(root);
        JsonNode deletedId = root.path("file_id");
        if (!deletedId.isIntegralNumber() || !deletedId.canConvertToLong() || deletedId.longValue() != fileId) {
            throw badResponse(root, "文件删除回执 ID 无效或与请求不匹配");
        }
    }

    /** 成功请求的指定 ID；不代表目录可见、试听确认或业务可用状态。 */
    public record CloneReceipt(String voiceId) { }

    private static void requireVoiceId(String voiceId) {
        if (voiceId == null || !VOICE_ID.matcher(voiceId).matches()) {
            throw new IllegalArgumentException("音色 ID 须为 8–256 位，字母开头、字母或数字结尾，仅允许字母、数字、-、_");
        }
    }

    private static void requireSuccess(JsonNode root) {
        JsonNode code = root == null ? null : root.path("base_resp").path("status_code");
        if (root == null || !root.isObject() || code == null || !code.isIntegralNumber()
            || !code.canConvertToLong() || code.longValue() != 0) {
            throw badResponse(root, "供应商未返回明确的成功状态");
        }
    }

    private static long uploadedFileId(JsonNode root, JsonNode id) {
        if (!id.isIntegralNumber() && !id.isTextual()) throw badResponse(root, "上传回执缺少有效文件 ID");
        String value = id.asText();
        if (!FILE_ID.matcher(value).matches()) throw badResponse(root, "上传回执的文件 ID 无效");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw badResponse(root, "上传回执的文件 ID 超出范围");
        }
    }

    private static void requireMatchingVoiceId(JsonNode root, String expectedId) {
        JsonNode id = root.path("voice_id");
        if (!id.isTextual() || !expectedId.equals(id.asText())) throw badResponse(root, "音色回执 ID 与请求不匹配");
    }

    private static void validateSensitiveResult(JsonNode root) {
        JsonNode sensitive = root.get("input_sensitive");
        boolean rejected = false;
        if (sensitive != null && sensitive.isBoolean()) {
            rejected = sensitive.booleanValue();
        } else if (sensitive != null && sensitive.isObject()) {
            rejected = sensitiveType(root, sensitive.path("type"));
        } else if (sensitive != null) {
            throw badResponse(root, "复刻风控回执格式无效");
        }
        if (root.has("input_sensitive_type")) rejected |= sensitiveType(root, root.path("input_sensitive_type"));
        if (rejected) throw new AiApiException("VOICE_CLONE_REJECTED", 200,
            "复刻音频未通过供应商风控", traceId(root), false);
    }

    private static boolean sensitiveType(JsonNode root, JsonNode type) {
        if (!type.isIntegralNumber() || !type.canConvertToInt() || type.intValue() < 0 || type.intValue() > 7) {
            throw badResponse(root, "复刻风控类型无效");
        }
        return type.intValue() != 0;
    }

    private static AiApiException badResponse(JsonNode root, String detail) {
        return new AiApiException("BAD_RESPONSE", 200, detail, traceId(root), false);
    }

    private static String traceId(JsonNode root) {
        return root != null && root.path("trace_id").isTextual() ? root.path("trace_id").asText() : null;
    }
}
