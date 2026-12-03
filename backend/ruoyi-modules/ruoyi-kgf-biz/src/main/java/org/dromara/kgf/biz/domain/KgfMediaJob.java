package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.util.Date;

/** 真人资产处理记录；本地 inspection 仅证明媒体完整解码，不代表供应商生成完成。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_media_job")
public class KgfMediaJob extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private Long assetId;
    private Integer assetVersion;
    private String provider;
    private String stage;
    private String status;
    private String errorCode;
    private Integer retryCount;
    private Date startedAt;
    private Date finishedAt;
}
