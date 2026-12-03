import request from '@/utils/request';
export interface BackgroundMusic {
  mediaId: string;
  url: string;
  durationSeconds: number;
  volume: number;
  scope: string;
  rightsStatement: string;
  displayName: string;
}
export async function getBackgroundMusic(id: string): Promise<BackgroundMusic | null> {
  const res: any = await request({ url: `/kgf/course/${id}/background-music`, method: 'get' });
  return res.data ?? null;
}
export async function uploadBackgroundMusic(id: string, file: File, scope: string, volume: number): Promise<BackgroundMusic> {
  const data = new FormData();
  data.append('file', file);
  data.append('scope', scope);
  data.append('rightsConfirmed', 'true');
  data.append('volume', String(volume));
  const res: any = await request({
    url: `/kgf/course/${id}/background-music`,
    method: 'post',
    data,
    timeout: 90000,
    headers: { repeatSubmit: false }
  });
  return res.data;
}
export function removeBackgroundMusic(id: string) {
  return request({ url: `/kgf/course/${id}/background-music`, method: 'delete' });
}
export function previewBackgroundMusic(id: string): Promise<Blob> {
  return request({ url: `/kgf/course/${id}/background-music/content`, method: 'get', responseType: 'blob' });
}
