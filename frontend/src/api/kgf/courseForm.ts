import type { GenerateCoursePayload } from './course';

/** Build the multipart request without coupling tests to the HTTP client/router. */
export function buildGenerateFormData(payload: GenerateCoursePayload): FormData {
  const form = new FormData();
  form.append('title', payload.title);
  if (payload.file) form.append('file', payload.file);
  else form.append('text', payload.text ?? '');
  if (payload.avatarMediaId) form.append('avatarMediaId', payload.avatarMediaId);
  if (payload.voiceId) form.append('voiceId', payload.voiceId);
  return form;
}
