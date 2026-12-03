import { describe, expect, it } from 'vitest';
import { normalizeKit, normalizeClaim } from './trainingKit';

describe('training kit normalization', () => {
  it('preserves generated content for preview and printing', () => {
    const kit = normalizeKit({ id: 1, courseId: 2, courseTitle: '安全课', version: 3, claimCount: 2, content: { aiLabel: 'AI 生成', lessonPlans: [{ seq: 1, title: '导入', steps: [] }] } });
    expect(kit.id).toBe('1');
    expect(kit.content.lessonPlans[0].title).toBe('导入');
    expect(kit.content.aiLabel).toBe('AI 生成');
  });

  it('normalizes claim ids and optional outlet names', () => {
    expect(normalizeClaim({ id: 9, kitId: 1, outletChannelId: 3 })).toMatchObject({ id: '9', kitId: '1', outletChannelId: '3', outletName: '' });
  });
});
