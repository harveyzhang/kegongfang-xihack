package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

import java.util.Date;

/** 本人授权记录；前端必须显式勾选后才可提交。 */
@Data
public class MediaConsentBo {

    private Long subjectId;
    private String scope;
    private String purpose;
    private Date expiresAt;
    private String policyVersion;
    private String evidenceHash;
}
