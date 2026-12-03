import request from '@/utils/request';

export interface VoiceCloneCapabilities {
  enabled: boolean;
  available: boolean;
  reasonCode: string;
  reason: string;
  consentPolicyVersion: string;
  consentStatement: string;
  minSourceSeconds: number;
  maxSourceSeconds: number;
  maxDailyCreations: number;
}
export interface VoiceProfile {
  id: string;
  assetId: string;
  assetVersion: number;
  label: string;
  provider: string;
  status: string;
  canUse: boolean;
  canRetry: boolean;
  errorMessage: string;
  cleanupStatus: string;
  createdAt: string;
}
export interface CreateVoiceProfile {
  assetId: string;
  assetVersion: number;
  label: string;
  externalConsentAccepted: boolean;
  consentPolicyVersion: string;
  requestId: string;
}
const str = (value: unknown) => (typeof value === 'string' ? value : '');
function id(value: unknown): string {
  if (typeof value === 'number' && (!Number.isSafeInteger(value) || value <= 0)) throw new Error('个人音色编号无效');
  const result = String(value ?? '');
  if (!/^[1-9]\d*$/.test(result)) throw new Error('个人音色编号无效');
  return result;
}
export function normalizeVoiceProfile(raw: any): VoiceProfile {
  if (!raw || raw.provider !== 'minimax' || !Number.isInteger(raw.assetVersion) || raw.assetVersion < 1 || !str(raw.status)) {
    throw new Error('个人音色响应无效，请刷新核对');
  }
  return {
    id: id(raw.id),
    assetId: id(raw.assetId),
    assetVersion: raw.assetVersion,
    label: str(raw.label) || '个人音色',
    provider: raw.provider,
    status: raw.status,
    canUse: raw.status === 'ready' && raw.canUse === true,
    canRetry: raw.status === 'failed' && raw.canRetry === true,
    errorMessage: str(raw.errorMessage),
    cleanupStatus: str(raw.cleanupStatus),
    createdAt: str(raw.createdAt)
  };
}
export async function getVoiceCloneCapabilities(): Promise<VoiceCloneCapabilities> {
  const res: any = await request({ url: '/kgf/voice-profile/capabilities', method: 'get', headers: { skipErrorMessage: true } });
  const raw = res?.data;
  if (
    typeof raw?.enabled !== 'boolean' ||
    typeof raw?.available !== 'boolean' ||
    (raw.available && (!raw.enabled || !str(raw.consentPolicyVersion) || !str(raw.consentStatement)))
  ) {
    throw new Error('声音复刻服务状态响应无效');
  }
  return {
    enabled: raw.enabled,
    available: raw.available,
    reasonCode: str(raw.reasonCode),
    reason: str(raw.reason),
    consentPolicyVersion: str(raw.consentPolicyVersion),
    consentStatement: str(raw.consentStatement),
    minSourceSeconds: Number(raw.minSourceSeconds) || 10,
    maxSourceSeconds: Number(raw.maxSourceSeconds) || 300,
    maxDailyCreations: Number(raw.maxDailyCreations) || 0
  };
}
export async function listVoiceProfiles(): Promise<VoiceProfile[]> {
  const res: any = await request({ url: '/kgf/voice-profile/list', method: 'get' });
  if (!Array.isArray(res?.data)) throw new Error('个人音色列表响应无效');
  return res.data.map(normalizeVoiceProfile);
}
export async function createVoiceProfile(data: CreateVoiceProfile): Promise<VoiceProfile> {
  const res: any = await request({ url: '/kgf/voice-profile', method: 'post', data, headers: { repeatSubmit: false } });
  return normalizeVoiceProfile(res?.data);
}
export async function getVoiceProfile(profileId: string): Promise<VoiceProfile> {
  const res: any = await request({ url: `/kgf/voice-profile/${id(profileId)}`, method: 'get' });
  return normalizeVoiceProfile(res?.data);
}
async function act(profileId: string, action: 'revoke' | 'reconcile' | 'retry'): Promise<VoiceProfile> {
  const res: any = await request({ url: `/kgf/voice-profile/${id(profileId)}/${action}`, method: 'post', headers: { repeatSubmit: false } });
  return normalizeVoiceProfile(res?.data);
}
export const revokeVoiceProfile = (profileId: string) => act(profileId, 'revoke');
export const reconcileVoiceProfile = (profileId: string) => act(profileId, 'reconcile');
export const retryVoiceProfile = (profileId: string) => act(profileId, 'retry');
