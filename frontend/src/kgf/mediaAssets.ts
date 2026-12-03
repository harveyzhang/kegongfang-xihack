import type { MediaAssetKind, MediaAssetPreview } from '@/api/kgf/assets';

export const MEDIA_CONSENT_POLICY_VERSION = 'kgf-media-consent-v1';
export const MEDIA_CONSENT_POLICY =
  '我确认素材属于本人，允许在以下范围和用途内保存及使用。原始素材存于私有存储，仅本人可短时预览；绑定课程不会自动克隆声音或生成真人视频。授权有效期内可在资产页撤回，撤回后禁止新增使用并使课程引用失效；删除保留审计记录。';
export const MAX_MEDIA_SECONDS = 600;

export interface ConsentFields {
  assetId: string;
  assetVersion: number;
  subjectId: string;
  scope: string;
  purpose: string;
  expiresAt: string;
}

export function consentStatement(fields: ConsentFields): string {
  return [
    `素材：${fields.assetId}，版本：${fields.assetVersion}`,
    `授权本人：${fields.subjectId}`,
    `使用范围：${fields.scope.trim()}`,
    `使用用途：${fields.purpose.trim()}`,
    `有效期：${fields.expiresAt || '至本人撤回授权为止'}`,
    `政策版本：${MEDIA_CONSENT_POLICY_VERSION}`,
    MEDIA_CONSENT_POLICY
  ].join('\n');
}

export async function sha256Bytes(data: ArrayBuffer): Promise<string> {
  if (!globalThis.crypto?.subtle) throw new Error('当前环境不支持安全摘要，请使用 HTTPS 或本机 localhost 打开。');
  const hash = await crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(hash), (byte) => byte.toString(16).padStart(2, '0')).join('');
}

export async function buildConsentEvidence(fields: ConsentFields) {
  if (!fields.subjectId) throw new Error('未取得当前登录身份，请重新登录。');
  if (!fields.scope.trim() || !fields.purpose.trim()) throw new Error('请填写授权范围和用途。');
  const expiry = Date.parse(fields.expiresAt.replace(' ', 'T'));
  if (fields.expiresAt && (!Number.isFinite(expiry) || expiry <= Date.now())) {
    throw new Error('授权有效期必须晚于当前时间。');
  }
  const statement = consentStatement(fields);
  return { statement, evidenceHash: await sha256Bytes(new TextEncoder().encode(statement).buffer), policyVersion: MEDIA_CONSENT_POLICY_VERSION };
}

export function mediaUploadError(file: Pick<File, 'size' | 'type'>, kind: MediaAssetKind, duration?: number): string {
  const maxMB = kind === 'voice' ? 25 : 100;
  if (file.size <= 0 || file.size > maxMB * 1024 * 1024) return `请选择非空且不超过 ${maxMB} MB 的文件。`;
  const type = file.type.split(';')[0].toLowerCase();
  const allowed =
    kind === 'voice'
      ? ['audio/wav', 'audio/x-wav', 'audio/mpeg', 'audio/ogg', 'audio/webm', 'audio/mp4']
      : ['image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm', 'video/quicktime'];
  if (!allowed.includes(type)) return '文件类型与资产类型不匹配，或浏览器无法识别此格式。';
  if (/^(audio|video)\//.test(type) && (!Number.isFinite(duration) || !duration || duration < 1 || duration > MAX_MEDIA_SECONDS)) {
    return '音视频时长须为 1–600 秒；无法自动读取时请填写真实时长。';
  }
  return '';
}

export const canEditAssetRefs = (status: string) => status === 'review' || status === 'failed';

export function mediaErrorMessage(error: unknown, fallback = '操作失败，请重试。'): string {
  if (error && typeof error === 'object' && 'response' in error) {
    const message = (error as { response?: { data?: { msg?: unknown } } }).response?.data?.msg;
    if (typeof message === 'string' && message) return message;
  }
  if (error instanceof Error && error.message) return error.message;
  if (typeof error === 'string' && error && error !== 'error') return error;
  return fallback;
}

export interface AssetPreviewState {
  url: string;
  loading: boolean;
  error: string;
}

/** 关闭和切换预览会使旧请求失效；到期移除媒体节点使用的 URL。 */
export function createAssetPreview(update: (state: AssetPreviewState) => void) {
  let generation = 0;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const close = () => {
    generation++;
    clearTimeout(timer);
    timer = undefined;
    update({ url: '', loading: false, error: '' });
  };
  return {
    close,
    async open(fetchPreview: () => Promise<MediaAssetPreview>) {
      close();
      const current = generation;
      update({ url: '', loading: true, error: '' });
      try {
        const result = await fetchPreview();
        if (current !== generation) return;
        const remaining = Math.min(Date.parse(result.expiresAt) - Date.now(), 120000);
        if (!Number.isFinite(remaining) || remaining <= 0) throw new Error('预览地址已过期，请重新获取。');
        const url = new URL(result.url);
        if (!['http:', 'https:'].includes(url.protocol)) throw new Error('预览地址无效，请联系管理员。');
        update({ url: result.url, loading: false, error: '' });
        timer = setTimeout(() => {
          timer = undefined;
          update({ url: '', loading: false, error: '预览已过期，请重新获取。' });
        }, remaining);
      } catch (error) {
        if (current === generation) update({ url: '', loading: false, error: mediaErrorMessage(error, '预览失败，请重试。') });
      }
    }
  };
}
