package org.dromara.kgf.biz.domain.bo;

import lombok.Data;

/** 第一阶段只登记上传适配器提供的元数据，不接收媒体二进制。 */
@Data
public class MediaAssetBo {

    private String kind;
    private String displayName;
    private String objectKey;
    private String contentType;
    private String sha256;
}
