import { readFileSync } from 'node:fs';
import { computed, effectScope, nextTick, reactive, ref, watch } from 'vue';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ts from 'typescript';
import { mediaErrorMessage } from './mediaAssets';
import { canCloneSource, canRetryVoiceCleanup, voiceProfileBusy } from './voiceProfiles';

const source = readFileSync(new URL('../views/kgf/assets/VoiceProfilesPanel.vue', import.meta.url), 'utf8');
const script = source.split('<script setup lang="ts">')[1].split('</script>')[0];
const ast = ts.createSourceFile('voice-profile-retry.ts', script, ts.ScriptTarget.Latest, true);
const cleanups: Array<() => void> = [];
const failedProfile = {
  id: '123',
  assetId: '456',
  assetVersion: 1,
  label: '本人录音',
  provider: 'minimax',
  status: 'failed',
  canUse: false,
  canRetry: true,
  errorMessage: '2038 实名认证',
  cleanupStatus: 'not_required',
  createdAt: ''
};

/** 执行组件完整 setup 与真实 Vue watch；仅替换请求、确认框和浏览器事件，不接触设备或供应商。 */
function fixture() {
  let unmount = () => {};
  const user = reactive({ userId: '7', tenantId: 'tenant-a' });
  const caps = { enabled: true, available: true, consentPolicyVersion: 'policy-v1', consentStatement: '本人外传授权' };
  const deps = {
    computed,
    ref,
    watch,
    defineProps: () => reactive({ refreshKey: 0 }),
    useRouter: () => ({ push: vi.fn() }),
    useUserStore: () => user,
    onMounted: vi.fn(),
    onBeforeUnmount: (callback: () => void) => (unmount = callback),
    document: { visibilityState: 'visible', addEventListener: vi.fn(), removeEventListener: vi.fn() },
    getVoiceCloneCapabilities: vi.fn().mockResolvedValue(caps),
    listVoiceProfiles: vi.fn().mockResolvedValue([failedProfile]),
    listMediaAssets: vi.fn(),
    createVoiceProfile: vi.fn(),
    retryVoiceProfile: vi.fn().mockResolvedValue({ ...failedProfile, status: 'cloning', canRetry: false }),
    reconcileVoiceProfile: vi.fn(),
    revokeVoiceProfile: vi.fn(),
    ElMessageBox: { confirm: vi.fn().mockResolvedValue('confirm') },
    ElMessage: { success: vi.fn() },
    mediaErrorMessage,
    canCloneSource,
    canRetryVoiceCleanup,
    voiceProfileBusy
  };
  const body = ast.statements
    .filter((node) => !ts.isImportDeclaration(node))
    .map((node) => node.getText(ast))
    .join('\n');
  const code = ts.transpileModule(
    body +
      '\nreturn { retry, canRetry, refresh, openCreate, submit, reconcile, revoke, profiles, capabilities, loading, busy, error, pollExpired, submitting };',
    { compilerOptions: { target: ts.ScriptTarget.ES2022 } }
  ).outputText;
  const scope = effectScope();
  const api = scope.run(() => new Function(...Object.keys(deps), code)(...Object.values(deps)));
  api.capabilities.value = caps;
  api.profiles.value = [{ ...failedProfile }];
  cleanups.push(() => {
    unmount();
    scope.stop();
  });
  return { api, deps, user, unmount: () => unmount() };
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
}
async function settle() {
  await Promise.resolve();
  await Promise.resolve();
  await nextTick();
}
beforeEach(() => vi.useFakeTimers());
afterEach(() => {
  cleanups.splice(0).forEach((cleanup) => cleanup());
  vi.useRealTimers();
});

describe('显式继续原声音复刻任务', () => {
  it('只信服务端 canRetry=true、failed 和可用能力，不从报错文字猜测资格', async () => {
    const f = fixture();
    expect(f.api.canRetry(failedProfile)).toBe(true);
    for (const canRetry of [false, undefined, 'true', 1]) {
      const profile = { ...failedProfile, canRetry };
      expect(f.api.canRetry(profile)).toBe(false);
      await f.api.retry(profile);
    }
    for (const status of ['unknown', 'queued', 'cloning', 'ready', 'revoked']) {
      const profile = { ...failedProfile, status };
      expect(f.api.canRetry(profile)).toBe(false);
      await f.api.retry(profile);
    }
    f.api.capabilities.value = { enabled: true, available: false };
    await f.api.retry(failedProfile);
    expect(f.api.canRetry(failedProfile)).toBe(false);
    expect(f.deps.ElMessageBox.confirm).not.toHaveBeenCalled();
    expect(f.deps.retryVoiceProfile).not.toHaveBeenCalled();
  });

  it('取消确认不请求供应商，不创建新任务，解除忙状态', async () => {
    const f = fixture();
    f.deps.ElMessageBox.confirm.mockRejectedValue('cancel');
    await f.api.retry(failedProfile);
    expect(f.deps.ElMessageBox.confirm).toHaveBeenCalledWith(
      expect.stringContaining('只执行尚未完成的步骤'),
      '继续原任务',
      expect.objectContaining({ cancelButtonText: '取消' })
    );
    const message = f.deps.ElMessageBox.confirm.mock.calls[0][0];
    expect(message).toContain('MiniMax');
    expect(message).toContain('原复刻任务');
    expect(message).toContain('尚未上传');
    expect(message).toContain('已上传则复用原文件');
    expect(message).toContain('不会新建另一条任务');
    expect(message).not.toContain('不会创建新音色');
    expect(message).toContain('外传授权');
    expect(message).toContain('供应商费用');
    expect(f.deps.retryVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.listMediaAssets).not.toHaveBeenCalled();
    expect(f.api.busy.value).toBe('');
  });

  it('本地繁忙的可续任务使用通用说明，不将未外传任务伪装成实名认证失败', async () => {
    const f = fixture();
    const local = { ...failedProfile, errorMessage: '本地媒体繁忙，本次尚未外传' };
    f.api.profiles.value = [local];
    await f.api.retry(local);
    expect(f.deps.ElMessageBox.confirm.mock.calls[0][0]).not.toContain('已完成 MiniMax 实名认证');
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledExactlyOnceWith('123');
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
  });

  it('确认框、提交和列表刷新等待期间的双击都只继续一次原任务', async () => {
    const f = fixture();
    const confirm = deferred<string>();
    const retry = deferred<unknown>();
    const rows = deferred<unknown[]>();
    f.deps.ElMessageBox.confirm.mockReturnValue(confirm.promise);
    f.deps.retryVoiceProfile.mockReturnValue(retry.promise);
    f.deps.listVoiceProfiles.mockReturnValue(rows.promise);
    const pending = f.api.retry(failedProfile);
    expect(f.api.busy.value).toBe('123');
    await f.api.retry(failedProfile);
    expect(f.deps.ElMessageBox.confirm).toHaveBeenCalledOnce();
    confirm.resolve('confirm');
    await settle();
    await f.api.retry(failedProfile);
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledExactlyOnceWith('123');
    retry.resolve({ ...failedProfile, status: 'cloning', canRetry: false });
    await settle();
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledOnce();
    await f.api.retry(failedProfile);
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledOnce();
    rows.resolve([{ ...failedProfile, status: 'cloning', canRetry: false }]);
    await pending;
    expect(f.api.profiles.value[0]).toMatchObject({ id: '123', status: 'cloning', canRetry: false });
    expect(f.api.busy.value).toBe('');
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.listMediaAssets).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(3000);
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledTimes(2);
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledOnce();
  });

  it('提交超时后只刷新原任务，保留结果不确定提示且不会再创建或续提', async () => {
    const f = fixture();
    f.deps.retryVoiceProfile.mockRejectedValue(new Error('timeout'));
    f.deps.listVoiceProfiles.mockResolvedValue([{ ...failedProfile, status: 'cloning', canRetry: false }]);
    await f.api.retry(failedProfile);
    expect(f.api.error.value).toContain('timeout');
    expect(f.api.error.value).toContain('原任务');
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledOnce();
    expect(f.api.profiles.value[0].id).toBe('123');
    await f.api.refresh();
    await vi.advanceTimersByTimeAsync(3000);
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledOnce();
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
  });

  it('确认期间能力或原任务资格变化时不提交', async () => {
    for (const change of ['capabilities', 'profile']) {
      const f = fixture();
      const confirm = deferred<string>();
      f.deps.ElMessageBox.confirm.mockReturnValue(confirm.promise);
      const pending = f.api.retry(failedProfile);
      if (change === 'capabilities') f.api.capabilities.value = { enabled: true, available: false };
      else f.api.profiles.value = [{ ...failedProfile, status: 'revoked', canRetry: false }];
      confirm.resolve('confirm');
      await pending;
      expect(f.deps.retryVoiceProfile).not.toHaveBeenCalled();
    }
  });

  it('等待续提确认时不能交错创建、核对或停用音色', async () => {
    const f = fixture();
    const confirm = deferred<string>();
    f.deps.ElMessageBox.confirm.mockReturnValue(confirm.promise);
    const pending = f.api.retry(failedProfile);
    await f.api.openCreate();
    await f.api.submit();
    await f.api.reconcile(failedProfile);
    await f.api.revoke(failedProfile);
    expect(f.deps.listMediaAssets).not.toHaveBeenCalled();
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.reconcileVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.revokeVoiceProfile).not.toHaveBeenCalled();
    expect(f.deps.ElMessageBox.confirm).toHaveBeenCalledOnce();
    confirm.reject('cancel');
    await pending;
  });

  it('等待停用确认时不能交错续提，取消后恢复可操作', async () => {
    const f = fixture();
    const confirm = deferred<string>();
    f.deps.ElMessageBox.confirm.mockReturnValue(confirm.promise);
    const pending = f.api.revoke(failedProfile);
    // 不 await 第二次调用，失败版本会挂在第二个确认框。
    const retry = f.api.retry(failedProfile);
    expect(f.deps.ElMessageBox.confirm).toHaveBeenCalledOnce();
    confirm.reject('cancel');
    await Promise.all([pending, retry]);
    expect(f.deps.retryVoiceProfile).not.toHaveBeenCalled();
    expect(f.api.busy.value).toBe('');
  });

  it('确认期间切换租户或离开页面不会发送迟到续提', async () => {
    for (const change of ['tenant', 'unmount']) {
      const f = fixture();
      const confirm = deferred<string>();
      f.deps.ElMessageBox.confirm.mockReturnValue(confirm.promise);
      const pending = f.api.retry(failedProfile);
      if (change === 'tenant') {
        f.user.tenantId = 'tenant-b';
        await nextTick();
      } else f.unmount();
      confirm.resolve('confirm');
      await pending;
      expect(f.deps.retryVoiceProfile).not.toHaveBeenCalled();
    }
  });

  it('自动查询达到现有五分钟截止后停止，手动刷新仅查询原任务', async () => {
    const f = fixture();
    f.deps.listVoiceProfiles.mockResolvedValue([{ ...failedProfile, status: 'cloning', canRetry: false }]);
    await f.api.retry(failedProfile);
    await vi.advanceTimersByTimeAsync(5 * 60_000);
    expect(f.api.pollExpired.value).toBe(true);
    const count = f.deps.listVoiceProfiles.mock.calls.length;
    await vi.advanceTimersByTimeAsync(60_000);
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledTimes(count);
    await f.api.refresh();
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledTimes(count + 1);
    expect(f.api.pollExpired.value).toBe(false);
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledOnce();
    expect(f.deps.createVoiceProfile).not.toHaveBeenCalled();
  });

  it('提交后切换租户时忽略旧响应，不刷新或改写新租户状态', async () => {
    const f = fixture();
    const response = deferred<unknown>();
    f.deps.retryVoiceProfile.mockReturnValue(response.promise);
    const pending = f.api.retry(failedProfile);
    await settle();
    expect(f.deps.retryVoiceProfile).toHaveBeenCalledOnce();
    f.user.tenantId = 'tenant-b';
    f.deps.listVoiceProfiles.mockResolvedValue([]);
    await settle();
    const reads = f.deps.listVoiceProfiles.mock.calls.length;
    response.resolve({ ...failedProfile, status: 'cloning', canRetry: false });
    await pending;
    expect(f.deps.listVoiceProfiles).toHaveBeenCalledTimes(reads);
    expect(f.api.profiles.value).toEqual([]);
    expect(f.deps.ElMessage.success).not.toHaveBeenCalled();
  });
});
