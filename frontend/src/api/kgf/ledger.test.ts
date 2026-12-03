import { describe, expect, it } from 'vitest';
import { normalizeLedgerPage, normalizeLedgerItem } from './ledger';

describe('ledger api normalization', () => {
  it('keeps string ids and supports the paged backend shape', () => {
    const page = normalizeLedgerPage({
      rows: [{ id: '2106283893991686146', seq: 7, objectType: 'course', objectId: '42', objectTitle: '安全课', verifyUrl: '/p/verify/7' }],
      total: 1
    });
    expect(page).toEqual({
      rows: [{ id: '2106283893991686146', seq: 7, objectType: 'course', objectId: '42', objectTitle: '安全课', contentHash: '', entryHash: '', createdAt: '', verifyUrl: '/p/verify/7' }],
      total: 1
    });
  });

  it('does not throw on an empty or malformed row', () => {
    expect(normalizeLedgerItem(null)).toMatchObject({ id: '', seq: 0, objectType: '', objectId: '', objectTitle: '' });
  });
});
