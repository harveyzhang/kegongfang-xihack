package org.dromara.kgf.biz.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/** 存证条目：全平台一条链，不带租户与审计列（application.yml 的 tenant.excludes 已列入）。 */
@Data
@TableName("kgf_ledger_entry")
public class KgfLedgerEntry implements Serializable {

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;
    private Long seq;
    private String objectType;
    private Long objectId;
    private String contentHash;
    private String prevHash;
    private String entryHash;
    private String signature;
    private Date createdAt;
}
