import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import { AxiosError, isAxiosError } from 'axios';
import { to as tos } from 'await-to-js';
import ts from 'typescript';

const source = readFileSync(new URL('../permission.ts', import.meta.url), 'utf8');
const ast = ts.createSourceFile('permission.ts', source, ts.ScriptTarget.Latest, true);
const registration = ast.statements.find(
  (node) =>
    ts.isExpressionStatement(node) &&
    ts.isCallExpression(node.expression) &&
    ts.isPropertyAccessExpression(node.expression.expression) &&
    node.expression.expression.name.text === 'beforeEach'
) as ts.ExpressionStatement;
const callback = (registration.expression as ts.CallExpression).arguments[0].getText(ast);

const userAst = ts.createSourceFile(
  'user.ts',
  readFileSync(new URL('../store/modules/user.ts', import.meta.url), 'utf8'),
  ts.ScriptTarget.Latest,
  true
);
let clearSessionSource = '';
function findClearSession(node: ts.Node) {
  if (ts.isVariableDeclaration(node) && node.name.getText(userAst) === 'clearSession') clearSessionSource = node.initializer!.getText(userAst);
  ts.forEachChild(node, findClearSession);
}
findClearSession(userAst);

function fixture(error: unknown) {
  const token = { value: 'existing-test-session' },
    roles = { value: [] },
    permissions = { value: ['kgf:course:query'] };
  let storedToken = token.value;
  const removeToken = vi.fn(() => {
    storedToken = '';
  });
  const clearSession = new Function(
    'token',
    'roles',
    'permissions',
    'removeToken',
    ts.transpileModule('return (' + clearSessionSource + ')', {
      compilerOptions: { target: ts.ScriptTarget.ES2022 }
    }).outputText
  )(token, roles, permissions, removeToken);
  const user = {
    roles: [],
    getInfo: vi.fn().mockRejectedValue(error),
    logout: vi.fn().mockRejectedValue(new Error('logout unavailable')),
    clearSession
  };
  const scope = {
    NProgress: { start: vi.fn(), done: vi.fn() },
    getToken: () => storedToken,
    useSettingsStore: () => ({ setTitle: vi.fn() }),
    isWhiteList: (path: string) => path === '/',
    useUserStore: () => user,
    isRelogin: { show: false },
    tos,
    isAxiosError,
    ElMessage: { error: vi.fn() }
  };
  const guard = new Function(
    ...Object.keys(scope),
    ts.transpileModule('return (' + callback + ')', {
      compilerOptions: { target: ts.ScriptTarget.ES2022 }
    }).outputText
  )(...Object.values(scope));
  return { scope, user, guard, next: vi.fn(), token, permissions, removeToken };
}

describe('服务短暂不可用时的导航恢复', () => {
  it('503保留登录，不发送第二个退出请求，完成导航而不是白屏', async () => {
    const error = new AxiosError('service unavailable', 'ERR_BAD_RESPONSE', undefined, undefined, { status: 503 } as any);
    const f = fixture(error);
    await f.guard({ path: '/kgf/assets', meta: {} }, { path: '/' }, f.next);
    expect(f.user.logout).not.toHaveBeenCalled();
    expect(f.next).toHaveBeenCalledWith({ path: '/' });
    expect(f.scope.isRelogin.show).toBe(false);
    expect(f.scope.NProgress.done).toHaveBeenCalled();
    expect(f.token.value).toBe('existing-test-session');
    expect(f.removeToken).not.toHaveBeenCalled();
  });
  it('网络连接失败同样不清理已有登录', async () => {
    const f = fixture(new AxiosError('Network Error', 'ERR_NETWORK'));
    await f.guard({ path: '/kgf/assets', meta: {} }, { path: '/' }, f.next);
    expect(f.user.logout).not.toHaveBeenCalled();
    expect(f.next).toHaveBeenCalledOnce();
  });
  it('非临时错误即使退出请求也失败，仍完成导航并释放重登录标志', async () => {
    const f = fixture(new Error('session invalid'));
    await f.guard({ path: '/kgf/assets', meta: {} }, { path: '/' }, f.next);
    expect(f.user.logout).toHaveBeenCalledOnce();
    expect(f.next).toHaveBeenCalledWith({ path: '/' });
    expect(f.scope.isRelogin.show).toBe(false);
    expect(f.token.value).toBe('');
    expect(f.scope.getToken()).toBe('');
    expect(f.permissions.value).toEqual([]);
    expect(f.removeToken).toHaveBeenCalledOnce();
  });
});
