import request from '@/utils/request';
import { toNum, toStr } from '@/kgf/course';

export type OrderType = 'course' | 'org_license' | 'commercial_license' | '';
export type SettlementParty = 'creator' | 'platform' | 'outlet' | 'promoter' | string;

export interface OrderQuery {
  orderType?: OrderType;
  courseId?: string;
  pageNum: number;
  pageSize: number;
}

export interface OrderRow {
  id: string;
  orderNo: string;
  orderType: Exclude<OrderType, ''>;
  courseId: string;
  courseTitle: string;
  buyerName: string;
  amountFen: number;
  status: string;
  trackCode: string;
  promoterChannelId: string;
  promoterName: string;
  outletChannelId: string;
  outletName: string;
  ledgerEntryId: string;
  createTime: string;
}

export interface SettlementRow {
  partyType: SettlementParty;
  partyRef: string;
  partyName: string;
  amountFen: number;
  ruleVersion: number;
}

export interface SplitRule {
  version: number;
  creatorPct: number;
  platformPct: number;
  outletPct: number;
  promoterPct: number;
}

export interface SplitRulePayload {
  creatorPct: number;
  platformPct: number;
  outletPct: number;
  promoterPct: number;
}

export interface PageResult<T> {
  rows: T[];
  total: number;
}

const unwrap = (res: any) => res?.data;

export const orderTypeLabel = (type: string): string => {
  if (type === 'org_license') return '机构授权';
  if (type === 'commercial_license') return '商用授权';
  return '课程订单';
};

export const settlementPartyLabel = (type: string): string => {
  if (type === 'creator') return '创作者';
  if (type === 'platform') return '平台';
  if (type === 'outlet') return '网点';
  if (type === 'promoter') return '达人';
  return type || '其他';
};

export const moneyYuan = (fen: number): string => (fen / 100).toFixed(2);

export function normalizeOrder(raw: any): OrderRow {
  return {
    id: toStr(raw?.id),
    orderNo: toStr(raw?.orderNo),
    orderType: toStr(raw?.orderType, 'course') as Exclude<OrderType, ''>,
    courseId: toStr(raw?.courseId),
    courseTitle: toStr(raw?.courseTitle),
    buyerName: toStr(raw?.buyerName),
    amountFen: toNum(raw?.amountFen) ?? 0,
    status: toStr(raw?.status),
    trackCode: toStr(raw?.trackCode),
    promoterChannelId: toStr(raw?.promoterChannelId),
    promoterName: toStr(raw?.promoterName),
    outletChannelId: toStr(raw?.outletChannelId),
    outletName: toStr(raw?.outletName),
    ledgerEntryId: toStr(raw?.ledgerEntryId),
    createTime: toStr(raw?.createTime)
  };
}

export function normalizeSettlement(raw: any): SettlementRow {
  return {
    partyType: toStr(raw?.partyType),
    partyRef: toStr(raw?.partyRef),
    partyName: toStr(raw?.partyName),
    amountFen: toNum(raw?.amountFen) ?? 0,
    ruleVersion: toNum(raw?.ruleVersion) ?? 0
  };
}

export function normalizeRule(raw: any): SplitRule {
  return {
    version: toNum(raw?.version) ?? 0,
    creatorPct: toNum(raw?.creatorPct) ?? 0,
    platformPct: toNum(raw?.platformPct) ?? 0,
    outletPct: toNum(raw?.outletPct) ?? 0,
    promoterPct: toNum(raw?.promoterPct) ?? 0
  };
}

export async function listOrders(query: OrderQuery): Promise<PageResult<OrderRow>> {
  const res: any = await request({
    url: '/kgf/order/list',
    method: 'get',
    params: {
      orderType: query.orderType || undefined,
      courseId: query.courseId || undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    }
  });
  const body = res?.rows ? res : (unwrap(res) ?? {});
  const rows = Array.isArray(body.rows) ? body.rows : [];
  return { rows: rows.map(normalizeOrder), total: toNum(body.total) ?? rows.length };
}

export async function getSettlements(orderId: string): Promise<SettlementRow[]> {
  const res: any = await request({ url: `/kgf/order/${orderId}/settlements`, method: 'get' });
  const rows = Array.isArray(unwrap(res)) ? unwrap(res) : [];
  return rows.map(normalizeSettlement);
}

export async function getSplitRule(): Promise<SplitRule> {
  const res: any = await request({ url: '/kgf/split-rule', method: 'get' });
  return normalizeRule(unwrap(res));
}

export async function updateSplitRule(payload: SplitRulePayload): Promise<{ version: number }> {
  const res: any = await request({ url: '/kgf/split-rule', method: 'put', data: payload, headers: { repeatSubmit: false } });
  return { version: toNum(unwrap(res)?.version) ?? 0 };
}

export function downloadSettlementCsv(orderType = ''): Promise<Blob> {
  return request<Blob, Blob>({
    url: '/kgf/settlement/export',
    method: 'get',
    params: { orderType: orderType || undefined },
    responseType: 'blob'
  });
}

export function splitRuleTotal(rule: SplitRulePayload): number {
  return rule.creatorPct + rule.platformPct + rule.outletPct + rule.promoterPct;
}

export function validateSplitRule(rule: SplitRulePayload): string {
  const values = [rule.creatorPct, rule.platformPct, rule.outletPct, rule.promoterPct];
  if (values.some((value) => !Number.isFinite(value) || value < 0 || value > 100)) return '每一项份额必须在 0 到 100 之间';
  const total = splitRuleTotal(rule);
  return total === 100 ? '' : `四项份额合计必须为 100（当前为 ${total}）`;
}
