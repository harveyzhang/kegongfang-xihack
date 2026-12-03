import { readFileSync } from 'node:fs';
import { computed, effectScope, reactive, ref, toRaw, watch } from 'vue';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ts from 'typescript';
import { createMediaCapture, initialCaptureState, type CaptureDependencies } from './mediaCapture';

const source = readFileSync(new URL('../views/kgf/assets/MediaCaptureDialog.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('capture-dialog.ts', source, ts.ScriptTarget.Latest, true);
const setups: Array<() => void> = [];
afterEach(() => setups.splice(0).forEach((dispose) => dispose()));

/** 执行弹窗自己的 setup 和真实 Vue watch，只替换设备依赖；不读取摄像头或麦克风。 */
function fixture() {
  const deps: CaptureDependencies = {
    getUserMedia: vi.fn().mockRejectedValue(new DOMException('missing', 'NotFoundError')),
    isTypeSupported: () => true,
    createRecorder: vi.fn(),
    createUrl: vi.fn(),
    revokeUrl: vi.fn(),
    validateRecording: vi.fn()
  };
  let unmount: () => void = () => {};
  const scope = {
    computed,
    reactive,
    ref,
    watch,
    onBeforeUnmount: (callback: () => void) => (unmount = callback),
    defineEmits: () => vi.fn(),
    createMediaCapture,
    initialCaptureState,
    browserCaptureDependencies: () => deps
  };
  const body = ast.statements
    .filter((node) => !ts.isImportDeclaration(node))
    .map((node) => node.getText(ast))
    .join('\n');
  const code = ts.transpileModule(body + '\nreturn { mode, state, capture };', { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText;
  const effects = effectScope();
  const api = effects.run(() => new Function(...Object.keys(scope), code)(...Object.values(scope)));
  setups.push(() => {
    unmount();
    effects.stop();
  });
  return { ...api, deps };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<T>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
}

describe('采集弹窗模式切换', () => {
  it('拍照失败后切录音立即清理旧相机提示，切换本身不请求设备', async () => {
    const f = fixture();
    expect(f.deps.getUserMedia).not.toHaveBeenCalled();
    await f.capture.start(f.mode.value);
    expect(f.state.error).toContain('摄像头');
    f.mode.value = 'audio';
    expect(f.state.error).toBe('');
    expect(f.state.phase).toBe('idle');
    expect(f.deps.getUserMedia).toHaveBeenCalledOnce();
  });

  it('用户在录音模式点击开始后仅请求麦克风，NotFound只提示音频设备与文件', async () => {
    const f = fixture();
    f.mode.value = 'audio';
    expect(f.deps.getUserMedia).not.toHaveBeenCalled();
    await f.capture.start(f.mode.value);
    expect(f.deps.getUserMedia).toHaveBeenCalledWith({ video: false, audio: true });
    expect(f.state.error).toContain('当前浏览器未发现可用麦克风');
    expect(f.state.error).toContain('音频文件');
    expect(f.state.error).not.toMatch(/摄像头|图片|权限/);
  });

  it('模式改变后旧getUserMedia拒绝不能把相机错误带到录音页', async () => {
    const f = fixture();
    const request = deferred<MediaStream>();
    vi.mocked(f.deps.getUserMedia).mockReturnValue(request.promise);
    const pending = f.capture.start('photo');
    f.mode.value = 'audio';
    request.reject(new DOMException('missing camera', 'NotFoundError'));
    await pending;
    expect(f.state.phase).toBe('idle');
    expect(f.state.error).toBe('');
    expect(f.deps.getUserMedia).toHaveBeenCalledOnce();
  });

  it('模式改变后旧相机流迟到会关闭所有轨道，不挂载到录音页', async () => {
    const f = fixture();
    const request = deferred<MediaStream>();
    const track = Object.assign(new EventTarget(), { kind: 'video', readyState: 'live', stop: vi.fn() });
    const stream = { getTracks: () => [track] } as unknown as MediaStream;
    vi.mocked(f.deps.getUserMedia).mockReturnValue(request.promise);
    const pending = f.capture.start('photo');
    f.mode.value = 'audio';
    request.resolve(stream);
    await pending;
    expect(track.stop).toHaveBeenCalledOnce();
    expect(f.state.stream).toBeNull();
    expect(f.state.phase).toBe('idle');
    expect(f.state.error).toBe('');
    expect(f.deps.createRecorder).not.toHaveBeenCalled();
  });

  it('迟到的旧相机流不能覆盖或关闭用户后来开始的录音流', async () => {
    const f = fixture();
    const request = deferred<MediaStream>();
    const camera = Object.assign(new EventTarget(), { kind: 'video', readyState: 'live', stop: vi.fn() });
    const microphone = Object.assign(new EventTarget(), { kind: 'audio', readyState: 'live', stop: vi.fn() });
    const audioStream = { getTracks: () => [microphone] } as unknown as MediaStream;
    const recorder = {
      state: 'inactive',
      start() {
        this.state = 'recording';
      },
      stop() {
        this.state = 'inactive';
      }
    };
    vi.mocked(f.deps.createRecorder).mockReturnValue(recorder as unknown as MediaRecorder);
    vi.mocked(f.deps.getUserMedia).mockReturnValueOnce(request.promise).mockResolvedValueOnce(audioStream);
    const old = f.capture.start('photo');
    f.mode.value = 'audio';
    await f.capture.start(f.mode.value);
    request.resolve({ getTracks: () => [camera] } as unknown as MediaStream);
    await old;
    expect(camera.stop).toHaveBeenCalledOnce();
    expect(microphone.stop).not.toHaveBeenCalled();
    expect(toRaw(f.state.stream)).toBe(audioStream);
    expect(f.state.phase).toBe('recording');
    expect(f.state.error).toBe('');
  });
});
