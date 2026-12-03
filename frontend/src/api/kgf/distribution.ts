import request from '@/utils/request';
import { toNum, toStr } from '@/kgf/course';

export type ChannelType = 'promoter' | 'outlet';
export type ChannelPlatform = 'douyin' | 'xiaohongshu' | 'shipinhao' | 'other';

export interface Channel {
  id: string;
  channelType: ChannelType;
  name: string;
  platform: ChannelPlatform | '';
  bindUserId: string;
  code: string;
  createTime: string;
}

export interface CreateChannelPayload {
  channelType: ChannelType;
  name: string;
  platform?: ChannelPlatform;
  bindUserId?: string | number;
}

export interface ComplianceIssue {
  source: 'keyword' | 'ai' | string;
  level: 'block' | 'warn' | string;
  category: string;
  excerpt: string;
  reason: string;
  keyword?: string;
  location?: string;
}

export interface ComplianceResult {
  available: boolean;
  blocked: boolean;
  issues: ComplianceIssue[];
  judgeError: string;
  checkedAt: string;
}

export interface DistCopy {
  douyin: string;
  xiaohongshu: string;
  shipinhao: string;
}

export interface DistLink {
  id: string;
  courseId: string;
  channelId: string;
  channelName: string;
  platform: ChannelPlatform | '';
  trackCode: string;
  url: string;
  copy: DistCopy;
  compliance: ComplianceResult;
  clickCount: number;
  orderCount: number;
  commissionFen: number;
  createTime: string;
}

const unwrap = (res: any) => res?.data;

const normalizeChannel = (row: any): Channel => ({
  id: toStr(row?.id),
  channelType: row?.channelType === 'outlet' ? 'outlet' : 'promoter',
  name: toStr(row?.name),
  platform: toStr(row?.platform) as Channel['platform'],
  bindUserId: toStr(row?.bindUserId),
  code: toStr(row?.code),
  createTime: toStr(row?.createTime)
});

const normalizeCompliance = (raw: any): ComplianceResult => ({
  available: raw?.available === true,
  blocked: raw?.blocked === true,
  issues: Array.isArray(raw?.issues)
    ? raw.issues.map((issue: any) => ({
        source: toStr(issue?.source),
        level: toStr(issue?.level),
        category: toStr(issue?.category),
        excerpt: toStr(issue?.excerpt),
        reason: toStr(issue?.reason),
        keyword: toStr(issue?.keyword),
        location: toStr(issue?.location)
      }))
    : [],
  judgeError: toStr(raw?.judgeError),
  checkedAt: toStr(raw?.checkedAt)
});

export const normalizeDistLink = (raw: any): DistLink => {
  const copy = raw?.copy ?? {};
  return {
    id: toStr(raw?.id),
    courseId: toStr(raw?.courseId),
    channelId: toStr(raw?.channelId),
    channelName: toStr(raw?.channelName),
    platform: toStr(raw?.platform) as DistLink['platform'],
    trackCode: toStr(raw?.trackCode),
    url: toStr(raw?.url),
    copy: {
      douyin: toStr(copy.douyin),
      xiaohongshu: toStr(copy.xiaohongshu),
      shipinhao: toStr(copy.shipinhao)
    },
    compliance: normalizeCompliance(raw?.compliance),
    clickCount: toNum(raw?.clickCount) ?? 0,
    orderCount: toNum(raw?.orderCount) ?? 0,
    commissionFen: toNum(raw?.commissionFen) ?? 0,
    createTime: toStr(raw?.createTime)
  };
};

/** 分发概览（租户范围）：链接数、点击数、订单数、佣金（分）；工作台关键指标使用 */
export interface PromoterOverview {
  links: number;
  clicks: number;
  orders: number;
  commissionFen: number;
}

export async function getPromoterOverview(): Promise<PromoterOverview> {
  const res: any = await request({ url: '/kgf/promoter/overview', method: 'get' });
  const body = unwrap(res) ?? {};
  return {
    links: toNum(body.links) ?? 0,
    clicks: toNum(body.clicks) ?? 0,
    orders: toNum(body.orders) ?? 0,
    commissionFen: toNum(body.commissionFen) ?? 0
  };
}

export async function listChannels(channelType = ''): Promise<Channel[]> {
  const res: any = await request({ url: '/kgf/channel/list', method: 'get', params: { channelType: channelType || undefined } });
  const rows = Array.isArray(unwrap(res)) ? unwrap(res) : [];
  return rows.map(normalizeChannel);
}

export async function createChannel(payload: CreateChannelPayload): Promise<Pick<Channel, 'id' | 'code'>> {
  const res: any = await request({ url: '/kgf/channel', method: 'post', data: payload, headers: { repeatSubmit: false } });
  const data = unwrap(res) ?? {};
  return { id: toStr(data.id), code: toStr(data.code) };
}

export async function listDistLinks(courseId: string): Promise<DistLink[]> {
  const res: any = await request({ url: `/kgf/course/${courseId}/dist-link/list`, method: 'get' });
  const rows = Array.isArray(unwrap(res)) ? unwrap(res) : [];
  return rows.map(normalizeDistLink);
}

export async function createDistLink(courseId: string, channelId: string | number, regenerate = false): Promise<DistLink> {
  const res: any = await request({
    url: `/kgf/course/${courseId}/dist-link`,
    method: 'post',
    data: { channelId, regenerate },
    headers: { repeatSubmit: false },
    timeout: 120000
  });
  return normalizeDistLink(unwrap(res));
}

export const PLATFORM_LABELS: Record<ChannelPlatform, string> = {
  douyin: '抖音',
  xiaohongshu: '小红书',
  shipinhao: '视频号',
  other: '其他平台'
};

export function platformLabel(platform: string): string {
  return PLATFORM_LABELS[platform as ChannelPlatform] ?? (platform || '未指定平台');
}

export function channelTypeLabel(type: string): string {
  return type === 'outlet' ? '网点' : '达人';
}

export function moneyYuan(fen: number): string {
  return (fen / 100).toFixed(2);
}

/**
 * Copy text in both secure browser contexts and the older HTTP/local preview
 * context used by the dev server. The fallback is intentionally kept here so
 * every distribution-page copy action reports one consistent result.
 */
export async function copyTextToClipboard(value: string): Promise<boolean> {
  if (!value) return false;
  try {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value);
      return true;
    }
  } catch {
    // Continue with the textarea fallback when permissions or browser policy
    // reject the async clipboard API.
  }

  if (typeof document === 'undefined' || typeof document.execCommand !== 'function') return false;
  const textarea = document.createElement('textarea');
  textarea.value = value;
  textarea.setAttribute('readonly', '');
  textarea.style.position = 'fixed';
  textarea.style.opacity = '0';
  document.body.appendChild(textarea);
  textarea.select();
  try {
    return document.execCommand('copy');
  } catch {
    return false;
  } finally {
    document.body.removeChild(textarea);
  }
}
