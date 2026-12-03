import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';

const source = readFileSync(new URL('../views/kgf/public/CourseQaPanel.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('qa.ts', source, ts.ScriptTarget.Latest, true);
function fixture() {
  const scope = {
    captureState: { phase: 'ready', file: new File(['encoded'], 'recording.webm'), url: 'blob:recording', error: '' },
    capturePreviewPlayable: { value: false },
    recognizing: { value: false },
    question: { value: '' },
    transcript: { value: '' },
    props: { courseId: '1' },
    requestController: () => new AbortController(),
    session: vi.fn().mockResolvedValue({ sessionId: 's' }),
    transcribeQa: vi.fn().mockResolvedValue({ text: 'test' }),
    capture: { cancel: vi.fn() },
    mediaErrorMessage: String
  };
  const methods = ast.statements.filter(
    (n) => ts.isFunctionDeclaration(n) && ['recognize', 'capturePreviewReady', 'capturePreviewFailed'].includes(n.name?.text || '')
  );
  const code =
    'let generation=0; const requests=new Set(); ' +
    methods.map((n) => n.getText(ast)).join('\n') +
    '; return {recognize, ready: typeof capturePreviewReady === "function" ? capturePreviewReady : null, failed: typeof capturePreviewFailed === "function" ? capturePreviewFailed : null};';
  const api = new Function(...Object.keys(scope), ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(scope)
  );
  return { scope, ...api };
}
describe('问答录音预览与付费识别门禁', () => {
  it('控制器解码通过但播放器尚未就绪时，不发送识别请求', async () => {
    const f = fixture();
    await f.recognize();
    expect(f.scope.session).not.toHaveBeenCalled();
    expect(f.scope.transcribeQa).not.toHaveBeenCalled();
  });
  it('当前播放器报错阻止识别，旧URL事件不能影响新草稿', async () => {
    const f = fixture();
    f.ready({ currentTarget: { currentSrc: 'blob:recording', readyState: 4 } });
    expect(f.scope.capturePreviewPlayable.value).toBe(true);
    f.failed({ currentTarget: { getAttribute: () => 'blob:old' } });
    expect(f.scope.capturePreviewPlayable.value).toBe(true);
    f.failed({ currentTarget: { getAttribute: () => 'blob:recording' } });
    await f.recognize();
    expect(f.scope.transcribeQa).not.toHaveBeenCalled();
    expect(f.scope.capturePreviewPlayable.value).toBe(false);
  });
  it('ASR网络失败保留已验证预览并允许显式重试', async () => {
    const f = fixture();
    f.ready({ currentTarget: { currentSrc: 'blob:recording', readyState: 4 } });
    f.scope.transcribeQa.mockRejectedValueOnce(new Error('network failed'));
    await f.recognize();
    expect(f.scope.capturePreviewPlayable.value).toBe(true);
    expect(f.scope.capture.cancel).not.toHaveBeenCalled();
    await f.recognize();
    expect(f.scope.transcribeQa).toHaveBeenCalledTimes(2);
    expect(f.scope.capture.cancel).toHaveBeenCalledOnce();
  });
});
