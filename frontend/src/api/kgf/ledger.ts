export interface LedgerItem {
  id: string;
  seq: number;
  objectType: string;
  objectId: string;
  objectTitle: string;
  contentHash: string;
  entryHash: string;
  createdAt: string;
  verifyUrl: string;
}

export interface LedgerPage {
  rows: LedgerItem[];
  total: number;
}

const str = (value: unknown, fallback = '') => (value === null || value === undefined ? fallback : String(value));
const num = (value: unknown, fallback = 0) => {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
};

export function normalizeLedgerItem(row: any): LedgerItem {
  return {
    id: str(row?.id),
    seq: num(row?.seq),
    objectType: str(row?.objectType),
    objectId: str(row?.objectId),
    objectTitle: str(row?.objectTitle),
    contentHash: str(row?.contentHash),
    entryHash: str(row?.entryHash),
    createdAt: str(row?.createdAt),
    verifyUrl: str(row?.verifyUrl)
  };
}

export function normalizeLedgerPage(body: any): LedgerPage {
  const rows = Array.isArray(body?.rows) ? body.rows : [];
  return { rows: rows.map(normalizeLedgerItem), total: num(body?.total, rows.length) };
}

export async function listLedger(query: { pageNum: number; pageSize: number }): Promise<LedgerPage> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: '/kgf/ledger/list', method: 'get', params: query });
  return normalizeLedgerPage(res);
}
