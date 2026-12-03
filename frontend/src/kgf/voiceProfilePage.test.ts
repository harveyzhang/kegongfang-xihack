import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import ts from 'typescript';

const source = readFileSync(new URL('../views/kgf/assets/VoiceProfilesPanel.vue', import.meta.url), 'utf8');
const script = source.split('<script setup lang="ts">')[1].split('</script>')[0];
const ast = ts.createSourceFile('voice-page.ts', script, ts.ScriptTarget.Latest, true);
const load = ast.statements.find((node) => ts.isFunctionDeclaration(node) && node.name?.text === 'loadProfiles')!;
function fixture() {
  const state = {
    capabilities: { value: null as unknown },
    profiles: { value: [] as unknown[] },
    loading: { value: false },
    error: { value: '' },
    clearTimer: vi.fn(),
    schedulePoll: vi.fn(),
    getVoiceCloneCapabilities: vi.fn(),
    listVoiceProfiles: vi.fn(),
    mediaErrorMessage: () => '读取失败'
  };
  const code = `let generation=0; let disposed=false; ${load.getText(ast)}; return loadProfiles;`;
  const execute = new Function(...Object.keys(state), ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText)(
    ...Object.values(state)
  );
  return { state, execute };
}
describe('personal voice page status reads', () => {
  it('keeps existing tasks visible when the decoder is busy and new submissions are unavailable', async () => {
    const f = fixture();
    f.state.getVoiceCloneCapabilities.mockResolvedValue({ enabled: true, available: false, reasonCode: 'decoder_unavailable' });
    f.state.listVoiceProfiles.mockResolvedValue([{ id: '1', status: 'uploading', canUse: false }]);
    await f.execute();
    expect(f.state.profiles.value).toEqual([{ id: '1', status: 'uploading', canUse: false }]);
    expect(f.state.schedulePoll).toHaveBeenCalledOnce();
  });
  it('does not query the business table when the feature is disabled', async () => {
    const f = fixture();
    f.state.getVoiceCloneCapabilities.mockResolvedValue({ enabled: false, available: false });
    await f.execute();
    expect(f.state.listVoiceProfiles).not.toHaveBeenCalled();
    expect(f.state.loading.value).toBe(false);
  });
  it('ignores an older enabled response after a newer disabled refresh', async () => {
    const f = fixture();
    let finish!: (value: unknown) => void;
    f.state.getVoiceCloneCapabilities.mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve;
      })
    );
    const old = f.execute();
    f.state.getVoiceCloneCapabilities.mockResolvedValueOnce({ enabled: false, available: false });
    await f.execute();
    finish({ enabled: true, available: true });
    await old;
    expect(f.state.capabilities.value).toEqual({ enabled: false, available: false });
    expect(f.state.listVoiceProfiles).not.toHaveBeenCalled();
  });
});
