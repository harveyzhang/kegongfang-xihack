package org.dromara.kgf.ai.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.tenant.core.TenantEntity;

import java.math.BigDecimal;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kgf_ai_run")
public class KgfAiRun extends TenantEntity {

    @TableId(value = "id")
    private Long id;
    private String scene;
    private String tplKey;
    private Integer tplVersion;
    private String model;
    private Integer inputChars;
    private String outputRef;
    private Long latencyMs;
    private Integer tokensIn;
    private Integer tokensOut;
    /** 估算费用，单位：元（DECIMAL(12,4)，仅为估算）；「金额单位分」只适用于订单与结算金额，不适用于 AI 成本估算。 */
    private BigDecimal costEst;
    private String status;
    private String errorMsg;
}
