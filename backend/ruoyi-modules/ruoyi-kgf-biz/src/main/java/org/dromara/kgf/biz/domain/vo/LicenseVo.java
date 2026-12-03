package org.dromara.kgf.biz.domain.vo;

/** 授权证书（公开）：verifyUrl 指向核验页 /p/verify/{ledgerEntryId}。 */
public record LicenseVo(String orderNo, String orderType, String courseTitle, String licensee, String scope,
                        String issuedAt, Long ledgerEntryId, String verifyUrl) {
}
