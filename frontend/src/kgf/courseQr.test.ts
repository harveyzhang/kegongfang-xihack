import { describe, expect, it } from 'vitest';
import QRCode from 'qrcode';
import jsQR from 'jsqr';
import { courseShareUrl, courseQrPng } from './courseQr';

describe('course sharing QR', () => {
  it('preserves tracking and replaces loopback with operator share origin', () => {
    expect(courseShareUrl('/p/course/123?ref=promoter-a', 'https://classes.example.org')).toBe(
      'https://classes.example.org/p/course/123?ref=promoter-a'
    );
    expect(courseShareUrl('http://localhost:5180/p/course/123?ref=a', 'https://classes.example.org')).toContain(
      'https://classes.example.org/p/course/123?ref=a'
    );
  });
  it('refuses unsafe addresses', () => {
    for (const origin of ['javascript:alert(1)', 'https://user:pass@example.org', 'https://example.org/path']) {
      expect(() => courseShareUrl('/p/course/123', origin)).toThrow();
    }
    expect(() => courseShareUrl('/login', 'https://example.org')).toThrow();
    expect(() => courseShareUrl('javascript:alert(1)', 'https://example.org')).toThrow();
  });
  it('QR matrix independently decodes to exactly the tracking URL', async () => {
    const expected = courseShareUrl('/p/course/123?ref=a', 'https://classes.example.org');
    const code = QRCode.create(expected, { errorCorrectionLevel: 'M' });
    const scale = 6;
    const size = (code.modules.size + 8) * scale;
    const pixels = new Uint8ClampedArray(size * size * 4).fill(255);
    for (let y = 0; y < size; y++)
      for (let x = 0; x < size; x++) {
        const r = Math.floor(y / scale) - 4,
          c = Math.floor(x / scale) - 4;
        if (r >= 0 && c >= 0 && r < code.modules.size && c < code.modules.size && code.modules.get(r, c)) {
          const p = (y * size + x) * 4;
          pixels[p] = pixels[p + 1] = pixels[p + 2] = 0;
        }
      }
    expect(jsQR(pixels, size, size)?.data).toBe(expected);
    expect(await courseQrPng('/p/course/123?ref=a', 'https://classes.example.org')).toMatch(/^data:image\/png;base64,/);
  });
});
