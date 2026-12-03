package org.dromara.kgf.ai.minimax;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MiniMax 账户音色目录。目录接口是只读元数据查询，不触发语音计费；密钥只由传输层读取。
 */
@Component
@RequiredArgsConstructor
public class VoiceCatalogClient {

    static final String PATH = "/v1/get_voice";

    private final MiniMaxTransport transport;

    public List<VoiceCatalogItem> list() {
        JsonNode root = transport.postJson(Capability.SPEECH, PATH, Map.of("voice_type", "all"));
        JsonNode base = root.path("base_resp");
        if (base.has("status_code") && base.path("status_code").asInt(0) != 0) {
            throw new AiApiException("VOICE_CATALOG_FAILED", 200,
                base.path("status_msg").asText("MiniMax 音色目录读取失败"), null, false);
        }
        List<VoiceCatalogItem> result = new ArrayList<>();
        append(result, root.path("system_voice"), "system");
        append(result, root.path("voice_cloning"), "voice_cloning");
        append(result, root.path("voice_generation"), "voice_generation");
        return result;
    }

    private static void append(List<VoiceCatalogItem> result, JsonNode items, String type) {
        if (!items.isArray()) {
            return;
        }
        for (JsonNode item : items) {
            String id = item.path("voice_id").asText("").trim();
            if (id.isEmpty() || result.stream().anyMatch(existing -> existing.id().equals(id))) {
                continue;
            }
            result.add(new VoiceCatalogItem(id, item.path("voice_name").asText(id).trim(), type));
        }
    }

    public record VoiceCatalogItem(String id, String label, String type) {
    }
}
