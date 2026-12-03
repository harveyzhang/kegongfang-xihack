package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfLedgerEntry;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.vo.LedgerItemVo;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfLedgerEntryMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 存证列表（后台「存证」菜单）：当前租户的课程发布存证与授权存证，最新在前，每条带核验页链接。
 * 存证链是全平台一条且不带租户，归属由条目指向的课程或订单决定。课程被删除后它的存证条目仍在链上
 * （永久保留，核验页可查），但在这个列表里无从归属，不再显示。
 */
@Service
@RequiredArgsConstructor
public class KgfLedgerQueryService {

    private final KgfLedgerEntryMapper entryMapper;
    private final KgfCourseMapper courseMapper;
    private final KgfOrderMapper orderMapper;

    public TableDataInfo<LedgerItemVo> list(PageQuery pageQuery) {
        Map<Long, String> courseTitles = new HashMap<>();
        courseMapper.selectList(new LambdaQueryWrapper<KgfCourse>().select(KgfCourse::getId, KgfCourse::getTitle))
            .forEach(c -> courseTitles.put(c.getId(), c.getTitle()));
        Map<Long, KgfOrder> licenseOrders = new HashMap<>();
        orderMapper.selectList(new LambdaQueryWrapper<KgfOrder>()
                .select(KgfOrder::getId, KgfOrder::getOrderNo, KgfOrder::getCourseTitle, KgfOrder::getBuyerName)
                .isNotNull(KgfOrder::getLedgerEntryId))
            .forEach(o -> licenseOrders.put(o.getId(), o));
        if (courseTitles.isEmpty() && licenseOrders.isEmpty()) {
            return new TableDataInfo<>(List.of(), 0);
        }

        LambdaQueryWrapper<KgfLedgerEntry> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> {
            if (!courseTitles.isEmpty()) {
                w.nested(c -> c.eq(KgfLedgerEntry::getObjectType, KgfPublishPipeline.OBJECT_TYPE)
                    .in(KgfLedgerEntry::getObjectId, courseTitles.keySet()));
            }
            if (!licenseOrders.isEmpty()) {
                if (!courseTitles.isEmpty()) {
                    w.or();
                }
                w.nested(l -> l.eq(KgfLedgerEntry::getObjectType, KgfOrderService.LICENSE_OBJECT_TYPE)
                    .in(KgfLedgerEntry::getObjectId, licenseOrders.keySet()));
            }
        });
        wrapper.orderByDesc(KgfLedgerEntry::getSeq);
        Page<KgfLedgerEntry> page = entryMapper.selectPage(pageQuery.build(), wrapper);

        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        List<LedgerItemVo> rows = page.getRecords().stream().map(e -> new LedgerItemVo(e.getId(), e.getSeq(), e.getObjectType(),
            e.getObjectId(), title(e, courseTitles, licenseOrders), e.getContentHash(), e.getEntryHash(),
            e.getCreatedAt() == null ? "" : time.format(e.getCreatedAt()), "/p/verify/" + e.getId())).toList();
        return new TableDataInfo<>(rows, page.getTotal());
    }

    private static String title(KgfLedgerEntry entry, Map<Long, String> courseTitles, Map<Long, KgfOrder> licenseOrders) {
        if (KgfOrderService.LICENSE_OBJECT_TYPE.equals(entry.getObjectType())) {
            KgfOrder order = licenseOrders.get(entry.getObjectId());
            return order == null ? "" : "授权证书 · " + order.getCourseTitle() + " · " + order.getBuyerName();
        }
        return courseTitles.getOrDefault(entry.getObjectId(), "");
    }
}
