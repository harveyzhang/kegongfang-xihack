package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.kgf.biz.domain.vo.OrderVo;
import org.dromara.kgf.biz.domain.vo.SettlementVo;
import org.dromara.kgf.biz.service.KgfOrderService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** 订单与结算：订单列表、结算明细与 CSV 导出。金额一律是整数分。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf")
public class KgfOrderController {

    private final KgfOrderService orderService;

    @SaCheckPermission("kgf:order:list")
    @GetMapping("/order/list")
    public TableDataInfo<OrderVo> list(@RequestParam(value = "orderType", required = false) String orderType,
                                       @RequestParam(value = "courseId", required = false) Long courseId,
                                       PageQuery pageQuery) {
        return orderService.list(orderType, courseId, pageQuery);
    }

    @SaCheckPermission("kgf:order:list")
    @GetMapping("/order/{id}/settlements")
    public R<List<SettlementVo>> settlements(@PathVariable Long id) {
        return R.ok(orderService.settlements(id));
    }

    /** 结算 CSV（UTF-8 带 BOM）：每个订单每一方一行；orderType 不传导出全部。 */
    @SaCheckPermission("kgf:order:export")
    @GetMapping("/settlement/export")
    public ResponseEntity<byte[]> export(@RequestParam(value = "orderType", required = false) String orderType) {
        byte[] csv = orderService.exportCsv(orderType);
        String fileName = "kgf-settlements-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        return ResponseEntity.ok()
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
            .body(csv);
    }
}
