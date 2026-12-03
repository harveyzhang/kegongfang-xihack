import { beforeEach, describe, expect, it, vi } from 'vitest';

const { request } = vi.hoisted(() => ({ request: vi.fn() }));
vi.mock('@/utils/request', () => ({ default: request }));
beforeEach(() => request.mockReset());

import {
  consentMediaAsset,
  bindCourseAsset,
  deleteMediaAsset,
  listMediaAssetAudit,
  listMediaAssets,
  listCourseAssetRefs,
  mediaAssetCanConsent,
  mediaAssetKindLabel,
  mediaAssetStatusHint,
  mediaAssetStatusHintFor,
  mediaAssetStatusLabel,
  normalizeMediaAsset,
  registerMediaAsset,
  uploadMediaAsset,
  revokeMediaAsset,
  unbindCourseAsset,
  previewMediaAsset,
  getMediaAssetStatus,
  retryMediaAsset,
  deleteMediaAssetObject
} from './assets';

describe('media asset API contract', () => {
  it('serializes fractional measured duration as an integer declaration without changing the recording value', async () => {
    const duration = 2.94;
    const file = new File(['synthetic audio'], 'recording.webm', { type: 'audio/webm' });
    request.mockResolvedValue({ data: { id: '7', status: 'consent_pending' } });
    await uploadMediaAsset(file, 'voice', '录音', 'a'.repeat(64), duration);
    const options = request.mock.calls.at(-1)![0];
    expect((options.data as FormData).get('durationSeconds')).toBe('3');
    expect(duration).toBe(2.94);
    expect((options.data as FormData).get('file')).toBe(file);
  });
  it('reads service configuration and never coerces unknown responses into enabled', async () => {
    request.mockResolvedValueOnce({ data: { enabled: false, reason: '真人素材功能尚未启用' } });
    await expect(getMediaAssetStatus()).resolves.toEqual({ enabled: false, reason: '真人素材功能尚未启用' });
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/status', method: 'get' }));
    request.mockResolvedValueOnce({ data: { enabled: true, reason: '功能开关已启用' } });
    await expect(getMediaAssetStatus()).resolves.toMatchObject({ enabled: true });
    request.mockResolvedValueOnce({ data: { enabled: 'true' } });
    await expect(getMediaAssetStatus()).rejects.toThrow('状态响应无效');
    request.mockRejectedValueOnce(new Error('network unavailable'));
    await expect(getMediaAssetStatus()).rejects.toThrow('network unavailable');
  });
  it('paginates full-list responses after filtering without repeating the same rows', async () => {
    request.mockResolvedValue({ data: Array.from({ length: 25 }, (_, index) => ({ id: index + 1, kind: 'avatar', status: 'ready' })) });
    const first = await listMediaAssets({ pageNum: 1, pageSize: 20 });
    const second = await listMediaAssets({ pageNum: 2, pageSize: 20 });
    expect(first.rows).toHaveLength(20);
    expect(second.rows.map((row) => row.id)).toEqual(['21', '22', '23', '24', '25']);
    expect(second.total).toBe(25);
  });
  it('reads and normalizes refs, binds a role and uses the agreed unbind URL', async () => {
    const raw = { id: 3, courseId: 4, assetId: 5, assetVersion: '2', role: 'avatar', status: 'active' };
    request.mockResolvedValue({ data: [raw] });
    await expect(listCourseAssetRefs('4')).resolves.toEqual([{ ...raw, id: '3', courseId: '4', assetId: '5', assetVersion: 2, invalidatedAt: '' }]);
    request.mockResolvedValue({ data: raw });
    await expect(bindCourseAsset('4', '5', 'avatar')).resolves.toMatchObject({ assetId: '5', status: 'active' });
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ method: 'post', params: { role: 'avatar' }, url: '/kgf/media-asset/5/course/4/bind' })
    );
    await unbindCourseAsset('4', 'avatar');
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ method: 'delete', url: '/kgf/media-asset/course/4/refs/avatar' }));
    request.mockResolvedValue({ data: { url: 'https://example.invalid/preview', expiresAt: '2026-10-08T00:00:00Z' } });
    await expect(previewMediaAsset('5')).resolves.toMatchObject({ expiresAt: '2026-10-08T00:00:00Z' });
  });

  it('keeps unavailable or malformed endpoints as errors rather than empty data', async () => {
    request.mockRejectedValueOnce(new Error('真人资产功能尚未启用'));
    await expect(listMediaAssets()).rejects.toThrow('尚未启用');
    request.mockResolvedValue({ data: null });
    await expect(listMediaAssets()).rejects.toThrow('响应无效');
    await expect(listCourseAssetRefs('4')).rejects.toThrow('响应无效');
  });

  it('filters the current full-list response so unavailable assets never enter a ready selector', async () => {
    request.mockResolvedValue({
      data: [
        { id: 1, kind: 'avatar', status: 'ready' },
        { id: 2, kind: 'voice', status: 'ready' },
        { id: 3, kind: 'avatar', status: 'revoked' }
      ]
    });
    const result = await listMediaAssets({ kind: 'avatar', status: 'ready' });
    expect(result.rows.map((asset) => asset.id)).toEqual(['1']);
    expect(result.total).toBe(1);
  });
  it('normalizes backend timestamps and keeps the safe metadata shape', () => {
    expect(normalizeMediaAsset({ id: 9, kind: 'voice', status: 'ready', version: '2', createTime: 'now' })).toEqual({
      id: '9',
      kind: 'voice',
      displayName: '',
      status: 'ready',
      version: 2,
      contentType: '',
      consentId: '',
      fileSize: 0,
      durationSeconds: 0,
      objectRetained: false,
      createdAt: 'now',
      updatedAt: ''
    });
  });

  it('revalidates retained media and only reports removal after the server confirms it', async () => {
    request.mockResolvedValue({ data: { id: '5', status: 'consent_pending', objectRetained: true } });
    await expect(retryMediaAsset('5')).resolves.toMatchObject({ status: 'consent_pending', objectRetained: true });
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/5/retry', method: 'post' }));
    request.mockResolvedValue({ data: { id: '5', status: 'deleted', objectRetained: false } });
    await expect(deleteMediaAssetObject('5')).resolves.toMatchObject({ status: 'deleted', objectRetained: false });
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/5/object', method: 'delete' }));
  });

  it('uses the agreed media-asset endpoints and request bodies', async () => {
    request.mockResolvedValue({ data: { rows: [{ id: 'a1', kind: 'avatar', status: 'consent_pending' }], total: 1 } });
    await expect(listMediaAssets({ kind: 'avatar' })).resolves.toMatchObject({ total: 1, rows: [{ id: 'a1' }] });
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/list', method: 'get' }));

    request.mockResolvedValue({ data: { id: 'a1', kind: 'avatar', status: 'consent_pending' } });
    await registerMediaAsset({ kind: 'avatar', displayName: '本人形象', objectKey: 'stub/a1', contentType: 'image/jpeg', sha256: 'hash' });
    expect(request).toHaveBeenLastCalledWith(
      expect.objectContaining({ url: '/kgf/media-asset', method: 'post', data: expect.objectContaining({ objectKey: 'stub/a1' }) })
    );

    await consentMediaAsset('a1', { subjectId: 'u1', scope: 'course', purpose: '讲师形象', evidenceHash: 'e' });
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/a1/consent', method: 'post' }));
    await revokeMediaAsset('a1');
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/a1/revoke', method: 'post' }));
    await deleteMediaAsset('a1');
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/media-asset/a1', method: 'delete' }));
  });

  it('normalizes audit rows and exposes stable labels', async () => {
    request.mockResolvedValue({ data: [{ id: 1, assetId: 2, action: 'consent', createTime: 'today' }] });
    await expect(listMediaAssetAudit('a1')).resolves.toEqual([
      { id: '1', assetId: '2', eventType: 'consent', actorId: '', fromStatus: '', toStatus: '', metadata: {}, createdAt: 'today' }
    ]);
    expect(mediaAssetKindLabel('avatar')).toBe('真人形象');
    expect(mediaAssetStatusLabel('consent_pending')).toBe('待本人授权');
    expect(mediaAssetStatusLabel('processing')).toBe('处理中（暂不可用）');
    expect(mediaAssetStatusHint('processing')).toContain('不能授权、绑定或发布');
    expect(mediaAssetStatusHint('future_status')).toContain('未知状态');
    expect(mediaAssetCanConsent({ status: 'consent_pending', fileSize: 1024, contentType: 'image/png' })).toBe(true);
    expect(mediaAssetCanConsent({ status: 'consent_pending', fileSize: 0, contentType: 'image/png' })).toBe(false);
    expect(mediaAssetStatusHintFor({ status: 'consent_pending', fileSize: 0, contentType: '' })).toContain('旧元数据记录');
  });
});
