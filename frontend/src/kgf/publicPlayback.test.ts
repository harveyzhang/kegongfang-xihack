import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';

// 直接执行页面的播放失败处理函数，防止移除视觉效果后残留不存在的状态引用。
const source = readFileSync(new URL('../views/kgf/public/CoursePage.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('playback.ts', source, ts.ScriptTarget.Latest, true);
function handler(name: string, scope: Record<string, unknown>) {
  const statement = ast.statements.find((node) =>
    ts.isFunctionDeclaration(node)
      ? node.name?.text === name
      : ts.isVariableStatement(node) && node.declarationList.declarations.some((declaration) => declaration.name.getText(ast) === name)
  );
  if (!statement) throw new Error(`播放函数 ${name} 不存在`);
  const code = ts.transpileModule(`${statement.getText(ast)}\nreturn ${name};`, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText;
  return new Function(...Object.keys(scope), code)(...Object.values(scope));
}

describe('公开课播放错误恢复', () => {
  it('用户播放被拒绝时显示错误，自动播放被拒绝时不误报，也不会再触发 ReferenceError', async () => {
    const audioError = { value: false };
    const togglePlay = handler('togglePlay', {
      audioEl: { value: { paused: true, play: vi.fn().mockRejectedValue(new Error('play denied')) } },
      current: { value: { audioUrl: '/audio' } },
      ended: { value: false },
      currentMs: { value: 0 },
      ensureGraph: vi.fn(),
      ctx: { resume: vi.fn().mockResolvedValue(undefined) },
      audioError,
      console: { warn: vi.fn() }
    });
    await expect(togglePlay()).resolves.toBeUndefined();
    expect(audioError.value).toBe(true);
    await expect(togglePlay(true)).resolves.toBeUndefined();
    expect(audioError.value).toBe(false);
  });

  it('媒体加载错误只改变错误状态，空音源不误报', () => {
    const audioError = { value: false };
    const current = { value: { audioUrl: '/audio' } };
    const onAudioError = handler('onAudioError', { current, audioError });
    expect(onAudioError).not.toThrow();
    expect(audioError.value).toBe(true);
    audioError.value = false;
    current.value.audioUrl = '';
    onAudioError();
    expect(audioError.value).toBe(false);
  });
});
