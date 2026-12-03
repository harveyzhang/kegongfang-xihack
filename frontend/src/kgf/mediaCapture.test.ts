import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  captureError,
  createMediaCapture,
  formatCaptureSize,
  initialCaptureState,
  recordingMimeType,
  type CaptureDependencies
} from './mediaCapture';

afterEach(() => vi.useRealTimers());

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<T>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
}
function makeStream() {
  const tracks = ['audio', 'video'].map((kind) => {
    const track = Object.assign(new EventTarget(), { kind, readyState: 'live', stop: vi.fn() });
    track.stop.mockImplementation(() => {
      track.readyState = 'ended';
    });
    return track;
  });
  return { tracks, stream: { getTracks: () => tracks } as unknown as MediaStream };
}
function fixture(limits = {}) {
  let current = makeStream();
  const recorder = {
    state: 'inactive',
    mimeType: 'audio/webm;codecs=opus',
    ondataavailable: null as ((event: { data: Blob }) => void) | null,
    onstop: null as (() => Promise<void> | void) | null,
    onerror: null as (() => void) | null,
    start: vi.fn(() => {
      recorder.state = 'recording';
    }),
    stop: vi.fn(() => {
      recorder.state = 'inactive';
    })
  };
  const deps: CaptureDependencies = {
    getUserMedia: vi.fn(async () => {
      current = makeStream();
      return current.stream;
    }),
    isTypeSupported: () => true,
    createRecorder: (_stream, options) => {
      recorder.mimeType = options.mimeType || 'audio/webm';
      return recorder as unknown as MediaRecorder;
    },
    createUrl: vi.fn().mockReturnValue('blob:validated'),
    revokeUrl: vi.fn(),
    // 仅模拟解码器契约；可播放性另由原生验证器和浏览器回归证明。
    validateRecording: vi.fn().mockResolvedValue({ durationSeconds: 2.94 })
  };
  const state = initialCaptureState();
  const capture = createMediaCapture(state, deps, limits);
  const emit = (blob: Blob) => recorder.ondataavailable?.({ data: blob });
  const finish = async (last = new Blob(['final encoded bytes'])) => {
    emit(last);
    recorder.state = 'inactive';
    await recorder.onstop?.();
  };
  return { state, capture, deps, recorder, emit, finish, tracks: () => current.tracks };
}

describe('采集结束与原生解码门禁', () => {
  it('没有任何数据时不启动解码，也不生成草稿', async () => {
    const f = fixture();
    await f.capture.start('audio');
    f.capture.stop();
    await f.finish(new Blob([]));
    expect(f.state.phase).toBe('idle');
    expect(f.state.file).toBeNull();
    expect(f.deps.validateRecording).not.toHaveBeenCalled();
    expect(f.tracks().every((track) => track.stop.mock.calls.length === 1)).toBe(true);
  });

  it('结束录制期间取消后，已排队的stop不能创建迟到草稿', async () => {
    vi.useFakeTimers();
    const f = fixture();
    await f.capture.start('audio');
    f.emit(new Blob(['pending final data']));
    f.capture.stop();
    const queuedStop = f.recorder.onstop;
    f.capture.cancel();
    await queuedStop?.();
    expect(f.state.phase).toBe('idle');
    expect(f.state.file).toBeNull();
    expect(f.deps.validateRecording).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
  });
  it('等待异步末块，验证前不设file，最终使用真实浮点时长', async () => {
    vi.useFakeTimers();
    const f = fixture();
    const validation = deferred<{ durationSeconds: number }>();
    vi.mocked(f.deps.validateRecording).mockReturnValue(validation.promise);
    await f.capture.start('audio');
    f.emit(new Blob(['first']));
    vi.advanceTimersByTime(3100);
    f.capture.stop();
    expect(f.state.phase).toBe('finalizing');
    expect(f.state.file).toBeNull();
    expect(f.tracks().every((track) => track.stop.mock.calls.length === 0)).toBe(true);
    const completed = f.finish(new Blob(['last']));
    expect(f.state.phase).toBe('validating');
    expect(f.state.file).toBeNull();
    expect(f.tracks().every((track) => track.stop.mock.calls.length === 1)).toBe(true);
    expect(await vi.mocked(f.deps.validateRecording).mock.calls[0][0].text()).toBe('firstlast');
    validation.resolve({ durationSeconds: 2.94 });
    await completed;
    expect(f.state.phase).toBe('ready');
    expect(f.state.durationSeconds).toBe(2.94);
    expect(f.state.file?.type).toBe('audio/webm');
    expect(vi.getTimerCount()).toBe(0);
    f.capture.cancel();
    expect(f.deps.revokeUrl).toHaveBeenCalledWith('blob:validated');
  });

  it.each(['无法解码，只有容器头', '没有检测到有效声音'])('非零字节但验证失败不提供上传文件：%s', async (message) => {
    const f = fixture();
    vi.mocked(f.deps.validateRecording).mockRejectedValue(new Error(message));
    await f.capture.start('audio');
    f.capture.stop();
    await f.finish(new Blob(['header']));
    expect(f.state.phase).toBe('idle');
    expect(f.state.error).toContain(message);
    expect(f.state.file).toBeNull();
    expect(f.deps.createUrl).not.toHaveBeenCalled();
  });

  it.each([0, 0.4, Number.NaN, Number.POSITIVE_INFINITY])('无效真实时长%s不被强制记为1秒', async (durationSeconds) => {
    const f = fixture();
    vi.mocked(f.deps.validateRecording).mockResolvedValue({ durationSeconds });
    await f.capture.start('audio');
    f.capture.stop();
    await f.finish();
    expect(f.state.phase).toBe('idle');
    expect(f.state.file).toBeNull();
  });

  it('设备自动结束也经解码，不沿用计时器中的0秒', async () => {
    const f = fixture();
    await f.capture.start('audio');
    expect(f.state.durationSeconds).toBe(0);
    await f.finish();
    expect(f.state.phase).toBe('ready');
    expect(f.state.durationSeconds).toBe(2.94);
    expect(f.tracks().every((track) => track.stop.mock.calls.length === 1)).toBe(true);
  });

  it('验证中取消中止信号，迟到结果不能复活文件', async () => {
    const f = fixture();
    const validation = deferred<{ durationSeconds: number }>();
    vi.mocked(f.deps.validateRecording).mockReturnValue(validation.promise);
    await f.capture.start('audio');
    const finishing = f.finish();
    const signal = vi.mocked(f.deps.validateRecording).mock.calls[0][2];
    f.capture.cancel();
    expect(signal?.aborted).toBe(true);
    validation.resolve({ durationSeconds: 2 });
    await finishing;
    expect(f.state.phase).toBe('idle');
    expect(f.state.file).toBeNull();
    expect(f.deps.createUrl).not.toHaveBeenCalled();
  });

  it('验证中切换拍照，旧录音结果不覆盖新流', async () => {
    const f = fixture();
    const validation = deferred<{ durationSeconds: number }>();
    vi.mocked(f.deps.validateRecording).mockReturnValue(validation.promise);
    await f.capture.start('audio');
    const finishing = f.finish();
    await f.capture.start('photo');
    const camera = f.state.stream;
    validation.resolve({ durationSeconds: 2 });
    await finishing;
    expect(f.state.phase).toBe('live');
    expect(f.state.stream).toBe(camera);
    expect(f.state.file).toBeNull();
    f.capture.cancel();
  });

  it('stop事件丢失时限时关闭设备，不永久卡在finalizing', async () => {
    vi.useFakeTimers();
    const f = fixture();
    await f.capture.start('audio');
    f.capture.stop();
    vi.advanceTimersByTime(5000);
    expect(f.state.phase).toBe('idle');
    expect(f.state.error).toContain('结束');
    expect(f.state.file).toBeNull();
    expect(f.tracks().every((track) => track.stop.mock.calls.length === 1)).toBe(true);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('音轨意外结束请求停止并回收所有轨道', async () => {
    const f = fixture();
    await f.capture.start('video');
    const track = f.tracks()[0];
    track.readyState = 'ended';
    track.dispatchEvent(new Event('ended'));
    expect(f.recorder.stop).toHaveBeenCalledOnce();
    expect(f.state.phase).toBe('finalizing');
    await f.finish();
    expect(f.state.phase).toBe('ready');
  });

  it('权限窗口取消后的迟到流仍会关闭', async () => {
    const f = fixture();
    const acquired = deferred<MediaStream>();
    const old = makeStream();
    vi.mocked(f.deps.getUserMedia).mockReturnValue(acquired.promise);
    const pending = f.capture.start('photo');
    f.capture.cancel();
    acquired.resolve(old.stream);
    await pending;
    expect(old.tracks.every((track) => track.stop.mock.calls.length === 1)).toBe(true);
    expect(f.state.phase).toBe('idle');
  });

  it('QA30秒/5MB按真实解码裁定，不把超长结果截成30秒', async () => {
    vi.useFakeTimers();
    const f = fixture({ maxSeconds: 30, maxAudioMB: 5 });
    await f.capture.start('audio');
    vi.advanceTimersByTime(30000);
    expect(f.state.phase).toBe('finalizing');
    vi.mocked(f.deps.validateRecording).mockResolvedValue({ durationSeconds: 30.1 });
    await f.finish();
    expect(f.state.file).toBeNull();
    expect(f.state.error).toContain('30');
    await f.capture.start('audio');
    f.emit({ size: 6 * 1024 * 1024 } as Blob);
    await f.finish();
    expect(f.state.error).toContain('5 MB');
    expect(f.state.file).toBeNull();
    expect(vi.getTimerCount()).toBe(0);
  });

  it('拍照只申请video，NotFound不声称本机或麦克风缺失', async () => {
    const f = fixture();
    vi.mocked(f.deps.getUserMedia).mockRejectedValue(new DOMException('missing', 'NotFoundError'));
    await f.capture.start('photo');
    expect(f.deps.getUserMedia).toHaveBeenCalledWith({ video: true, audio: false });
    expect(f.state.error).toContain('当前浏览器未发现可用摄像头');
    expect(f.state.error).not.toContain('麦克风');
    expect(f.state.error).toContain('上传');
  });

  it('尺寸使用B/KB/MB，并按模式区分设备错误', () => {
    expect(formatCaptureSize(991)).toBe('991 B');
    expect(formatCaptureSize(47639)).toBe('46.52 KB');
    expect(formatCaptureSize(1024 * 1024)).toBe('1.00 MB');
    expect(captureError({ name: 'NotAllowedError' }, 'audio')).toContain('麦克风权限');
    expect(captureError({ name: 'NotReadableError' }, 'photo')).toContain('摄像头');
    expect(recordingMimeType('audio', (mime) => mime === 'audio/mp4')).toBe('audio/mp4');
  });
});
