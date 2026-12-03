package org.dromara.kgf.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.kgf.biz.domain.KgfClickEvent;
import org.dromara.kgf.biz.domain.KgfCourse;
import org.dromara.kgf.biz.domain.KgfDistLink;
import org.dromara.kgf.biz.domain.KgfKitClaim;
import org.dromara.kgf.biz.domain.KgfLesson;
import org.dromara.kgf.biz.domain.KgfMedia;
import org.dromara.kgf.biz.domain.KgfOrder;
import org.dromara.kgf.biz.domain.KgfTrainingKit;
import org.dromara.kgf.biz.mapper.KgfClickEventMapper;
import org.dromara.kgf.biz.mapper.KgfCourseMapper;
import org.dromara.kgf.biz.mapper.KgfDistLinkMapper;
import org.dromara.kgf.biz.mapper.KgfKitClaimMapper;
import org.dromara.kgf.biz.mapper.KgfLessonMapper;
import org.dromara.kgf.biz.mapper.KgfMediaMapper;
import org.dromara.kgf.biz.mapper.KgfOrderMapper;
import org.dromara.kgf.biz.mapper.KgfSourceDocMapper;
import org.dromara.kgf.biz.mapper.KgfTrainingKitMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.List;

/**
 * 课程的下架、重新上架与删除。
 * <ul>
 *   <li>下架：只有已发布的课程；公开页提示「课程已下架」，精选不再返回；存证条目、订单、结算全部保留，核验页仍可核验。</li>
 *   <li>重新上架：只有已下架的课程；不重新合成、不新增版本。</li>
 *   <li>删除：只允许 failed / review / offline 且没有任何订单的课程；删除课程、课节、媒体记录与存储对象、分发链接
 *       （及其点击）、实训包（及领取记录）和上传的资料原文。存证链条目永远不删除——这个类根本不碰存证表，
 *       核验页对已删除课程显示「课程已删除，存证记录永久保留」。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class KgfCourseLifecycle {

    /** 允许删除的状态。 */
    static final List<String> DELETABLE = List.of(KgfCourse.FAILED, KgfCourse.REVIEW, KgfCourse.OFFLINE);

    private final KgfCourseMapper courseMapper;
    private final KgfSourceDocMapper docMapper;
    private final KgfLessonMapper lessonMapper;
    private final KgfMediaMapper mediaMapper;
    private final KgfDistLinkMapper linkMapper;
    private final KgfClickEventMapper clickMapper;
    private final KgfOrderMapper orderMapper;
    private final KgfTrainingKitMapper kitMapper;
    private final KgfKitClaimMapper claimMapper;
    private final KgfMediaStore mediaStore;
    private final TransactionTemplate tx;

    public void offline(Long id) {
        KgfCourse course = require(id);
        if (!KgfCourse.PUBLISHED.equals(course.getStatus())) {
            throw new ServiceException("只有已发布的课程可以下架");
        }
        switchStatus(id, KgfCourse.PUBLISHED, KgfCourse.OFFLINE);
    }

    public void online(Long id) {
        KgfCourse course = require(id);
        if (!KgfCourse.OFFLINE.equals(course.getStatus())) {
            throw new ServiceException("只有已下架的课程可以重新上架");
        }
        switchStatus(id, KgfCourse.OFFLINE, KgfCourse.PUBLISHED);
    }

    public void delete(Long id) {
        KgfCourse course = require(id);
        String status = course.getStatus();
        if (KgfCourse.GENERATING.equals(status) || KgfCourse.PUBLISHING.equals(status)) {
            throw new ServiceException("课程正在" + (KgfCourse.GENERATING.equals(status) ? "生成" : "发布") + "中，不能删除，请等处理完成后再试");
        }
        if (KgfCourse.PUBLISHED.equals(status)) {
            throw new ServiceException("已发布的课程不能直接删除，请先下架");
        }
        if (!DELETABLE.contains(status)) {
            throw new ServiceException("当前状态不能删除");
        }
        rejectWhenOrdersExist(id);

        List<KgfMedia> media = mediaMapper.selectList(new LambdaQueryWrapper<KgfMedia>().eq(KgfMedia::getCourseId, id));
        List<String> trackCodes = linkMapper.selectList(new LambdaQueryWrapper<KgfDistLink>()
            .select(KgfDistLink::getTrackCode).eq(KgfDistLink::getCourseId, id))
            .stream().map(KgfDistLink::getTrackCode).toList();
        List<Long> kitIds = kitMapper.selectList(new LambdaQueryWrapper<KgfTrainingKit>()
            .select(KgfTrainingKit::getId).eq(KgfTrainingKit::getCourseId, id))
            .stream().map(KgfTrainingKit::getId).toList();

        tx.executeWithoutResult(txStatus -> {
            // 先用状态条件删课程本身：状态在检查之后变了（例如刚被上架）就一行也删不到，整个事务回滚
            int deleted = courseMapper.delete(new LambdaQueryWrapper<KgfCourse>()
                .eq(KgfCourse::getId, id).in(KgfCourse::getStatus, DELETABLE));
            if (deleted != 1) {
                throw new ServiceException("课程状态已变化，请刷新后重试");
            }
            rejectWhenOrdersExist(id);
            if (!kitIds.isEmpty()) {
                claimMapper.delete(new LambdaQueryWrapper<KgfKitClaim>().in(KgfKitClaim::getKitId, kitIds));
                kitMapper.delete(new LambdaQueryWrapper<KgfTrainingKit>().eq(KgfTrainingKit::getCourseId, id));
            }
            if (!trackCodes.isEmpty()) {
                clickMapper.delete(new LambdaQueryWrapper<KgfClickEvent>().in(KgfClickEvent::getTrackCode, trackCodes));
                linkMapper.delete(new LambdaQueryWrapper<KgfDistLink>().eq(KgfDistLink::getCourseId, id));
            }
            mediaMapper.delete(new LambdaQueryWrapper<KgfMedia>().eq(KgfMedia::getCourseId, id));
            lessonMapper.delete(new LambdaQueryWrapper<KgfLesson>().eq(KgfLesson::getCourseId, id));
            if (course.getSourceDocId() != null) {
                docMapper.deleteById(course.getSourceDocId());
            }
        });

        // 事务提交之后再清存储对象；失败只告警（孤儿对象不影响业务）
        media.stream().map(KgfMedia::getObjectKey).filter(key -> key != null && !key.isBlank())
            .forEach(mediaStore::deleteQuietly);
    }

    private void rejectWhenOrdersExist(Long courseId) {
        long orders = orderMapper.selectCount(new LambdaQueryWrapper<KgfOrder>().eq(KgfOrder::getCourseId, courseId));
        if (orders > 0) {
            throw new ServiceException("课程已有 " + orders + " 笔订单，不能删除：订单、结算与存证记录需要永久保留，可以改为下架");
        }
    }

    private void switchStatus(Long id, String from, String to) {
        int updated = courseMapper.update(null, new LambdaUpdateWrapper<KgfCourse>()
            .eq(KgfCourse::getId, id)
            .eq(KgfCourse::getStatus, from)
            .set(KgfCourse::getStatus, to)
            .set(KgfCourse::getUpdateTime, new Date()));
        if (updated != 1) {
            throw new ServiceException("课程状态已变化，请刷新后重试");
        }
    }

    private KgfCourse require(Long id) {
        KgfCourse course = id == null ? null : courseMapper.selectById(id);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        return course;
    }
}
