package org.dromara.kgf.biz.domain.vo;

import org.dromara.kgf.biz.domain.KgfLedgerEntry;

import java.text.SimpleDateFormat;

/**
 * 核验结果：三项检查（内容哈希、整链、签名）全部通过才 passed。
 * entry.createdAt 带毫秒（yyyy-MM-dd HH:mm:ss.SSS），createdAtMillis 是同一时刻的毫秒时间戳，复算 entry_hash 用它。
 * <p>
 * courseStatus 说明存证对象当前的状态：published（正常）、offline（课程已下架，仍可核验）、
 * deleted（课程已删除，内容无法复算，contentHash 为 false，但链与签名仍可核验；存证记录永久保留）；
 * 授权存证（objectType=license）为 license，此时 licenseOrderNo 是订单号（证书页 /p/license/{orderNo}），courseTitle 是授权的课程名。
 * note 是页面可直接展示的说明，没有则为空串。
 */
public record VerifyVo(EntryVo entry, ChecksVo checks, boolean passed, String courseTitle, String publicKey,
                       String courseStatus, String note, String licenseOrderNo) {

    public static final String STATUS_PUBLISHED = "published";
    public static final String STATUS_OFFLINE = "offline";
    public static final String STATUS_DELETED = "deleted";
    public static final String STATUS_LICENSE = "license";
    public static final String NOTE_OFFLINE = "课程已下架";
    public static final String NOTE_DELETED = "课程已删除，存证记录永久保留";

    public record EntryVo(Long seq, String objectType, Long objectId, String contentHash, String prevHash,
                          String entryHash, String signature, String createdAt, Long createdAtMillis) {

        public static EntryVo from(KgfLedgerEntry e) {
            String text = e.getCreatedAt() == null ? ""
                : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(e.getCreatedAt());
            return new EntryVo(e.getSeq(), e.getObjectType(), e.getObjectId(), e.getContentHash(), e.getPrevHash(),
                e.getEntryHash(), e.getSignature(), text, e.getCreatedAt() == null ? null : e.getCreatedAt().getTime());
        }
    }

    public record ChecksVo(boolean contentHash, boolean chain, boolean signature) {
    }
}
