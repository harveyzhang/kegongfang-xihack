import { MAX_MEDIA_SECONDS } from './mediaAssets';

export type RecordingMode = 'audio' | 'video';
export interface RecordingValidation {
  durationSeconds: number;
}
const VALIDATION_TIMEOUT_MS = 10000;
// 只拦近数字零（约 -140 dBFS），不拿正常低音量或短暂停顿当成静音。
const MIN_AUDIO_PEAK = 1e-7;
const abortError = () => new DOMException('媒体验证已取消', 'AbortError');

/** 原生解码；不访问设备、不上传。取消时关闭资源并丢弃不可强制中止的迟到解码结果。 */
export function validateRecording(blob: Blob, mode: RecordingMode, signal?: AbortSignal): Promise<RecordingValidation> {
  return new Promise((resolve, reject) => {
    let settled = false;
    const cleanups: Array<() => void> = [];
    const finish = (error?: unknown, result?: RecordingValidation) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      signal?.removeEventListener('abort', cancel);
      for (const clean of cleanups.reverse()) {
        try {
          clean();
        } catch {
          /* 清理失败也不能接受迟到结果。 */
        }
      }
      if (error) reject(error);
      else resolve(result!);
    };
    const cancel = () => finish(abortError());
    const timer = setTimeout(() => finish(new Error('媒体解码验证超时，请重新录制或上传已有文件。')), VALIDATION_TIMEOUT_MS);
    const requireActive = () => {
      if (settled || signal?.aborted) throw abortError();
    };
    signal?.addEventListener('abort', cancel, { once: true });
    if (signal?.aborted) {
      cancel();
      return;
    }

    const audio = async (): Promise<number> => {
      requireActive();
      const AudioContextClass =
        globalThis.AudioContext ?? (globalThis as typeof globalThis & { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (!AudioContextClass) throw new Error('当前浏览器不支持录音解码验证，请使用支持的浏览器或上传已有文件。');
      const context = new AudioContextClass({ sampleRate: 16000 });
      cleanups.push(() => {
        void context.close().catch(() => undefined);
      });
      const bytes = await blob.arrayBuffer();
      requireActive();
      let decoded: AudioBuffer;
      try {
        decoded = await context.decodeAudioData(bytes);
      } catch {
        throw new Error(
          mode === 'audio'
            ? '录音无法解码，可能没有有效音频；请重新录制或上传已有音频文件。'
            : '录像音轨无法解码，无法确认真实时长；请重新录制或上传已有视频文件。'
        );
      }
      requireActive();
      const seconds = decoded.length / decoded.sampleRate;
      if (
        !Number.isFinite(seconds) ||
        decoded.length <= 0 ||
        decoded.sampleRate <= 0 ||
        decoded.numberOfChannels < 1 ||
        decoded.numberOfChannels > 8
      ) {
        throw new Error('没有取得有效的音频样本，请重新录制或上传已有文件。');
      }
      if (seconds < 1) throw new Error('有效录制不足 1 秒，请至少录制 1 秒内容后再试。');
      if (seconds > MAX_MEDIA_SECONDS) throw new Error('实际录制时长超过 600 秒，请缩短后重录。');
      if (mode === 'audio') {
        let audible = false;
        for (let channel = 0; channel < decoded.numberOfChannels && !audible; channel++) {
          const samples = decoded.getChannelData(channel);
          if (samples.length !== decoded.length) throw new Error('录音样本不完整，请重新录制。');
          for (let index = 0; index < samples.length; index++) {
            if (Number.isFinite(samples[index]) && Math.abs(samples[index]) > MIN_AUDIO_PEAK) {
              audible = true;
              break;
            }
          }
        }
        if (!audible) throw new Error('没有检测到有效声音，请确认当前浏览器的麦克风输入后重新录制，或上传音频文件。');
      }
      return seconds;
    };
    const videoFrame = (): Promise<void> =>
      new Promise((frameReady, frameFailed) => {
        requireActive();
        const video = document.createElement('video');
        const url = URL.createObjectURL(blob);
        const loaded = () => {
          if (video.readyState >= 2 && video.videoWidth > 0 && video.videoHeight > 0) frameReady();
          else frameFailed(new Error('录像未能解码出有效画面，请重新录制或上传已有视频文件。'));
        };
        const failed = () => frameFailed(new Error('录像画面无法播放，请重新录制或上传已有视频文件。'));
        video.addEventListener('loadeddata', loaded);
        video.addEventListener('error', failed);
        cleanups.push(() => {
          video.removeEventListener('loadeddata', loaded);
          video.removeEventListener('error', failed);
          video.pause();
          video.removeAttribute('src');
          video.load();
          URL.revokeObjectURL(url);
        });
        video.preload = 'auto';
        video.muted = true;
        video.playsInline = true;
        video.src = url;
        video.load();
        // WebM 的 video.duration 可以为 Infinity，时长取真实音轨解码，画面单独证明。
      });
    try {
      const maxBytes = (mode === 'audio' ? 25 : 100) * 1024 * 1024;
      if (!blob.size || blob.size > maxBytes) throw new Error('录制文件为空或超过大小限制，请重新录制。');
      const decoded = audio();
      const frame = mode === 'video' ? videoFrame() : Promise.resolve();
      void Promise.all([decoded, frame]).then(
        ([durationSeconds]) => finish(undefined, { durationSeconds }),
        (error) => finish(error)
      );
    } catch (error) {
      finish(error);
    }
  });
}
