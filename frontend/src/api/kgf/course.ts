import request from '@/utils/request';
import { normCourseDetail, normListItem, normPublicCourse, normVerify, toNum, toStr } from '@/kgf/course';
import type {
  AvatarCatalog,
  AvatarPreset,
  CourseDetail,
  CourseListItem,
  CourseListQuery,
  CourseProgress,
  CourseStatus,
  FeaturedCourse,
  PageResult,
  PublicCourse,
  StatOverview,
  UpdateLessonsPayload,
  VerifyResult,
  VoiceCatalogItem,
  VoicePreview
} from './types';
import { buildGenerateFormData } from './courseForm';

/** 请求工具的响应拦截器已解包为 {code,msg,data}（列表为 {rows,total}），这里统一做形态宽容与归一化 */
const unwrap = (res: any) => res?.data;

/** 免登录接口不带令牌，避免过期令牌影响公开页 */
const publicHeaders = { isToken: false, repeatSubmit: false };

/* ------------------------------------------------------------------ 管理端 */

export async function listCourses(query: CourseListQuery): Promise<PageResult<CourseListItem>> {
  const res: any = await request({
    url: '/kgf/course/list',
    method: 'get',
    params: { pageNum: query.pageNum, pageSize: query.pageSize, status: query.status || undefined }
  });
  const body = Array.isArray(res?.rows) ? res : (res?.data ?? {});
  const rows: any[] = Array.isArray(body.rows) ? body.rows : [];
  return { rows: rows.map(normListItem), total: toNum(body.total) ?? rows.length };
}

export interface GenerateCoursePayload {
  title: string;
  file?: File | null;
  text?: string;
  avatarMediaId?: string;
  voiceId?: string;
}

export async function generateCourse(payload: GenerateCoursePayload): Promise<{ courseId: string }> {
  const form = buildGenerateFormData(payload);
  const res: any = await request({
    url: '/kgf/course/generate',
    method: 'post',
    data: form,
    headers: { repeatSubmit: false },
    timeout: 120000
  });
  return { courseId: toStr(unwrap(res)?.courseId) };
}

export async function getAvatarCatalog(): Promise<AvatarCatalog> {
  const res: any = await request({ url: '/kgf/avatar/presets', method: 'get' });
  const body = unwrap(res) ?? {};
  const avatars = Array.isArray(body.avatars) ? body.avatars : [];
  const voices = Array.isArray(body.voices) ? body.voices : [];
  return {
    avatars: avatars.map((a: any) => ({ id: toStr(a?.id), label: toStr(a?.label), gender: toStr(a?.gender) })),
    voices: voices.map((v: any) => ({ id: toStr(v?.id), label: toStr(v?.label), gender: toStr(v?.gender) }))
  };
}

export async function getVoiceCatalog(): Promise<{ voices: VoiceCatalogItem[]; source: string; warning: string }> {
  const res: any = await request({ url: '/kgf/avatar/voices', method: 'get' });
  const body = unwrap(res) ?? {};
  const voices = Array.isArray(body.voices) ? body.voices : [];
  return {
    voices: voices.map((v: any) => ({
      id: toStr(v?.id),
      label: toStr(v?.label || v?.id),
      gender: toStr(v?.gender),
      source: toStr(v?.source, 'preset'),
      type: toStr(v?.type, 'preset')
    })),
    source: toStr(body.source, 'preset'),
    warning: toStr(body.warning)
  };
}

export async function getCourse(id: string): Promise<CourseDetail> {
  const res: any = await request({ url: `/kgf/course/${id}`, method: 'get' });
  return normCourseDetail(unwrap(res));
}

export async function getCourseProgress(id: string): Promise<CourseProgress> {
  const res: any = await request({ url: `/kgf/course/${id}/progress`, method: 'get' });
  const d = unwrap(res) ?? {};
  return { status: toStr(d.status, 'generating') as CourseStatus, step: toStr(d.step), errorMsg: toStr(d.errorMsg) };
}

export function updateCourseLessons(id: string, payload: UpdateLessonsPayload) {
  return request({ url: `/kgf/course/${id}/lessons`, method: 'put', data: payload, headers: { repeatSubmit: false } });
}

export function publishCourse(id: string, confirmFlagged: boolean) {
  return request({ url: `/kgf/course/${id}/publish`, method: 'post', data: { confirmFlagged }, headers: { repeatSubmit: false } });
}

export async function previewCourseVoice(id: string, lang: string, voiceId: string, text?: string): Promise<VoicePreview> {
  const res: any = await request({
    url: `/kgf/course/${id}/voice-preview`,
    method: 'post',
    params: { lang, voiceId, text: text || undefined },
    headers: { repeatSubmit: false },
    timeout: 120000
  });
  const d = unwrap(res) ?? {};
  return {
    lang: toStr(d.lang, lang) as VoicePreview['lang'],
    voiceId: toStr(d.voiceId, voiceId),
    text: toStr(d.text, text),
    audioUrl: toStr(d.audioUrl),
    durationMs: toNum(d.durationMs) ?? 0,
    fingerprint: toStr(d.fingerprint),
    confirmed: d.confirmed === true
  };
}

export function confirmCourseVoice(id: string, preview: Pick<VoicePreview, 'lang' | 'voiceId'> & { fingerprint: string }) {
  return request({
    url: `/kgf/course/${id}/voice-preview/confirm`,
    method: 'post',
    params: { lang: preview.lang, voiceId: preview.voiceId, fingerprint: preview.fingerprint },
    headers: { repeatSubmit: false }
  });
}

export function offlineCourse(id: string) {
  return request({ url: `/kgf/course/${id}/offline`, method: 'post', headers: { repeatSubmit: false } });
}

export function onlineCourse(id: string) {
  return request({ url: `/kgf/course/${id}/online`, method: 'post', headers: { repeatSubmit: false } });
}

export function deleteCourse(id: string) {
  return request({ url: `/kgf/course/${id}`, method: 'delete', headers: { repeatSubmit: false } });
}

export async function tamperDemo(id: string, on: boolean): Promise<boolean> {
  const res: any = await request({ url: `/kgf/course/${id}/tamper-demo?on=${on}`, method: 'post', headers: { repeatSubmit: false } });
  return unwrap(res)?.tampered === true;
}

/** 对已有语音重新自检（不重新合成）；识别回测较慢，超时放宽 */
export function recheckMedia(id: string) {
  return request({ url: `/kgf/course/${id}/media/check`, method: 'post', timeout: 300000, headers: { repeatSubmit: false } });
}

export async function generateAvatarPresets(): Promise<AvatarPreset[]> {
  const res: any = await request({ url: '/kgf/avatar/presets/generate', method: 'post', timeout: 180000, headers: { repeatSubmit: false } });
  const list = unwrap(res);
  return (Array.isArray(list) ? list : []).map((a: any) => ({ id: toStr(a?.id), label: toStr(a?.label), gender: toStr(a?.gender) }));
}

export async function getStatOverview(): Promise<StatOverview> {
  const res: any = await request({ url: '/kgf/stat/overview', method: 'get' });
  const d = unwrap(res) ?? {};
  return {
    courseCount: toNum(d.courseCount),
    publishedCount: toNum(d.publishedCount),
    aiRunCount: toNum(d.aiRunCount),
    aiCostYuan: toNum(d.aiCostYuan),
    langCount: toNum(d.langCount)
  };
}

/* ------------------------------------------------------------------ 公开页（免登录） */

export async function getPublicCourse(id: string, lang?: string): Promise<PublicCourse> {
  const res: any = await request({
    url: `/kgf/public/course/${id}`,
    method: 'get',
    params: { lang: lang || undefined },
    headers: publicHeaders
  });
  const d = unwrap(res);
  if (!d) throw new Error('课程不存在或尚未发布');
  return normPublicCourse(d);
}

export async function getFeaturedCourse(): Promise<FeaturedCourse | null> {
  const res: any = await request({ url: '/kgf/public/course/featured', method: 'get', headers: publicHeaders });
  const d = unwrap(res);
  return d && d.id ? { id: toStr(d.id), title: toStr(d.title) } : null;
}

/** 达人链接点击追踪（免登录）：同一会话同一追踪码只记一次；无效码返回 false，不报错 */
export async function trackPublicClick(trackCode: string, sessionId: string): Promise<boolean> {
  const res: any = await request({ url: '/kgf/public/track', method: 'post', data: { trackCode, sessionId }, headers: publicHeaders });
  return unwrap(res)?.counted === true;
}

export async function getVerify(entryId: string): Promise<VerifyResult> {
  const res: any = await request({ url: `/kgf/public/verify/${entryId}`, method: 'get', headers: publicHeaders });
  const d = unwrap(res);
  if (!d) throw new Error('未找到该存证');
  return normVerify(d);
}
