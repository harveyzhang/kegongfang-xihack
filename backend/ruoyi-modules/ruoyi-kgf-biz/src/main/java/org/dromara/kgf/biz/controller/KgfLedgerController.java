package org.dromara.kgf.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.kgf.biz.domain.vo.LedgerItemVo;
import org.dromara.kgf.biz.service.KgfLedgerQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 存证列表：当前租户的课程发布与授权存证，每条带核验页链接。 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/kgf/ledger")
public class KgfLedgerController {

    private final KgfLedgerQueryService ledgerQueryService;

    @SaCheckPermission("kgf:ledger:list")
    @GetMapping("/list")
    public TableDataInfo<LedgerItemVo> list(PageQuery pageQuery) {
        return ledgerQueryService.list(pageQuery);
    }
}
