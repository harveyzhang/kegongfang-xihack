import QRCode from 'qrcode';

/** 只允许课程路径，分享域名由操作者显式提供；避免编码 javascript 或登录凭据。 */
export function courseShareUrl(link: string, origin: string): string {
  const base = new URL(origin);
  if (!['http:', 'https:'].includes(base.protocol) || base.username || base.password || base.pathname !== '/' || base.search || base.hash) {
    throw new Error('请输入完整的 HTTP(S) 访问域名，不包含路径或账号');
  }
  const source = new URL(link, base.origin);
  if (!['http:', 'https:'].includes(source.protocol) || source.username || source.password || !/^\/p\/course\/\d+\/?$/.test(source.pathname)) {
    throw new Error('只能生成课程分享二维码');
  }
  return `${base.origin}${source.pathname}${source.search}${source.hash}`;
}

export async function courseQrPng(link: string, origin: string): Promise<string> {
  return QRCode.toDataURL(courseShareUrl(link, origin), { width: 384, margin: 4, errorCorrectionLevel: 'M' });
}
