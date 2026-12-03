import { describe, expect, it, vi } from 'vitest';
vi.mock('@/utils/request', () => ({ default: vi.fn() }));
import { channelTypeLabel, copyTextToClipboard, moneyYuan, normalizeDistLink, platformLabel } from './distribution';

describe('distribution normalizers', () => {
  it('normalizes ids, counters and compliance without trusting missing fields', () => {
    const link = normalizeDistLink({ id: 7, channelId: 8, clickCount: '3', commissionFen: 1485, copy: { douyin: '文案' } });
    expect(link.id).toBe('7');
    expect(link.channelId).toBe('8');
    expect(link.clickCount).toBe(3);
    expect(link.copy.xiaohongshu).toBe('');
    expect(link.compliance.available).toBe(false);
  });

  it('keeps labels and integer-cent money formatting deterministic', () => {
    expect(platformLabel('xiaohongshu')).toBe('小红书');
    expect(channelTypeLabel('outlet')).toBe('网点');
    expect(moneyYuan(9900)).toBe('99.00');
  });

  it('returns false for an empty id instead of showing a false success', async () => {
    await expect(copyTextToClipboard('')).resolves.toBe(false);
  });

  it('uses the async clipboard API when the browser exposes it', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    vi.stubGlobal('navigator', { clipboard: { writeText } });
    await expect(copyTextToClipboard('course-123')).resolves.toBe(true);
    expect(writeText).toHaveBeenCalledWith('course-123');
    vi.unstubAllGlobals();
  });
});
