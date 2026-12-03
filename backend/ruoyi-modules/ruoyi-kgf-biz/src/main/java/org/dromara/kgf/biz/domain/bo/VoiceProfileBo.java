package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 创建个人音色的显式请求；requestId 由界面生成一次并在网络重试时复用。 */
@Data
public class VoiceProfileBo {
    private Long assetId;
    private Integer assetVersion;
    private String label;
    private Boolean externalConsentAccepted;
    private String consentPolicyVersion;
    private String requestId;
}
