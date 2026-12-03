import request from '@/utils/request';
export interface Promotion {
  enabled: boolean;
  status: string;
  attemptId?: string;
  taskId?: string;
  createdAt?: string;
  errorMessage?: string;
  mediaId?: string;
  contentUrl?: string;
  durationSeconds: number;
  resolution: string;
  estimatedCostYuan: number;
}
export async function getPromotion(id: string): Promise<Promotion> {
  const r: any = await request({ url: `/kgf/course/${id}/promotion`, method: 'get' });
  return r.data;
}
export async function createPromotion(id: string, newAttempt: boolean, signal?: AbortSignal): Promise<Promotion> {
  const r: any = await request({
    url: `/kgf/course/${id}/promotion`,
    method: 'post',
    data: { costConfirmed: true, newAttempt },
    timeout: 90000,
    signal,
    headers: { repeatSubmit: false }
  });
  return r.data;
}
export async function refreshPromotion(id: string, signal?: AbortSignal): Promise<Promotion> {
  const r: any = await request({
    url: `/kgf/course/${id}/promotion/refresh`,
    method: 'post',
    timeout: 180000,
    signal,
    headers: { repeatSubmit: false }
  });
  return r.data;
}
export function promotionContent(id: string, signal?: AbortSignal): Promise<Blob> {
  return request({ url: `/kgf/course/${id}/promotion/content`, method: 'get', responseType: 'blob', signal });
}
export const PROMOTION_LABELS: Record<string, string> = {
  none: '未生成',
  submitting: '提交中',
  queued: '等待生成',
  running: '生成中',
  composing: '合成课程音轨',
  complete: '已完成',
  failed: '生成失败',
  unknown: '提交结果待核对',
  stale: '课程或音轨已变化'
};
export const canRefreshPromotion = (state: string, taskId?: string) =>
  ['queued', 'running', 'composing'].includes(state) || (state === 'unknown' && Boolean(taskId));
