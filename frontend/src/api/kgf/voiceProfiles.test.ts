import { beforeEach, describe, expect, it, vi } from 'vitest';
const { request } = vi.hoisted(() => ({ request: vi.fn() }));
vi.mock('@/utils/request', () => ({ default: request }));
import {
  createVoiceProfile,
  getVoiceCloneCapabilities,
  listVoiceProfiles,
  normalizeVoiceProfile,
  reconcileVoiceProfile,
  retryVoiceProfile,
  revokeVoiceProfile
} from './voiceProfiles';

const profile = {
  id: '123',
  assetId: '456',
  assetVersion: 1,
  label: '我的声音',
  provider: 'minimax',
  status: 'ready',
  canUse: true,
  cleanupStatus: 'not_required'
};
beforeEach(() => {
  request.mockReset();
});
describe('personal voice API', () => {
  it('never treats malformed capability flags as enabled', async () => {
    request.mockResolvedValue({ data: { enabled: 'true', available: true } });
    await expect(getVoiceCloneCapabilities()).rejects.toThrow();
    request.mockResolvedValue({ data: { enabled: false, available: false, reason: '未启用' } });
    await expect(getVoiceCloneCapabilities()).resolves.toMatchObject({ available: false, reason: '未启用' });
    request.mockResolvedValue({ data: { enabled: true, available: true, consentPolicyVersion: '', consentStatement: '' } });
    await expect(getVoiceCloneCapabilities()).rejects.toThrow();
  });
  it('fails closed for non-ready, unknown states and non-boolean canUse', () => {
    expect(normalizeVoiceProfile(profile).canUse).toBe(true);
    for (const status of ['revoked', 'unknown', 'new-server-state']) {
      expect(normalizeVoiceProfile({ ...profile, status }).canUse).toBe(false);
    }
    expect(normalizeVoiceProfile({ ...profile, canUse: 'true' }).canUse).toBe(false);
    expect(() => normalizeVoiceProfile({ ...profile, id: 9007199254740992 })).toThrow();
  });
  it('rejects malformed lists rather than displaying an empty success', async () => {
    request.mockResolvedValue({ data: null });
    await expect(listVoiceProfiles()).rejects.toThrow();
    request.mockResolvedValue({ data: [profile] });
    await expect(listVoiceProfiles()).resolves.toHaveLength(1);
  });
  it('permits retry only for the explicit boolean flag on a failed profile, including old-server responses', () => {
    const failed = { ...profile, status: 'failed', errorMessage: '2038 实名认证' };
    expect(normalizeVoiceProfile({ ...failed, canRetry: true }).canRetry).toBe(true);
    for (const canRetry of [undefined, false, 'true', 1, null]) {
      expect(normalizeVoiceProfile({ ...failed, canRetry }).canRetry).toBe(false);
    }
    for (const status of ['ready', 'queued', 'cloning', 'unknown', 'revoked', 'new-server-state']) {
      expect(normalizeVoiceProfile({ ...failed, status, canRetry: true }).canRetry).toBe(false);
    }
  });
  it('retries the original profile without source data or a new create request and rejects unsafe ids', async () => {
    request.mockResolvedValue({ data: { ...profile, status: 'cloning', canUse: false, canRetry: false } });
    await expect(retryVoiceProfile('123')).resolves.toMatchObject({ id: '123', status: 'cloning', canRetry: false });
    expect(request).toHaveBeenCalledExactlyOnceWith({
      url: '/kgf/voice-profile/123/retry',
      method: 'post',
      headers: { repeatSubmit: false }
    });
    await expect(retryVoiceProfile('../456')).rejects.toThrow();
    expect(request).toHaveBeenCalledOnce();
  });
  it('does not automatically reissue a timed-out retry', async () => {
    request.mockRejectedValue(new Error('timeout'));
    await expect(retryVoiceProfile('123')).rejects.toThrow('timeout');
    expect(request).toHaveBeenCalledOnce();
  });
  it('submits explicit consent and one request key only once, including failure', async () => {
    const input = {
      assetId: '456',
      assetVersion: 1,
      label: '我的声音',
      externalConsentAccepted: true,
      consentPolicyVersion: 'kgf-minimax-voice-clone-v1',
      requestId: '0fb5d136-d84e-425c-b7f4-0bad6f000001'
    };
    request.mockResolvedValueOnce({ data: { ...profile, status: 'queued', canUse: false } });
    await expect(createVoiceProfile(input)).resolves.toMatchObject({ status: 'queued', canUse: false });
    expect(request).toHaveBeenCalledWith(expect.objectContaining({ url: '/kgf/voice-profile', method: 'post', data: input }));
    request.mockRejectedValueOnce(new Error('timeout'));
    await expect(createVoiceProfile(input)).rejects.toThrow('timeout');
    expect(request).toHaveBeenCalledTimes(2);
  });
  it('uses reconciliation and revoke without reissuing create', async () => {
    request.mockResolvedValue({ data: profile });
    await reconcileVoiceProfile('123');
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/voice-profile/123/reconcile', method: 'post' }));
    await revokeVoiceProfile('123');
    expect(request).toHaveBeenLastCalledWith(expect.objectContaining({ url: '/kgf/voice-profile/123/revoke', method: 'post' }));
    await expect(revokeVoiceProfile('../other')).rejects.toThrow();
  });
});
