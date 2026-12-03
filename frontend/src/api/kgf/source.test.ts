import { describe, expect, it, vi } from 'vitest';
vi.mock('@/utils/request', () => ({ default: vi.fn() }));
import request from '@/utils/request';
import { previewSource, sourceFileError } from './source';

describe('document import', () => {
  it('enforces type-specific limits and empty-file rejection', () => {
    expect(sourceFileError({ name: 'lesson.DOCX', size: 3 * 1024 * 1024 })).toBe('');
    expect(sourceFileError({ name: 'lesson.txt', size: 3 * 1024 * 1024 })).toContain('2 MB');
    expect(sourceFileError({ name: 'lesson.pdf', size: 11 * 1024 * 1024 })).toContain('10 MB');
    expect(sourceFileError({ name: 'lesson.pdf.exe', size: 2 })).not.toBe('');
    expect(sourceFileError({ name: 'lesson.pdf', size: 0 })).not.toBe('');
  });
  it('uses a parse-only request and rejects missing text', async () => {
    const file = new File(['text'], 'lesson.txt');
    vi.mocked(request).mockResolvedValueOnce({ data: { text: 'lesson', characters: 6 } } as any);
    expect(await previewSource(file)).toEqual({ text: 'lesson', characters: 6 });
    expect(request).toHaveBeenCalledWith(expect.objectContaining({ url: '/kgf/course/source-preview', method: 'post' }));
    vi.mocked(request).mockResolvedValueOnce({ data: {} } as any);
    await expect(previewSource(file)).rejects.toThrow('正文');
  });
});
