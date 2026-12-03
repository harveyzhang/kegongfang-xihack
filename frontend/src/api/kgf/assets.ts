import request from '@/utils/request';
import { toNum, toStr } from '@/kgf/course';

/**
 * P1-P3 真人资产上传、授权和课程绑定接口；不包含真实供应商生成。
 * 后端状态是资产契约的一部分，前端保留未知值以便兼容后续状态扩展。
 */
export type MediaAssetKind = 'avatar' | 'voice';
export type MediaAssetKnownStatus = 'uploaded' | 'consent_pending' | 'consented' | 'processing' | 'ready' | 'revoked' | 'deleted' | 'failed';
/** 后端允许后续扩展状态，未知值必须原样显示而不能默认为可操作。 */
export type MediaAssetStatus = MediaAssetKnownStatus | (string & {});

export interface MediaAsset {
  id: string;
  kind: MediaAssetKind | string;
  displayName: string;
  status: MediaAssetStatus;
  version: number;
  contentType: string;
  consentId: string;
  fileSize: number;
  durationSeconds: number;
  objectRetained: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface MediaAssetQuery {
  pageNum?: number;
  pageSize?: number;
  kind?: MediaAssetKind | '';
  status?: MediaAssetStatus | '';
}

export interface MediaAssetPage {
  rows: MediaAsset[];
  total: number;
}

export interface RegisterMediaAssetPayload {
  kind: MediaAssetKind;
  displayName: string;
  objectKey: string;
  contentType: string;
  sha256: string;
}

export interface MediaAssetPreview {
  url: string;
  expiresAt: string;
}

export interface CourseAssetRef {
  id: string;
  courseId: string;
  assetId: string;
  assetVersion: number;
  role: 'avatar' | 'voice' | string;
  status: string;
  invalidatedAt: string;
}

export interface MediaAssetConsentPayload {
  subjectId: string | number;
  scope: string;
  purpose: string;
  expiresAt?: string;
  evidenceHash: string;
  policyVersion?: string;
}

export interface MediaAssetAudit {
  id: string;
  assetId: string;
  eventType: string;
  actorId: string;
  fromStatus: string;
  toStatus: string;
  metadata: Record<string, unknown>;
  createdAt: string;
}

const unwrap = (res: any) => res?.data;

export interface MediaAssetServiceStatus {
  enabled: boolean;
  reason: string;
}

/** 配置状态不是数据库、对象存储或设备验收结果；未知响应必须保持不可用。 */
export async function getMediaAssetStatus(): Promise<MediaAssetServiceStatus> {
  const res: any = await request({ url: '/kgf/media-asset/status', method: 'get' });
  const status = unwrap(res);
  if (typeof status?.enabled !== 'boolean') throw new Error('素材服务状态响应无效，暂不能采集或上传。');
  return {
    enabled: status.enabled,
    reason: toStr(status.reason) || (status.enabled ? '真人素材功能开关已启用' : '真人素材功能尚未启用，暂不能采集或上传。')
  };
}

export function normalizeMediaAsset(raw: any): MediaAsset {
  return {
    id: toStr(raw?.id),
    kind: toStr(raw?.kind),
    displayName: toStr(raw?.displayName),
    status: toStr(raw?.status),
    version: toNum(raw?.version) ?? 1,
    contentType: toStr(raw?.contentType),
    consentId: toStr(raw?.consentId),
    fileSize: toNum(raw?.fileSize) ?? 0,
    durationSeconds: toNum(raw?.durationSeconds) ?? 0,
    objectRetained: raw?.objectRetained === true,
    createdAt: toStr(raw?.createdAt ?? raw?.createTime),
    updatedAt: toStr(raw?.updatedAt ?? raw?.updateTime)
  };
}

export async function uploadMediaAsset(
  file: File,
  kind: MediaAssetKind,
  displayName: string,
  sha256: string,
  durationSeconds?: number,
  signal?: AbortSignal
) {
  const form = new FormData();
  form.append('file', file);
  form.append('kind', kind);
  form.append('displayName', displayName);
  form.append('sha256', sha256);
  // 此值仅是兼容后端 Long 参数的客户端声明，真实时长由服务端重新解析。
  if (durationSeconds != null) form.append('durationSeconds', String(Math.ceil(durationSeconds)));
  const res: any = await request({ url: '/kgf/media-asset/upload', method: 'post', data: form, signal, headers: { repeatSubmit: false } });
  return normalizeMediaAsset(unwrap(res));
}

export async function previewMediaAsset(id: string): Promise<MediaAssetPreview> {
  const res: any = await request({ url: `/kgf/media-asset/${id}/preview`, method: 'get' });
  const raw = unwrap(res) ?? {};
  return { url: toStr(raw.url), expiresAt: toStr(raw.expiresAt) };
}

export async function bindCourseAsset(courseId: string, assetId: string, role: 'avatar' | 'voice') {
  const res: any = await request({
    url: `/kgf/media-asset/${assetId}/course/${courseId}/bind`,
    method: 'post',
    params: { role },
    headers: { repeatSubmit: false }
  });
  return normalizeCourseAssetRef(unwrap(res));
}

export function unbindCourseAsset(courseId: string, role: 'avatar' | 'voice') {
  return request({ url: `/kgf/media-asset/course/${courseId}/refs/${role}`, method: 'delete', headers: { repeatSubmit: false } });
}

export function normalizeCourseAssetRef(raw: any): CourseAssetRef {
  return {
    id: toStr(raw?.id),
    courseId: toStr(raw?.courseId),
    assetId: toStr(raw?.assetId),
    assetVersion: toNum(raw?.assetVersion) ?? 1,
    role: toStr(raw?.role),
    status: toStr(raw?.status),
    invalidatedAt: toStr(raw?.invalidatedAt)
  };
}

export async function listCourseAssetRefs(courseId: string): Promise<CourseAssetRef[]> {
  const res: any = await request({ url: `/kgf/media-asset/course/${courseId}/refs`, method: 'get' });
  const body = unwrap(res);
  if (!Array.isArray(body) && !Array.isArray(body?.rows)) throw new Error('课程素材引用响应无效，请重试。');
  return (Array.isArray(body) ? body : body.rows).map(normalizeCourseAssetRef);
}

export function normalizeMediaAssetAudit(raw: any): MediaAssetAudit {
  return {
    id: toStr(raw?.id),
    assetId: toStr(raw?.assetId),
    eventType: toStr(raw?.eventType ?? raw?.action),
    actorId: toStr(raw?.actorId),
    fromStatus: toStr(raw?.fromStatus),
    toStatus: toStr(raw?.toStatus),
    metadata: raw?.metadata && typeof raw.metadata === 'object' ? raw.metadata : {},
    createdAt: toStr(raw?.createdAt ?? raw?.createTime)
  };
}

export async function listMediaAssets(query: MediaAssetQuery = {}): Promise<MediaAssetPage> {
  const res: any = await request({
    url: '/kgf/media-asset/list',
    method: 'get',
    params: {
      pageNum: query.pageNum ?? 1,
      pageSize: query.pageSize ?? 20,
      kind: query.kind || undefined,
      status: query.status || undefined
    }
  });
  const body = res?.rows ? res : (unwrap(res) ?? {});
  if (!Array.isArray(body.rows) && !Array.isArray(body)) throw new Error('素材列表响应无效，请重试。');
  let rows = Array.isArray(body.rows) ? body.rows : body;
  // 当前后端返回本人全部素材；本地筛选保证列表与选择器的类型、状态一致。
  if (query.kind) rows = rows.filter((row: any) => row.kind === query.kind);
  if (query.status) rows = rows.filter((row: any) => row.status === query.status);
  const total = toNum(body.total) ?? rows.length;
  if (Array.isArray(body)) {
    const pageSize = Math.max(1, Math.min(1000, query.pageSize ?? 20));
    const start = (Math.max(1, query.pageNum ?? 1) - 1) * pageSize;
    rows = rows.slice(start, start + pageSize);
  }
  return { rows: rows.map(normalizeMediaAsset), total };
}

export async function getMediaAsset(id: string): Promise<MediaAsset> {
  const res: any = await request({ url: `/kgf/media-asset/${id}`, method: 'get' });
  return normalizeMediaAsset(unwrap(res));
}

export async function registerMediaAsset(payload: RegisterMediaAssetPayload): Promise<MediaAsset> {
  const res: any = await request({
    url: '/kgf/media-asset',
    method: 'post',
    data: payload,
    headers: { repeatSubmit: false }
  });
  return normalizeMediaAsset(unwrap(res));
}

export function consentMediaAsset(id: string, payload: MediaAssetConsentPayload, signal?: AbortSignal): Promise<MediaAsset> {
  return request({
    url: `/kgf/media-asset/${id}/consent`,
    method: 'post',
    data: payload,
    signal,
    headers: { repeatSubmit: false }
  }).then((res: any) => normalizeMediaAsset(unwrap(res)));
}

export function revokeMediaAsset(id: string): Promise<MediaAsset> {
  return request({ url: `/kgf/media-asset/${id}/revoke`, method: 'post', headers: { repeatSubmit: false } }).then((res: any) =>
    normalizeMediaAsset(unwrap(res))
  );
}

export function deleteMediaAsset(id: string) {
  return request({ url: `/kgf/media-asset/${id}`, method: 'delete', headers: { repeatSubmit: false } });
}

export async function retryMediaAsset(id: string): Promise<MediaAsset> {
  const res: any = await request({ url: `/kgf/media-asset/${id}/retry`, method: 'post', headers: { repeatSubmit: false } });
  return normalizeMediaAsset(unwrap(res));
}

export async function deleteMediaAssetObject(id: string): Promise<MediaAsset> {
  const res: any = await request({ url: `/kgf/media-asset/${id}/object`, method: 'delete', headers: { repeatSubmit: false } });
  return normalizeMediaAsset(unwrap(res));
}

export async function listMediaAssetAudit(id: string): Promise<MediaAssetAudit[]> {
  const res: any = await request({ url: `/kgf/media-asset/${id}/audit`, method: 'get' });
  const body = unwrap(res);
  const rows = Array.isArray(body) ? body : Array.isArray(body?.rows) ? body.rows : [];
  return rows.map(normalizeMediaAssetAudit);
}

export const MEDIA_ASSET_STATUS_LABELS: Record<string, string> = {
  uploaded: '已上传（待校验）',
  consent_pending: '待本人授权',
  consented: '已授权',
  processing: '处理中（暂不可用）',
  ready: '已授权可绑定',
  revoked: '已撤回',
  deleted: '已删除',
  failed: '失败'
};

export const MEDIA_ASSET_STATUS_HINTS: Record<string, string> = {
  uploaded: '等待服务端完成文件校验，暂不能授权。',
  consent_pending: '媒体已完成服务端校验，可以登记本人授权。',
  consented: '已记录授权，正在等待课程绑定或发布。',
  processing: '尚未完成服务端媒体解析，不能授权、绑定或发布；素材仍保留，可在解析器就绪后重新校验。',
  ready: '已通过授权和媒体校验，可以绑定课程。',
  revoked: '授权已撤回，不能继续绑定或发布。',
  deleted: '资产已删除，保留元数据和审计记录；原文件尚在时可另行清理。',
  failed: '处理失败，可重新校验；文件损坏时请重新上传。'
};

export const MEDIA_ASSET_KIND_LABELS: Record<string, string> = {
  avatar: '真人形象',
  voice: '真人声音'
};

export function mediaAssetStatusLabel(status: string): string {
  return MEDIA_ASSET_STATUS_LABELS[status] ?? (status || '未知');
}

export function mediaAssetStatusHint(status: string): string {
  return MEDIA_ASSET_STATUS_HINTS[status] ?? '未知状态，暂不提供操作。';
}

/** 旧 metadata Stub 没有真实文件，不能被前端误认为可授权资产。 */
export function mediaAssetCanConsent(asset: Pick<MediaAsset, 'status' | 'fileSize' | 'contentType'>): boolean {
  return asset.status === 'consent_pending' && asset.fileSize > 0 && Boolean(asset.contentType);
}

export function mediaAssetStatusHintFor(asset: Pick<MediaAsset, 'status' | 'fileSize' | 'contentType'>): string {
  if (asset.status === 'consent_pending' && !mediaAssetCanConsent(asset)) {
    return '旧元数据记录缺少真实媒体文件，不能授权；请重新上传文件。';
  }
  return mediaAssetStatusHint(asset.status);
}

export function mediaAssetKindLabel(kind: string): string {
  return MEDIA_ASSET_KIND_LABELS[kind] ?? (kind || '未知');
}
