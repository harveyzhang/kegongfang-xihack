import { afterEach, describe, expect, it, vi } from 'vitest';
import { effectScope, nextTick, onScopeDispose, ref } from 'vue';

const f = vi.hoisted(() => ({ visibility: undefined as any, stream: undefined as any, source: vi.fn(), notify: vi.fn(), addNotice: vi.fn() }));
vi.mock('@/utils/auth', () => ({ getToken: () => 'private-test-token' }));
vi.mock('@/store/modules/notice', () => ({ useNoticeStore: () => ({ addNotice: f.addNotice }) }));
vi.mock('element-plus', () => ({ ElNotification: f.notify }));
vi.mock('@vueuse/core', () => ({
  useDocumentVisibility: () => f.visibility,
  useEventSource: (...args: any[]) => {
    f.source(...args);
    if (args[2]?.immediate !== false) f.stream.open();
    onScopeDispose(f.stream.close);
    return f.stream;
  }
}));
import { initSSE } from '../utils/sse';

function start(visibility: string) {
  vi.stubEnv('VITE_APP_SSE', 'true');
  vi.stubEnv('VITE_APP_CLIENT_ID', 'test-client');
  f.visibility = ref(visibility);
  f.stream = { data: ref(null), error: ref(null), open: vi.fn(), close: vi.fn() };
  const scope = effectScope();
  scope.run(() => initSSE('/dev-api/resource/sse'));
  return scope;
}
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllEnvs();
  f.source.mockClear();
});

describe('系统通知连接随页面可见性释放', () => {
  it('隐藏页面不打开连接，切回打开，隐藏立即关闭，卸载释放', async () => {
    const scope = start('hidden');
    expect(f.stream.open).not.toHaveBeenCalled();
    f.visibility.value = 'visible';
    await nextTick();
    expect(f.stream.open).toHaveBeenCalledOnce();
    f.stream.close.mockClear();
    f.visibility.value = 'hidden';
    await nextTick();
    expect(f.stream.close).toHaveBeenCalledOnce();
    scope.stop();
    expect(f.stream.close).toHaveBeenCalledTimes(2);
  });
  it('显式关闭默认自动连接，避免隐藏页先占一个请求', () => {
    const scope = start('visible');
    expect(f.source.mock.calls.at(-1)?.[2]).toMatchObject({ immediate: false, autoConnect: false });
    expect(f.stream.open).toHaveBeenCalledOnce();
    scope.stop();
  });
  it('连接错误不向日志输出包含会话参数的原始事件', async () => {
    const log = vi.spyOn(console, 'log').mockImplementation(() => undefined);
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    const scope = start('visible');
    f.stream.error.value = { target: { url: '/sse?Authorization=Bearer private-test-token' } };
    await nextTick();
    expect(JSON.stringify([...log.mock.calls, ...warn.mock.calls])).not.toContain('private-test-token');
    scope.stop();
  });
});
