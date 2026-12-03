import { describe, expect, expectTypeOf, it, vi } from 'vitest';
vi.mock('@/utils/request', () => ({ default: vi.fn() }));
import request from '@/utils/request';
import { downloadSettlementCsv, normalizeOrder, normalizeRule, orderTypeLabel, splitRuleTotal, validateSplitRule } from './orders';

describe('orders helpers', () => {
  it('returns the CSV Blob itself with a Blob type for saveAs', async () => {
    const blob = new Blob(['order,amount\n1,99'], { type: 'text/csv' });
    vi.mocked(request).mockResolvedValueOnce(blob);
    expectTypeOf<ReturnType<typeof downloadSettlementCsv>>().toEqualTypeOf<Promise<Blob>>();
    await expect(downloadSettlementCsv('course')).resolves.toBe(blob);
    expect(request).toHaveBeenCalledWith(expect.objectContaining({ responseType: 'blob', params: { orderType: 'course' } }));
  });
  it('normalizes paged order rows with string ids', () => {
    const row = normalizeOrder({ id: 20261004, amountFen: '9900', orderType: 'org_license' });
    expect(row.id).toBe('20261004');
    expect(row.amountFen).toBe(9900);
    expect(orderTypeLabel(row.orderType)).toBe('机构授权');
  });

  it('validates split rules before sending a mutation', () => {
    const valid = { creatorPct: 50, platformPct: 20, outletPct: 15, promoterPct: 15 };
    expect(splitRuleTotal(valid)).toBe(100);
    expect(validateSplitRule(valid)).toBe('');
    expect(validateSplitRule({ ...valid, promoterPct: 14 })).toContain('合计');
    expect(validateSplitRule({ ...valid, creatorPct: 101 })).toContain('0 到 100');
  });

  it('normalizes a missing rule to safe zero values', () => {
    expect(normalizeRule(null)).toEqual({ version: 0, creatorPct: 0, platformPct: 0, outletPct: 0, promoterPct: 0 });
  });
});
