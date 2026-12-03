import type { MediaAsset } from '@/api/kgf/assets';

export const VOICE_PROFILE_LABELS: Record<string, string> = {
  queued: '等待处理',
  uploading: '准备并上传声音',
  cloning: '正在复刻',
  ready: '音色已生成',
  failed: '处理失败',
  unknown: '结果待核对',
  revoked: '已停用'
};
export const VOICE_CLEANUP_LABELS: Record<string, string> = {
  pending: '云端清理中',
  completed: '云端音色与原音已清理',
  failed: '云端清理失败，需再次核对',
  unsupported: '云端清理结果待人工核对'
};
export const canRetryVoiceCleanup = (profile: { status: string; cleanupStatus: string }) =>
  profile.status === 'revoked' && profile.cleanupStatus === 'failed';
export const voiceProfileBusy = (status: string) => ['queued', 'uploading', 'cloning'].includes(status);
export const voiceSourceLabel = (source: string) => (source === 'personal' ? '本人复刻' : source === 'preset' ? '平台预设' : '系统音色');

export function canCloneSource(
  asset: Pick<MediaAsset, 'kind' | 'contentType' | 'status' | 'consentId' | 'durationSeconds'>,
  min = 10,
  max = 300
): boolean {
  return (
    asset.status === 'ready' &&
    Boolean(asset.consentId) &&
    ((asset.kind === 'voice' && asset.contentType.startsWith('audio/')) || (asset.kind === 'avatar' && asset.contentType.startsWith('video/'))) &&
    Number.isFinite(asset.durationSeconds) &&
    asset.durationSeconds >= min &&
    asset.durationSeconds <= max
  );
}

/** 只有明确的预设音色性别冲突才重置；个人复刻及未知性别音色独立于形象。 */
export function preserveVoiceForAvatar(current: string, gender: string, presets: { id: string; gender: string }[], fallback: string): string {
  const preset = presets.find((voice) => voice.id === current);
  return preset?.gender && gender && preset.gender !== gender ? fallback : current;
}
