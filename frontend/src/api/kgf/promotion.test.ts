import { describe, expect, it, vi } from 'vitest';
vi.mock('@/utils/request', () => ({ default: vi.fn() }));
import request from '@/utils/request';
import { getPromotion, refreshPromotion, createPromotion, canRefreshPromotion } from './promotion';
describe('宣传片续作与计费确认契约', () => {
  it('读取状态只GET，继续原任务不创建新任务', async () => {
    vi.mocked(request).mockResolvedValue({ data: { status: 'queued', taskId: 'same-task' } } as any);
    await getPromotion('123');
    await refreshPromotion('123');
    expect(vi.mocked(request).mock.calls[0][0]).toMatchObject({ method: 'get', url: '/kgf/course/123/promotion' });
    expect(vi.mocked(request).mock.calls[1][0]).toMatchObject({ method: 'post', url: '/kgf/course/123/promotion/refresh' });
  });
  it('明确新建携带费用确认，未知结果不可续作或自动重建', async () => {
    vi.mocked(request).mockResolvedValue({ data: { status: 'queued' } } as any);
    await createPromotion('123', true);
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ data: { costConfirmed: true, newAttempt: true } }));
    expect(canRefreshPromotion('unknown')).toBe(false);
    expect(canRefreshPromotion('unknown', 'known-task')).toBe(true);
    expect(canRefreshPromotion('stale', 'known-task')).toBe(false);
    expect(canRefreshPromotion('queued')).toBe(true);
    expect(canRefreshPromotion('complete')).toBe(false);
  });
});
