import { describe, expect, it } from 'vitest';
import { canCloneSource, canRetryVoiceCleanup, preserveVoiceForAvatar, voiceProfileBusy, voiceSourceLabel } from './voiceProfiles';

describe('voice selection and cloning boundaries', () => {
  it('allows explicit cleanup retry only after a known failure on an already revoked profile', () => {
    expect(canRetryVoiceCleanup({ status: 'revoked', cleanupStatus: 'failed' })).toBe(true);
    for (const cleanupStatus of ['pending', 'unsupported', 'completed', 'not_required']) {
      expect(canRetryVoiceCleanup({ status: 'revoked', cleanupStatus })).toBe(false);
    }
    expect(canRetryVoiceCleanup({ status: 'ready', cleanupStatus: 'failed' })).toBe(false);
  });
  const source = { status: 'ready', consentId: '3', kind: 'voice', contentType: 'audio/webm', durationSeconds: 15 };
  it('accepts authorized audio and video sources but rejects images and invalid duration', () => {
    expect(canCloneSource(source)).toBe(true);
    expect(canCloneSource({ ...source, kind: 'avatar', contentType: 'video/mp4' })).toBe(true);
    expect(canCloneSource({ ...source, kind: 'avatar', contentType: 'image/png' })).toBe(false);
    for (const durationSeconds of [0, 9, 301, NaN]) expect(canCloneSource({ ...source, durationSeconds })).toBe(false);
    expect(canCloneSource({ ...source, status: 'revoked' })).toBe(false);
    expect(canCloneSource({ ...source, consentId: '' })).toBe(false);
  });
  it('does not replace a personal or unknown-gender voice when selecting a different avatar', () => {
    const presets = [
      { id: 'female', gender: 'female' },
      { id: 'male', gender: 'male' }
    ];
    expect(preserveVoiceForAvatar('personal:123', 'male', presets, 'male')).toBe('personal:123');
    expect(preserveVoiceForAvatar('provider-voice', 'male', presets, 'male')).toBe('provider-voice');
    expect(preserveVoiceForAvatar('female', 'male', presets, 'male')).toBe('male');
  });
  it('polls only active processing, never unknown or failed tasks', () => {
    for (const state of ['queued', 'uploading', 'cloning']) expect(voiceProfileBusy(state)).toBe(true);
    for (const state of ['unknown', 'failed', 'ready', 'revoked', 'unrecognized']) expect(voiceProfileBusy(state)).toBe(false);
    expect(voiceSourceLabel('personal')).toBe('本人复刻');
  });
});
