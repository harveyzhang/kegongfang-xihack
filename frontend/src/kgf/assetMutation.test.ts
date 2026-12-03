import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';

const source = readFileSync(new URL('../views/kgf/assets/index.vue', import.meta.url), 'utf8')
  .split('<script setup lang="ts">')[1]
  .split('</script>')[0];
const ast = ts.createSourceFile('assets.ts', source, ts.ScriptTarget.Latest, true);
function handlers(scope: Record<string, unknown>) {
  const statements = ast.statements.filter(
    (node) => ts.isFunctionDeclaration(node) && ['register', 'consent', 'cancelSave'].includes(node.name?.text || '')
  );
  const code = `let saveGeneration = 0; let saveAbort; ${statements.map((node) => node.getText(ast)).join('\n')} return { register, consent, cancelSave };`;
  return new Function(...Object.keys(scope), ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(scope)
  );
}
function fixture() {
  let resolve!: (value: string) => void;
  const digest = new Promise<string>((done) => {
    resolve = done;
  });
  const scope = {
    saving: { value: false },
    canUseAssets: { value: true },
    uploadFile: { value: new File(['photo'], 'photo.png', { type: 'image/png' }) },
    registerForm: { kind: 'avatar', displayName: '第一份素材' },
    uploadDuration: { value: undefined as number | undefined },
    sha256Bytes: vi.fn(() => digest),
    mediaUploadError: () => '',
    uploadMediaAsset: vi.fn().mockResolvedValue({ status: 'consent_pending' }),
    ElMessage: { warning: vi.fn(), success: vi.fn(), error: vi.fn() },
    registerDialog: { value: true },
    uploadInput: { value: null },
    load: vi.fn(),
    mediaErrorMessage: String,
    selected: { value: { id: 'first' } },
    consentChecked: { value: true },
    consentDialog: { value: true },
    consentFields: { value: { assetId: 'first', subjectId: '7', scope: '课程', purpose: '教学', expiresAt: '', assetVersion: 1 } },
    buildConsentEvidence: vi.fn(async () => ({ evidenceHash: await digest, policyVersion: 'v1' })),
    consentMediaAsset: vi.fn()
  };
  return { scope, resolve, ...handlers(scope) };
}

describe('媒体保存请求快照', () => {
  it('摘要计算期间的文件与类型修改不会改变已确认上传参数', async () => {
    const { scope, resolve, register } = fixture();
    const file = scope.uploadFile.value;
    const pending = register();
    scope.registerForm.kind = 'voice';
    scope.registerForm.displayName = '另一份';
    scope.uploadDuration.value = 9;
    resolve('digest');
    await pending;
    expect(scope.uploadMediaAsset).toHaveBeenCalledWith(file, 'avatar', '第一份素材', 'digest', undefined, expect.any(AbortSignal));
  });
  it('摘要计算期间取消不会提交迟到上传', async () => {
    const { scope, resolve, register, cancelSave } = fixture();
    const pending = register();
    cancelSave();
    resolve('digest');
    await pending;
    expect(scope.uploadMediaAsset).not.toHaveBeenCalled();
  });
  it('授权对象切换后仍只提交确认时的同一素材与主体', async () => {
    const { scope, resolve, consent } = fixture();
    const pending = consent();
    scope.selected.value = { id: 'second' };
    scope.consentFields.value = { ...scope.consentFields.value, assetId: 'second', subjectId: '8' };
    resolve('digest');
    await pending;
    expect(scope.consentMediaAsset).toHaveBeenCalledWith(
      'first',
      expect.objectContaining({ subjectId: '7', evidenceHash: 'digest' }),
      expect.any(AbortSignal)
    );
  });
  it('关闭授权窗口后不发送迟到授权', async () => {
    const { scope, resolve, consent, cancelSave } = fixture();
    const pending = consent();
    cancelSave();
    resolve('digest');
    await pending;
    expect(scope.consentMediaAsset).not.toHaveBeenCalled();
  });
});
