import request from '@/utils/request';

export const SOURCE_ACCEPT = '.md,.txt,.docx,.pdf';
export function sourceFileError(file: Pick<File, 'name' | 'size'>): string {
  if (!/\.(md|txt|docx|pdf)$/i.test(file.name)) return '请选择 MD、TXT、DOCX 或文字版 PDF';
  if (!file.size) return '文件是空的';
  const limit = /\.(md|txt)$/i.test(file.name) ? 2 : 10;
  return file.size > limit * 1024 * 1024 ? `此类文件请控制在 ${limit} MB 以内` : '';
}

export async function previewSource(file: File): Promise<{ text: string; characters: number }> {
  const data = new FormData();
  data.append('file', file);
  const res: any = await request({ url: '/kgf/course/source-preview', method: 'post', data, headers: { repeatSubmit: false } });
  if (typeof res?.data?.text !== 'string' || !res.data.text.trim()) throw new Error('未提取到可用正文');
  return { text: res.data.text, characters: res.data.characters };
}
