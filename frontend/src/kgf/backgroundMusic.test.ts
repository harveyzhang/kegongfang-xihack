import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';
const source = readFileSync(new URL('../views/kgf/course/components/CourseBackgroundMusic.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('bgm.ts', source, ts.ScriptTarget.Latest, true);
const functions = ast.statements
  .filter((n) => ts.isFunctionDeclaration(n) && ['save', 'remove'].includes(n.name?.text || ''))
  .map((n) => n.getText(ast))
  .join('\n');
function fixture() {
  let confirm!: () => void;
  const promise = new Promise<void>((resolve) => {
    confirm = resolve;
  });
  const scope = {
    props: { courseId: 'first' },
    editable: { value: true },
    busy: { value: false },
    file: { value: new File(['music'], 'music.mp3') },
    confirmed: { value: true },
    scope: { value: 'original' },
    volume: { value: 20 },
    ElMessageBox: { confirm: vi.fn(() => promise) },
    ElMessage: { error: vi.fn() },
    mediaErrorMessage: String,
    removeBackgroundMusic: vi.fn().mockResolvedValue(undefined),
    uploadBackgroundMusic: vi.fn(),
    load: vi.fn(),
    clearPreview: vi.fn()
  };
  const body = `let contextVersion=0; ${functions}; return {save, remove, changeCourse(id){props.courseId=id; contextVersion++}};`;
  const api = new Function(...Object.keys(scope), ts.transpileModule(body, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(scope)
  );
  return { scope, confirm, ...api };
}
describe('背景音乐课程上下文', () => {
  it('确认弹窗期间切换课程不误删新课程配乐', async () => {
    const f = fixture();
    const pending = f.remove();
    f.changeCourse('second');
    f.confirm();
    await pending;
    expect(f.scope.removeBackgroundMusic).not.toHaveBeenCalled();
  });
  it('上传完成时切换课程不清空新课程草稿', async () => {
    const f = fixture();
    let finish!: () => void;
    f.scope.uploadBackgroundMusic.mockReturnValueOnce(
      new Promise<void>((resolve) => {
        finish = resolve;
      })
    );
    const pending = f.save();
    f.changeCourse('second');
    const draft = new File(['other'], 'other.mp3');
    f.scope.file.value = draft;
    f.scope.busy.value = true;
    finish();
    await pending;
    expect(f.scope.busy.value).toBe(true);
    expect(f.scope.file.value).toBe(draft);
    expect(f.scope.load).not.toHaveBeenCalled();
  });
});
