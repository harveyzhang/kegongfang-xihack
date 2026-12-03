import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import { parse } from '@vue/compiler-sfc';
import ts from 'typescript';

const { descriptor } = parse(readFileSync(new URL('./index.vue', import.meta.url), 'utf8'));
const ast = ts.createSourceFile('FileUpload.ts', descriptor.scriptSetup!.content, ts.ScriptTarget.Latest, true);
const registration = ast.statements.find(
  (node) => ts.isExpressionStatement(node) && ts.isCallExpression(node.expression) && node.expression.expression.getText(ast) === 'watch'
) as ts.ExpressionStatement;
const callback = (registration.expression as ts.CallExpression).arguments[1].getText(ast);

function fixture() {
  const fileList = { value: [] as unknown[] };
  const listByIds = vi.fn().mockResolvedValue({ data: [{ originalName: '课件.pdf', url: '/files/course.pdf', ossId: '7' }] });
  const hydrate = new Function(
    'fileList',
    'listByIds',
    ts.transpileModule('return (' + callback + ')', { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText
  )(fileList, listByIds) as (value: unknown) => Promise<void>;
  return { fileList, listByIds, hydrate };
}

describe('文件上传已有值回显', () => {
  it('字符串 ID 通过 OSS 接口读取文件', async () => {
    const f = fixture();
    await f.hydrate('7');
    expect(f.listByIds).toHaveBeenCalledWith('7');
    expect(f.fileList.value).toEqual([{ name: '课件.pdf', url: '/files/course.pdf', ossId: '7', uid: expect.any(Number) }]);
  });

  it('单个文件对象直接回显，不将对象当成接口路径中的 ID', async () => {
    const f = fixture();
    await f.hydrate({ name: '资料.pdf', url: '/files/source.pdf', ossId: '8' });
    expect(f.listByIds).not.toHaveBeenCalled();
    expect(f.fileList.value).toEqual([{ name: '资料.pdf', url: '/files/source.pdf', ossId: '8', uid: expect.any(Number) }]);
  });

  it('文件数组直接回显', async () => {
    const f = fixture();
    await f.hydrate([{ name: '资料.pdf', url: '/files/source.pdf', ossId: '8' }]);
    expect(f.listByIds).not.toHaveBeenCalled();
    expect(f.fileList.value).toHaveLength(1);
  });

  it('清空已有值同步清空列表且不请求 OSS', async () => {
    const f = fixture();
    f.fileList.value = [{ name: '旧资料.pdf' }];
    await f.hydrate('');
    expect(f.fileList.value).toEqual([]);
    expect(f.listByIds).not.toHaveBeenCalled();
  });
});
