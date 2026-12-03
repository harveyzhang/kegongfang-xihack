import { afterEach, describe, expect, it, vi } from 'vitest';
import { buildConsentEvidence, createAssetPreview, mediaUploadError, canEditAssetRefs, consentStatement } from './mediaAssets';

afterEach(() => vi.useRealTimers());

describe('本人授权与媒体边界', () => {
  const fields = { assetId: '42', assetVersion: 2, subjectId: '7', scope: '本人课程', purpose: '制作课程', expiresAt: '' };

  it('摘要覆盖本人、素材版本、范围、用途、期限与展示的政策全文', async () => {
    const evidence = await buildConsentEvidence(fields);
    expect(evidence.evidenceHash).toMatch(/^[a-f0-9]{64}$/);
    expect(evidence.statement).toBe(consentStatement(fields));
    expect(evidence.statement).toContain('撤回');
    for (const change of [
      { subjectId: '8' },
      { scope: '公开分发' },
      { purpose: '培训' },
      { expiresAt: '2030-01-01T00:00:00' },
      { assetVersion: 3 }
    ]) {
      expect((await buildConsentEvidence({ ...fields, ...change })).evidenceHash).not.toBe(evidence.evidenceHash);
    }
  });

  it('阻止无本人身份、非法过期期限或过大的媒体提交', async () => {
    await expect(buildConsentEvidence({ ...fields, subjectId: '' })).rejects.toThrow('登录');
    await expect(buildConsentEvidence({ ...fields, expiresAt: '2000-01-01T00:00:00' })).rejects.toThrow('有效期');
    expect(mediaUploadError({ size: 26 * 1024 * 1024, type: 'audio/wav' }, 'voice', 10)).toContain('25 MB');
    expect(mediaUploadError({ size: 5, type: 'audio/wav' }, 'voice', 601)).toContain('600');
    expect(mediaUploadError({ size: 5, type: 'image/png' }, 'voice')).toContain('类型');
    expect(mediaUploadError({ size: 5, type: 'video/webm' }, 'avatar', 10)).toBe('');
  });

  it('只有 review/failed 草稿允许修改绑定', () => {
    expect(['review', 'failed'].every(canEditAssetRefs)).toBe(true);
    expect(['published', 'publishing', 'generating', 'offline', ''].some(canEditAssetRefs)).toBe(false);
  });
});

describe('短时预览生命周期', () => {
  it('到期清空地址，关闭后忽略迟到响应', async () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-10-08T00:00:00Z'));
    let state = { url: '', loading: false, error: '' };
    const preview = createAssetPreview((next) => {
      state = next;
    });
    await preview.open(async () => ({ url: 'https://example.invalid/media', expiresAt: '2026-10-08T00:00:02Z' }));
    expect(state.url).toContain('/media');
    vi.advanceTimersByTime(2000);
    expect(state.url).toBe('');
    expect(state.error).toContain('过期');
    let resolve!: (value: { url: string; expiresAt: string }) => void;
    const pending = preview.open(
      () =>
        new Promise((done) => {
          resolve = done;
        })
    );
    preview.close();
    resolve({ url: 'https://example.invalid/late', expiresAt: '2026-10-08T00:02:00Z' });
    await pending;
    expect(state.url).toBe('');
    expect(vi.getTimerCount()).toBe(0);
  });

  it('超长有效期也不超过 120 秒，非法地址和已过期响应不显示', async () => {
    vi.useFakeTimers();
    let state = { url: '', loading: false, error: '' };
    const preview = createAssetPreview((next) => {
      state = next;
    });
    await preview.open(async () => ({ url: 'https://example.invalid/media', expiresAt: new Date(Date.now() + 300000).toISOString() }));
    vi.advanceTimersByTime(120000);
    expect(state.url).toBe('');
    await preview.open(async () => ({ url: 'javascript:alert(1)', expiresAt: new Date(Date.now() + 10000).toISOString() }));
    expect(state.url).toBe('');
    expect(state.error).toBeTruthy();
    preview.close();
  });
});
