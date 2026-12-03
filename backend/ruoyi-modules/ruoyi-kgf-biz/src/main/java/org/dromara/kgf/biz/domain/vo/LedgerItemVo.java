package org.dromara.kgf.biz.domain.vo;

/** 存证列表项（当前租户的课程发布与授权存证）：objectType 为 course / license，objectTitle 为课程名或授权说明。 */
public record LedgerItemVo(Long id, long seq, String objectType, Long objectId, String objectTitle, String contentHash,
                           String entryHash, String createdAt, String verifyUrl) {
}
