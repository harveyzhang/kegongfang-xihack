import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';
import { parse } from '@vue/compiler-sfc';

const source = readFileSync(new URL('../views/kgf/assets/index.vue', import.meta.url), 'utf8');
const script = source.split('<script setup lang="ts">')[1].split('</script>')[0];
const ast = ts.createSourceFile('assets.ts', script, ts.ScriptTarget.Latest, true);

/** 执行页面自己的事件处理器；不替换摄像头实现，不调用设备，也不证明真实录制。 */
function fixture() {
  const state = {
    servicePhase: { value: 'unknown' },
    serviceReason: { value: '' },
    loading: { value: false },
    error: { value: '' },
    rows: { value: [] as unknown[] },
    total: { value: 0 },
    assetsRevision: { value: 0 },
    saving: { value: false },
    captureDialog: { value: false },
    registerDialog: { value: false },
    query: {},
    getMediaAssetStatus: vi.fn(),
    listMediaAssets: vi.fn().mockResolvedValue({ rows: [], total: 0 }),
    uploadMediaAsset: vi.fn(),
    uploadPreviewUrl: { value: 'blob:current-preview' },
    uploadDuration: { value: undefined as number | undefined },
    mediaErrorMessage: (error: unknown) => (error instanceof Error ? error.message : '无法确认服务状态'),
    canUseAssets: {
      get value(): boolean {
        return state.servicePhase.value === 'enabled' && !state.loading.value;
      }
    }
  };
  const functions = ast.statements.filter(
    (node) => ts.isFunctionDeclaration(node) && ['load', 'openCapture', 'openRegister', 'register', 'readDuration'].includes(node.name?.text || '')
  );
  const code = `let listGeneration = 0; ${functions.map((node) => node.getText(ast)).join('\n')} return {load,openCapture,openRegister,register,readDuration};`;
  const methods = new Function(...Object.keys(state), ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(state)
  );
  return { state, ...methods };
}

describe('素材页服务可用性门禁', () => {
  it('keeps measured fractional duration in the preview UI', () => {
    const test = fixture();
    test.readDuration({ target: { currentSrc: 'blob:current-preview', duration: 2.94 } });
    expect(test.state.uploadDuration.value).toBe(2.94);
    test.readDuration({ target: { currentSrc: 'blob:previous-preview', duration: 9 } });
    expect(test.state.uploadDuration.value).toBe(2.94);
  });
  it('both visible entry buttons are disabled before service availability is known', () => {
    const buttons: any[] = [];
    const visit = (node: any) => {
      if (
        node.type === 1 &&
        node.tag === 'el-button' &&
        node.children.some((child: any) => child.type === 2 && /拍照|上传资产/.test(child.content))
      ) {
        buttons.push(node);
      }
      node.children?.forEach(visit);
    };
    visit(parse(source).descriptor.template!.ast);
    expect(buttons).toHaveLength(2);
    for (const button of buttons) {
      const expression = button.props.find((prop: any) => prop.type === 7 && prop.name === 'bind' && prop.arg?.content === 'disabled')?.exp?.content;
      const disabled = new Function('saving', 'canUseAssets', `return ${expression || 'false'}`);
      expect(disabled(false, false)).toBe(true);
      expect(disabled(false, true)).toBe(false);
      expect(disabled(true, true)).toBe(true);
    }
  });
  it('unknown, loading and disabled states cannot open capture/upload or submit uploads', async () => {
    const test = fixture();
    test.openCapture();
    test.openRegister();
    await test.register();
    expect(test.state.captureDialog.value).toBe(false);
    expect(test.state.registerDialog.value).toBe(false);
    let finish!: (value: unknown) => void;
    test.state.getMediaAssetStatus.mockReturnValue(
      new Promise((resolve) => {
        finish = resolve;
      })
    );
    const loading = test.load();
    test.openCapture();
    test.openRegister();
    expect(test.state.canUseAssets.value).toBe(false);
    finish({ enabled: false, reason: '真人素材尚未启用' });
    await loading;
    test.openCapture();
    test.openRegister();
    await test.register();
    expect(test.state.servicePhase.value).toBe('disabled');
    expect(test.state.serviceReason.value).toContain('尚未启用');
    expect(test.state.captureDialog.value).toBe(false);
    expect(test.state.registerDialog.value).toBe(false);
    expect(test.state.listMediaAssets).not.toHaveBeenCalled();
    expect(test.state.uploadMediaAsset).not.toHaveBeenCalled();
  });

  it('only a successful enabled status permits listing and then capture/upload entry', async () => {
    const test = fixture();
    test.state.getMediaAssetStatus.mockResolvedValue({ enabled: true, reason: '配置已启用' });
    await test.load();
    expect(test.state.listMediaAssets).toHaveBeenCalledOnce();
    test.openCapture();
    test.openRegister();
    expect(test.state.captureDialog.value).toBe(true);
    expect(test.state.registerDialog.value).toBe(true);
  });

  it('status or list request errors keep both entry points closed', async () => {
    const test = fixture();
    test.state.getMediaAssetStatus.mockRejectedValueOnce(new Error("Cannot convert 'status' to java.lang.Long"));
    await test.load();
    test.openCapture();
    test.openRegister();
    expect(test.state.servicePhase.value).toBe('error');
    expect(test.state.serviceReason.value).toBe('暂时无法确认素材服务状态，请刷新重试；采集和上传暂不可用');
    expect(test.state.captureDialog.value).toBe(false);
    expect(test.state.listMediaAssets).not.toHaveBeenCalled();
    test.state.getMediaAssetStatus.mockResolvedValue({ enabled: true, reason: '配置已启用' });
    test.state.listMediaAssets.mockRejectedValueOnce(new Error('素材列表暂不可用'));
    await test.load();
    expect(test.state.canUseAssets.value).toBe(false);
    expect(test.state.serviceReason.value).toBe('暂时无法确认素材服务状态，请刷新重试；采集和上传暂不可用');
  });

  it('late enabled responses cannot reopen a newer disabled state', async () => {
    const test = fixture();
    let finish!: (value: unknown) => void;
    test.state.getMediaAssetStatus
      .mockReturnValueOnce(
        new Promise((resolve) => {
          finish = resolve;
        })
      )
      .mockResolvedValueOnce({ enabled: false, reason: '当前未启用' });
    const first = test.load();
    await test.load();
    finish({ enabled: true, reason: '旧响应' });
    await first;
    expect(test.state.servicePhase.value).toBe('disabled');
    expect(test.state.listMediaAssets).not.toHaveBeenCalled();
  });
});
