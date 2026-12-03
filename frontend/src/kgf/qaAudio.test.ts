import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';

const source = readFileSync(new URL('../views/kgf/public/CourseQaPanel.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('qa.ts', source, ts.ScriptTarget.Latest, true);
function player(scope: Record<string, unknown>) {
  const methods = ast.statements.filter(
    (node) => ts.isFunctionDeclaration(node) && ['requestController', 'stopAudio', 'playQueue'].includes(node.name?.text || '')
  );
  const code = `let generation=0, audioGeneration=0, audio=null, audioUrl='', finishAudio;
    let queue=[]; const requests=new Set(); const speechRequests=new Set();
    ${methods.map((node) => node.getText(ast)).join('\n')}
    return { playQueue, stopAudio, requests, push: (segment) => queue.push(segment) };`;
  return new Function(...Object.keys(scope), ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(scope)
  );
}

describe('问答朗读切换竞态', () => {
  it('关开朗读后旧TTS不得开始播放或清掉新播放状态，并且不取消文本流', async () => {
    const pending: Array<{ resolve: (blob: Blob) => void; signal: AbortSignal }> = [];
    const audios: FakeAudio[] = [];
    class FakeAudio {
      onended: (() => void) | null = null;
      onerror: (() => void) | null = null;
      play = vi.fn().mockResolvedValue(undefined);
      pause = vi.fn();
      removeAttribute = vi.fn();
      load = vi.fn();
      constructor(public src: string) {
        audios.push(this);
      }
    }
    const scope = {
      props: { courseId: '1' },
      speak: { value: true },
      speaking: { value: false },
      audioError: { value: '' },
      failedSegment: { value: null },
      mediaErrorMessage: String,
      URL: { createObjectURL: vi.fn().mockReturnValue('blob:new'), revokeObjectURL: vi.fn() },
      Audio: FakeAudio,
      speechQa: vi.fn(
        (_course: string, _session: string, _segment: string, signal: AbortSignal) =>
          new Promise<Blob>((resolve) => {
            pending.push({ resolve, signal });
          })
      )
    };
    const controller = player(scope);
    const textRequest = new AbortController();
    controller.requests.add(textRequest);
    controller.push({ id: 'old', sessionId: 's' });
    const old = controller.playQueue(0);
    scope.speak.value = false;
    controller.stopAudio();
    scope.speak.value = true;
    expect(pending[0].signal.aborted).toBe(true);
    expect(textRequest.signal.aborted).toBe(false);
    controller.push({ id: 'new', sessionId: 's' });
    const fresh = controller.playQueue(0);
    pending[0].resolve(new Blob(['old']));
    await old;
    expect(audios).toHaveLength(0);
    expect(scope.speaking.value).toBe(true);
    pending[1].resolve(new Blob(['new']));
    await Promise.resolve();
    await Promise.resolve();
    expect(audios).toHaveLength(1);
    expect(audios[0].play).toHaveBeenCalledOnce();
    audios[0].onended!();
    await fresh;
    expect(scope.speaking.value).toBe(false);
    expect(scope.URL.createObjectURL).toHaveBeenCalledOnce();
  });
});
