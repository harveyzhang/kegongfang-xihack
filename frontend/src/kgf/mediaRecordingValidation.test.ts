import { afterEach, describe, expect, it, vi } from 'vitest';
import { validateRecording } from './mediaRecordingValidation';

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function buffer(seconds = 2.94, peak = 0.02) {
  const samples = new Float32Array(Math.round(seconds * 16000));
  if (samples.length) samples[100] = peak;
  return {
    length: samples.length,
    sampleRate: 16000,
    duration: seconds,
    numberOfChannels: 1,
    getChannelData: () => samples
  } as unknown as AudioBuffer;
}
function audioFixture(result: AudioBuffer | Promise<AudioBuffer> = buffer()) {
  const close = vi.fn().mockResolvedValue(undefined);
  const decode = vi.fn().mockResolvedValue(result);
  vi.stubGlobal(
    'AudioContext',
    class {
      close = close;
      decodeAudioData = decode;
    }
  );
  return { close, decode };
}
function videoFixture() {
  class Video extends EventTarget {
    preload = '';
    muted = false;
    playsInline = false;
    src = '';
    duration = Number.POSITIVE_INFINITY;
    videoWidth = 640;
    videoHeight = 480;
    readyState = 2;
    error = null;
    load = vi.fn();
    pause = vi.fn();
    removeAttribute = vi.fn();
  }
  const video = new Video();
  vi.stubGlobal('document', { createElement: vi.fn(() => video) });
  vi.stubGlobal('URL', { createObjectURL: vi.fn().mockReturnValue('blob:validation'), revokeObjectURL: vi.fn() });
  return video;
}

describe('原生媒体解码验证', () => {
  it('实际音频帧给出2.94秒，并关闭AudioContext', async () => {
    const f = audioFixture();
    const result = await validateRecording(new Blob(['encoded']), 'audio');
    expect(result.durationSeconds).toBe(2.94);
    expect(f.decode).toHaveBeenCalledOnce();
    expect(f.close).toHaveBeenCalledOnce();
  });
  it('拒绝近数字零静音，保留正常极低音量', async () => {
    audioFixture(buffer(2.94, 2e-34));
    await expect(validateRecording(new Blob(['encoded silence']), 'audio')).rejects.toThrow('声音');
    audioFixture(buffer(2.94, 0.000005));
    await expect(validateRecording(new Blob(['quiet encoded']), 'audio')).resolves.toEqual({ durationSeconds: 2.94 });
  });
  it('头部垃圾、0帧、不足1秒和无解码能力均失败', async () => {
    const f = audioFixture();
    f.decode.mockRejectedValue(new DOMException('bad', 'EncodingError'));
    await expect(validateRecording(new Blob(['header']), 'audio')).rejects.toThrow('解码');
    expect(f.close).toHaveBeenCalledOnce();
    audioFixture(buffer(0));
    await expect(validateRecording(new Blob(['empty samples']), 'audio')).rejects.toThrow();
    audioFixture(buffer(0.4));
    await expect(validateRecording(new Blob(['short']), 'audio')).rejects.toThrow('1 秒');
    vi.stubGlobal('AudioContext', undefined);
    await expect(validateRecording(new Blob(['encoded']), 'audio')).rejects.toThrow('浏览器');
  });
  it('视频duration=Infinity时以解码音轨时长和有效帧判定', async () => {
    const audio = audioFixture(buffer(2.94, 0));
    const video = videoFixture();
    const validation = validateRecording(new Blob(['video and audio']), 'video');
    video.dispatchEvent(new Event('loadeddata'));
    await expect(validation).resolves.toEqual({ durationSeconds: 2.94 });
    expect(video.pause).toHaveBeenCalledOnce();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:validation');
    expect(audio.close).toHaveBeenCalledOnce();
  });
  it('没有视频帧不能只凭有效音轨通过', async () => {
    audioFixture();
    const video = videoFixture();
    video.videoWidth = 0;
    const validation = validateRecording(new Blob(['audio only']), 'video');
    video.dispatchEvent(new Event('loadeddata'));
    await expect(validation).rejects.toThrow('画面');
    expect(URL.revokeObjectURL).toHaveBeenCalledOnce();
  });
  it('验证超时会清理资源，迟到解码不能恢复成功', async () => {
    vi.useFakeTimers();
    let resolve!: (result: AudioBuffer) => void;
    const f = audioFixture(
      new Promise<AudioBuffer>((yes) => {
        resolve = yes;
      })
    );
    const validation = validateRecording(new Blob(['encoded']), 'audio');
    const assertion = expect(validation).rejects.toThrow('超时');
    await vi.advanceTimersByTimeAsync(10000);
    await assertion;
    expect(f.close).toHaveBeenCalledOnce();
    resolve(buffer());
    await Promise.resolve();
    expect(vi.getTimerCount()).toBe(0);
  });
  it('取消视频验证会立即清理context、媒体节点、URL与timer', async () => {
    vi.useFakeTimers();
    const f = audioFixture(new Promise<AudioBuffer>(() => undefined));
    const video = videoFixture();
    const controller = new AbortController();
    const validation = validateRecording(new Blob(['video']), 'video', controller.signal);
    const assertion = expect(validation).rejects.toMatchObject({ name: 'AbortError' });
    controller.abort();
    await assertion;
    expect(f.close).toHaveBeenCalledOnce();
    expect(video.pause).toHaveBeenCalledOnce();
    expect(URL.revokeObjectURL).toHaveBeenCalledOnce();
    expect(vi.getTimerCount()).toBe(0);
  });
});
