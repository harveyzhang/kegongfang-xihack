import type { CourseStatus } from '@/api/kgf/types';

export type CourseLifecycleAction = 'offline' | 'online' | 'delete';

/**
 * 返回课程当前状态允许的生命周期操作。
 * 规则与后端 KgfCourseLifecycle 保持一致：已发布必须先下架，
 * 删除只对待审核、失败和已下架课程开放，生成/发布中不提供破坏性操作。
 */
export function courseLifecycleActions(status: CourseStatus): CourseLifecycleAction[] {
  if (status === 'published') return ['offline'];
  if (status === 'offline') return ['online', 'delete'];
  if (status === 'review' || status === 'failed') return ['delete'];
  return [];
}
