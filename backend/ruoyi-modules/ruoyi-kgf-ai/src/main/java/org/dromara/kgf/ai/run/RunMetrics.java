package org.dromara.kgf.ai.run;

import java.math.BigDecimal;

/**
 * 调用成功后写入 Run 记录的指标；tokensIn / tokensOut 存计费单位（约定见 AiCallRunner）。
 */
public record RunMetrics(String outputRef, Integer tokensIn, Integer tokensOut, BigDecimal costEst) {
}
