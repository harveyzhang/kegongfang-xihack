import { describe, expect, it } from 'vitest';
import { buildGenerateFormData } from './courseForm';

describe('buildGenerateFormData', () => {
  it('includes selected avatar and voice with the source payload', () => {
    const form = buildGenerateFormData({
      title: '安全培训',
      file: null,
      text: '一段足够长的培训资料',
      avatarMediaId: '42',
      voiceId: 'male-default'
    });

    expect(form.get('title')).toBe('安全培训');
    expect(form.get('text')).toBe('一段足够长的培训资料');
    expect(form.get('avatarMediaId')).toBe('42');
    expect(form.get('voiceId')).toBe('male-default');
  });
});
