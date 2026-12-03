package org.dromara.kgf.biz.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.TreeMap;

/**
 * 授权内容的规范化 JSON（键按字典序、UTF-8、无多余空白）：订单快照里的 license_json 原文，也是写进存证条目的内容。
 * 它的 SHA-256 就是存证的 content_hash；核验时对订单保存的原文重算即可，不依赖之后可能变化的课程或配置。
 */
public final class LicenseContent {

    public static final String ORG_SCOPE = "机构授权：被授权机构可在其门店与内部培训中使用本课程（演示规则）";
    public static final String COMMERCIAL_SCOPE = "商用授权：被授权方可在商业培训与再分发场景中使用本课程（演示规则）";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private LicenseContent() {
    }

    /** 授权范围说明；只有机构授权与商用授权有。 */
    public static String scope(String orderType) {
        return switch (orderType) {
            case "org_license" -> ORG_SCOPE;
            case "commercial_license" -> COMMERCIAL_SCOPE;
            default -> throw new IllegalArgumentException("不是授权类订单：" + orderType);
        };
    }

    /** 授权内容原文里的订单号、类型、课程、被授权方与金额是否与订单当前字段一致（防订单行被改而原文没变）。 */
    public static boolean matches(String licenseJson, String orderNo, String orderType, long courseId, String licensee,
                                  long amountFen) {
        try {
            JsonNode node = MAPPER.readTree(licenseJson);
            return orderNo != null && orderNo.equals(node.path("orderNo").asText(null))
                && orderType != null && orderType.equals(node.path("orderType").asText(null))
                && String.valueOf(courseId).equals(node.path("courseId").asText(null))
                && licensee != null && licensee.equals(node.path("licensee").asText(null))
                && node.path("amountFen").isNumber() && node.path("amountFen").asLong() == amountFen;
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    public static String json(String orderNo, String orderType, long courseId, String courseTitle, int courseVersion,
                              String licensee, String scope, long amountFen, long issuedAtMillis) {
        Map<String, Object> root = new TreeMap<>();
        root.put("orderNo", orderNo);
        root.put("orderType", orderType);
        root.put("courseId", String.valueOf(courseId));
        root.put("courseTitle", courseTitle == null ? "" : courseTitle);
        root.put("courseVersion", courseVersion);
        root.put("licensee", licensee);
        root.put("scope", scope);
        root.put("amountFen", amountFen);
        root.put("issuedAt", issuedAtMillis);
        try {
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("授权内容无法序列化", e);
        }
    }
}
