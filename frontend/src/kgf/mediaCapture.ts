import { MAX_MEDIA_SECONDS } from './mediaAssets';
import { validateRecording, type RecordingMode, type RecordingValidation } from './mediaRecordingValidation';

export type CaptureMode = 'photo' | RecordingMode;
export interface CaptureState {
  phase: 'idle' | 'requesting' | 'live' | 'recording' | 'finalizing' | 'validating' | 'ready';
  stream: MediaStream | null;
  file: File | null;
  url: string;
  durationSeconds: number;
  error: string;
}
export interface CaptureDependencies {
  getUserMedia: (constraints: MediaStreamConstraints) => Promise<MediaStream>;
  isTypeSupported: (type: string) => boolean;
  createRecorder: (stream: MediaStream, options: MediaRecorderOptions) => MediaRecorder;
  createUrl: (blob: Blob) => string;
  revokeUrl: (url: string) => void;
  validateRecording: (blob: Blob, mode: RecordingMode, signal?: AbortSignal) => Promise<RecordingValidation>;
}

export const initialCaptureState = (): CaptureState => ({ phase: 'idle', stream: null, file: null, url: '', durationSeconds: 0, error: '' });

export function formatCaptureSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return Math.floor(bytes) + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(2) + ' KB';
  return (bytes / 1024 / 1024).toFixed(2) + ' MB';
}

export function recordingMimeType(mode: RecordingMode, supports: (type: string) => boolean): string {
  const types =
    mode === 'audio'
      ? ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg;codecs=opus']
      : ['video/webm;codecs=vp8,opus', 'video/webm', 'video/mp4'];
  return types.find(supports) || '';
}

export function captureError(error: unknown, mode: CaptureMode): string {
  const detail = error && typeof error === 'object' ? (error as { name?: unknown; message?: unknown }) : {};
  const name = typeof detail.name === 'string' ? detail.name : '';
  const device = mode === 'photo' ? '摄像头' : mode === 'audio' ? '麦克风' : '摄像头和麦克风';
  const fallback = mode === 'photo' ? '也可上传已有图片。' : mode === 'audio' ? '也可上传已有音频文件。' : '也可上传已有视频文件。';
  if (name === 'NotFoundError') return '当前浏览器未发现可用' + device + '，请检查该浏览器的设备可见性。' + fallback;
  if (name === 'NotAllowedError') return '当前浏览器未获' + device + '权限，请检查浏览器及系统权限。' + fallback;
  if (name === 'SecurityError') return '当前页面被禁止使用' + device + '，请检查安全上下文或页面权限策略。' + fallback;
  if (name === 'NotReadableError') return '当前浏览器无法读取' + device + '，可能被占用或设备连接异常。' + fallback;
  if (name === 'OverconstrainedError') return '当前' + device + '不满足浏览器采集条件，请检查设备设置。' + fallback;
  if (name === 'NotSupportedError') return '当前浏览器无法编码所选录制格式。' + fallback;
  if (name === 'AbortError') return '当前' + device + '采集已中断，请重新尝试。' + fallback;
  return typeof detail.message === 'string' && detail.message ? detail.message : '设备启动失败，请重试。' + fallback;
}

export function browserCaptureDependencies(): CaptureDependencies {
  return {
    getUserMedia: (constraints) => {
      if (!navigator.mediaDevices?.getUserMedia)
        return Promise.reject(new Error('当前浏览器不支持采集，或页面不是 HTTPS / localhost；请改用上传文件。'));
      return navigator.mediaDevices.getUserMedia(constraints);
    },
    isTypeSupported: (type) => typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported(type),
    createRecorder: (stream, options) => new MediaRecorder(stream, options),
    createUrl: (blob) => URL.createObjectURL(blob),
    revokeUrl: (url) => URL.revokeObjectURL(url),
    validateRecording
  };
}

/** 只管理本地草稿；停止后的末块与原生解码均完成，才开放上传。 */
export function createMediaCapture(state: CaptureState, deps: CaptureDependencies, limits: { maxSeconds?: number; maxAudioMB?: number } = {}) {
  const maxSeconds = Math.max(1, Math.min(MAX_MEDIA_SECONDS, limits.maxSeconds ?? MAX_MEDIA_SECONDS));
  const maxAudioMB = Math.max(1, Math.min(25, limits.maxAudioMB ?? 25));
  let generation = 0;
  let recorder: MediaRecorder | null = null;
  let progressTimer: ReturnType<typeof setInterval> | undefined;
  let finalizingTimer: ReturnType<typeof setTimeout> | undefined;
  let validation: AbortController | undefined;
  let trackListeners: Array<() => void> = [];
  let startedAt = 0;
  let mode: CaptureMode = 'photo';
  const stopTracks = (stream: MediaStream | null) => stream?.getTracks().forEach((track) => track.stop());
  const clearTimers = () => {
    clearInterval(progressTimer);
    progressTimer = undefined;
    clearTimeout(finalizingTimer);
    finalizingTimer = undefined;
  };
  const releaseStream = () => {
    for (const remove of trackListeners) remove();
    trackListeners = [];
    stopTracks(state.stream);
    state.stream = null;
  };
  const detachRecorder = () => {
    if (!recorder) return;
    recorder.ondataavailable = null;
    recorder.onstop = null;
    recorder.onerror = null;
    if (recorder.state !== 'inactive') {
      try {
        recorder.stop();
      } catch {
        /* 取消仍须继续关闭所有设备与资源。 */
      }
    }
    recorder = null;
  };
  const cancel = () => {
    generation++;
    validation?.abort();
    validation = undefined;
    clearTimers();
    detachRecorder();
    releaseStream();
    if (state.url) deps.revokeUrl(state.url);
    Object.assign(state, initialCaptureState());
  };
  const fail = (error: unknown) => {
    const message = captureError(error, mode);
    cancel();
    state.error = message;
  };
  const stop = () => {
    if (state.phase !== 'recording') return;
    state.phase = 'finalizing';
    clearInterval(progressTimer);
    progressTimer = undefined;
    const current = generation;
    finalizingTimer = setTimeout(() => {
      if (current === generation && state.phase === 'finalizing') fail(new Error('录制未能正常结束，已关闭设备；请重录或上传已有文件。'));
    }, 5000);
    try {
      if (recorder && recorder.state !== 'inactive') recorder.stop();
    } catch (error) {
      fail(error);
    }
    // 此处不停止轨道：等待最终 dataavailable 和 stop，再释放流。
  };
  const save = (blob: Blob, type: string) => {
    const extension = type === 'image/png' ? 'png' : type.includes('mp4') ? 'mp4' : type.includes('ogg') ? 'ogg' : 'webm';
    const file = new File([blob], '讲师' + (mode === 'photo' ? '照片' : mode === 'audio' ? '录音' : '录像') + '-' + Date.now() + '.' + extension, {
      type
    });
    const url = deps.createUrl(file);
    state.file = file;
    state.url = url;
    state.error = '';
    state.phase = 'ready';
  };

  return {
    cancel,
    stop,
    async start(nextMode: CaptureMode) {
      cancel();
      mode = nextMode;
      const current = generation;
      state.phase = 'requesting';
      try {
        const mimeType = nextMode === 'photo' ? '' : recordingMimeType(nextMode, deps.isTypeSupported);
        if (nextMode !== 'photo' && !mimeType) throw new Error('此浏览器没有兼容的录制格式，请使用拍照或上传文件。');
        const stream = await deps.getUserMedia({ video: nextMode !== 'audio', audio: nextMode !== 'photo' });
        if (current !== generation) {
          stopTracks(stream);
          return;
        }
        state.stream = stream;
        const requiredKinds = nextMode === 'photo' ? ['video'] : nextMode === 'audio' ? ['audio'] : ['video', 'audio'];
        if (requiredKinds.some((kind) => !stream.getTracks().some((track) => track.kind === kind && track.readyState === 'live'))) {
          throw new DOMException('No live requested track', 'NotFoundError');
        }
        for (const track of stream.getTracks()) {
          const ended = () => {
            if (current !== generation) return;
            if (state.phase === 'live') fail(new Error('当前浏览器的摄像头连接已结束，请重试或上传已有图片。'));
            else if (state.phase === 'recording') stop();
          };
          track.addEventListener('ended', ended);
          trackListeners.push(() => track.removeEventListener('ended', ended));
        }
        if (nextMode === 'photo') {
          state.phase = 'live';
          return;
        }
        const maxMB = nextMode === 'audio' ? maxAudioMB : 100;
        const chunks: Blob[] = [];
        let bytes = 0;
        let recordingFailure = '';
        recorder = deps.createRecorder(stream, { mimeType });
        const activeRecorder = recorder;
        recorder.ondataavailable = (event) => {
          if (current !== generation || recordingFailure || !event.data.size) return;
          bytes += event.data.size;
          if (bytes > maxMB * 1024 * 1024) {
            recordingFailure = '录制超过 ' + maxMB + ' MB，已停止，请缩短内容后重录。';
            stop();
          } else chunks.push(event.data);
        };
        recorder.onerror = () => {
          if (current !== generation) return;
          recordingFailure = '录制失败，请重新录制或上传已有文件。';
          stop();
        };
        recorder.onstop = async () => {
          if (current !== generation || activeRecorder !== recorder) return;
          clearTimers();
          activeRecorder.ondataavailable = null;
          activeRecorder.onstop = null;
          activeRecorder.onerror = null;
          recorder = null;
          releaseStream();
          if (recordingFailure || !bytes) {
            fail(new Error(recordingFailure || '没有录到有效内容，请重新录制。'));
            return;
          }
          const type = (activeRecorder.mimeType || mimeType).split(';')[0];
          const blob = new Blob(chunks, { type });
          state.phase = 'validating';
          const controller = new AbortController();
          validation = controller;
          try {
            const verified = await deps.validateRecording(blob, nextMode, controller.signal);
            if (current !== generation || controller.signal.aborted) return;
            if (!Number.isFinite(verified.durationSeconds) || verified.durationSeconds < 1) throw new Error('有效录制不足 1 秒，请重新录制。');
            if (verified.durationSeconds > maxSeconds) throw new Error('实际录制超过 ' + maxSeconds + ' 秒，请缩短后重新录制。');
            state.durationSeconds = verified.durationSeconds;
            validation = undefined;
            save(blob, type);
          } catch (error) {
            if (current === generation && !controller.signal.aborted) fail(error);
          }
        };
        startedAt = Date.now();
        recorder.start(250);
        state.phase = 'recording';
        // 时钟只控制进度与停止请求，最终时长必须来自原生解码。
        progressTimer = setInterval(() => {
          state.durationSeconds = Math.max(0, Math.floor((Date.now() - startedAt) / 1000));
          if (state.durationSeconds >= maxSeconds) stop();
        }, 250);
      } catch (error) {
        if (current === generation) fail(error);
      }
    },
    snapshot(blob: Blob | null) {
      if (state.phase !== 'live' || mode !== 'photo') return;
      if (!blob || !blob.size || blob.size > 100 * 1024 * 1024) {
        state.error = '拍照失败，请重试。';
        return;
      }
      releaseStream();
      try {
        save(blob, 'image/png');
      } catch (error) {
        fail(error);
      }
    }
  };
}
