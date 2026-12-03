<template>
  <section class="voice-profiles" aria-label="我的复刻音色" data-testid="voice-profiles-panel">
    <header class="voice-profiles__head">
      <div>
        <h2>我的复刻音色</h2>
        <p>用已授权的本人录音或视频创建声音，完成课程试听确认后再正式合成。</p>
      </div>
      <div class="voice-profiles__actions">
        <el-button :loading="loading" @click="refresh">刷新音色状态</el-button>
        <el-button
          v-hasPermi="['kgf:course:publish']"
          type="primary"
          :disabled="!capabilities?.available || loading || Boolean(busy)"
          @click="openCreate"
          >复刻我的声音</el-button
        >
      </div>
    </header>
    <el-alert v-if="error" type="warning" :closable="false" :title="error" />
    <p v-else-if="!capabilities?.available" role="status">{{ capabilities?.reason || '正在检查声音复刻服务…' }}</p>
    <p v-if="pollExpired" role="status">自动查询已结束，任务仍保存在服务器，可点击“刷新音色状态”继续查看。</p>
    <div v-if="profiles.length" class="voice-profiles__list">
      <article v-for="profile in profiles" :key="profile.id" class="voice-profiles__item" :data-testid="`voice-profile-${profile.id}`">
        <div class="voice-profiles__head">
          <strong>{{ profile.label }}</strong>
          <el-tag :type="profile.canUse ? 'success' : profile.status === 'failed' ? 'danger' : 'info'">{{
            VOICE_PROFILE_LABELS[profile.status] || '状态待核对'
          }}</el-tag>
        </div>
        <p v-if="profile.canUse">可在课程审核页的“合成前试听”中选择“本人复刻”音色。</p>
        <p v-else-if="profile.status === 'ready'">源素材授权或版本已失效，当前音色不可使用，请核对本人资产。</p>
        <p v-if="profile.status === 'unknown'">供应商的处理结果尚未确认。请核对原任务，避免重复创建。</p>
        <p v-if="profile.errorMessage" role="status">{{ profile.errorMessage }}</p>
        <p v-if="VOICE_CLEANUP_LABELS[profile.cleanupStatus]">{{ VOICE_CLEANUP_LABELS[profile.cleanupStatus] }}</p>
        <div class="voice-profiles__actions">
          <el-button
            v-if="canRetry(profile)"
            v-hasPermi="['kgf:course:publish']"
            type="primary"
            plain
            :disabled="loading || submitting || Boolean(busy)"
            :loading="busy === profile.id"
            :data-testid="`voice-profile-retry-${profile.id}`"
            @click="retry(profile)"
            >继续原任务</el-button
          >
          <el-button
            v-if="canRetryVoiceCleanup(profile)"
            v-hasPermi="['kgf:course:edit']"
            type="warning"
            plain
            :disabled="Boolean(busy)"
            :loading="busy === profile.id"
            @click="revoke(profile)"
            >重试云端清理</el-button
          >
          <el-button v-if="profile.canUse" type="primary" plain @click="router.push('/course')">去课程试听</el-button>
          <el-button
            v-if="profile.status === 'unknown'"
            v-hasPermi="['kgf:course:publish']"
            :loading="busy === profile.id"
            :disabled="Boolean(busy)"
            @click="reconcile(profile)"
            >核对原任务</el-button
          >
          <el-button
            v-if="profile.status !== 'revoked'"
            v-hasPermi="['kgf:course:edit']"
            type="warning"
            plain
            :loading="busy === profile.id"
            :disabled="Boolean(busy)"
            @click="revoke(profile)"
            >停用音色</el-button
          >
        </div>
      </article>
    </div>
    <p v-else-if="capabilities?.available && !loading">还没有个人复刻音色。创建前请先上传并授权一段 10–300 秒的本人清晰录音或视频。</p>

    <el-dialog
      v-model="dialog"
      title="复刻我的声音"
      width="min(620px, 94vw)"
      :close-on-click-modal="!submitting"
      :close-on-press-escape="!submitting"
      :show-close="!submitting"
      append-to-body
    >
      <el-alert type="info" :closable="false" title="录音将发送至 MiniMax 创建音色；正式试听或合成可能产生供应商费用。" />
      <el-alert v-if="formError" type="warning" :closable="false" :title="formError" />
      <el-form label-position="top" :disabled="submitting || uncertain" class="voice-profiles__form" @submit.prevent="submit">
        <el-form-item label="已授权的本人素材" required>
          <el-select v-model="assetId" aria-label="复刻源素材" placeholder="选择清晰单人录音或视频" :loading="sourcesLoading" filterable>
            <el-option
              v-for="source in sources"
              :key="source.id"
              :value="source.id"
              :label="`${source.displayName} · ${Math.round(source.durationSeconds)} 秒`"
            />
          </el-select>
          <p v-if="!sourcesLoading && !sources.length">没有尚未处理的合格素材，请上传新的本人录音或视频并完成授权，时长须为 10–300 秒。</p>
        </el-form-item>
        <el-form-item label="音色名称" required><el-input v-model="label" aria-label="复刻音色名称" maxlength="80" show-word-limit /></el-form-item>
        <p class="voice-profiles__statement">{{ capabilities?.consentStatement }}</p>
        <el-checkbox v-model="accepted" data-testid="voice-clone-consent"
          >我已阅读上述说明，同意将所选本人素材发送至 MiniMax 进行声音复刻。</el-checkbox
        >
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="dialog = false">关闭</el-button>
        <el-button v-if="uncertain" @click="refresh">刷新原任务列表</el-button>
        <el-button v-else type="primary" :loading="submitting" :disabled="!canSubmit" data-testid="voice-clone-submit" @click="submit"
          >同意并创建音色</el-button
        >
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { useUserStore } from '@/store/modules/user';
import { listMediaAssets, type MediaAsset } from '@/api/kgf/assets';
import {
  createVoiceProfile,
  getVoiceCloneCapabilities,
  listVoiceProfiles,
  reconcileVoiceProfile,
  retryVoiceProfile,
  revokeVoiceProfile,
  type VoiceCloneCapabilities,
  type VoiceProfile
} from '@/api/kgf/voiceProfiles';
import { mediaErrorMessage } from '@/kgf/mediaAssets';
import { canCloneSource, canRetryVoiceCleanup, VOICE_CLEANUP_LABELS, VOICE_PROFILE_LABELS, voiceProfileBusy } from '@/kgf/voiceProfiles';

const props = defineProps<{ refreshKey?: number }>();
const router = useRouter();
const user = useUserStore();
const capabilities = ref<VoiceCloneCapabilities | null>(null);
const profiles = ref<VoiceProfile[]>([]);
const loading = ref(false);
const error = ref('');
const busy = ref('');
const pollExpired = ref(false);
const dialog = ref(false);
const sources = ref<MediaAsset[]>([]);
const sourcesLoading = ref(false);
const assetId = ref('');
const label = ref('');
const accepted = ref(false);
const submitting = ref(false);
const uncertain = ref(false);
const formError = ref('');
let requestId = '';
let generation = 0;
let sourceGeneration = 0;
let contextGeneration = 0;
let disposed = false;
let timer: ReturnType<typeof setTimeout> | undefined;
let pollDeadline = 0;
const canSubmit = computed(
  () =>
    capabilities.value?.available &&
    accepted.value &&
    Boolean(label.value.trim()) &&
    sources.value.some((source) => source.id === assetId.value) &&
    !submitting.value &&
    !busy.value &&
    !uncertain.value &&
    Boolean(requestId)
);

function clearTimer() {
  clearTimeout(timer);
  timer = undefined;
}
function schedulePoll() {
  clearTimer();
  if (disposed || document.visibilityState === 'hidden' || !profiles.value.some((p) => voiceProfileBusy(p.status))) return;
  if (Date.now() >= pollDeadline) {
    pollExpired.value = true;
    return;
  }
  timer = setTimeout(() => void loadProfiles(), 3000);
}
async function loadProfiles() {
  const current = ++generation;
  loading.value = true;
  error.value = '';
  clearTimer();
  try {
    const caps = await getVoiceCloneCapabilities();
    if (disposed || current !== generation) return;
    capabilities.value = caps;
    // 解码器忙只禁止新提交，已有任务仍需展示并继续查询；关闭功能时才停止列表读取。
    if (!caps.enabled) {
      profiles.value = [];
      return;
    }
    const rows = await listVoiceProfiles();
    if (disposed || current !== generation) return;
    profiles.value = rows;
    schedulePoll();
  } catch (cause) {
    if (!disposed && current === generation) {
      capabilities.value = null;
      profiles.value = [];
      error.value = mediaErrorMessage(cause, '声音复刻服务暂不可用，请刷新核对。');
    }
  } finally {
    if (!disposed && current === generation) loading.value = false;
  }
}
function refresh() {
  pollExpired.value = false;
  pollDeadline = Date.now() + 5 * 60_000;
  return loadProfiles();
}
async function openCreate() {
  if (!capabilities.value?.available || submitting.value || busy.value || loading.value) return;
  if (!crypto.randomUUID) {
    error.value = '请通过 HTTPS 或本机 localhost 打开后创建音色。';
    return;
  }
  requestId = crypto.randomUUID();
  assetId.value = '';
  label.value = '';
  accepted.value = false;
  uncertain.value = false;
  formError.value = '';
  dialog.value = true;
  sources.value = [];
  sourcesLoading.value = true;
  const current = ++sourceGeneration;
  try {
    const result = await listMediaAssets({ pageSize: 1000, status: 'ready' });
    if (disposed || current !== sourceGeneration || !dialog.value) return;
    sources.value = result.rows.filter(
      (source) =>
        canCloneSource(source, capabilities.value?.minSourceSeconds, capabilities.value?.maxSourceSeconds) &&
        !profiles.value.some((profile) => profile.assetId === source.id && profile.assetVersion === source.version)
    );
  } catch (cause) {
    if (!disposed && current === sourceGeneration) formError.value = mediaErrorMessage(cause, '无法读取本人素材，请关闭后重试。');
  } finally {
    if (!disposed && current === sourceGeneration) sourcesLoading.value = false;
  }
}
watch(
  [assetId, label, () => capabilities.value?.consentPolicyVersion],
  () => {
    accepted.value = false;
  },
  { flush: 'sync' }
);
watch(dialog, (open) => {
  if (!open) {
    sourceGeneration++;
    accepted.value = false;
  }
});

async function submit() {
  if (!canSubmit.value || !capabilities.value) return;
  submitting.value = true;
  formError.value = '';
  const context = contextGeneration;
  const payload = {
    assetId: assetId.value,
    assetVersion: sources.value.find((source) => source.id === assetId.value)!.version,
    label: label.value.trim(),
    externalConsentAccepted: true,
    consentPolicyVersion: capabilities.value.consentPolicyVersion,
    requestId
  };
  try {
    await createVoiceProfile(payload);
    if (disposed || context !== contextGeneration) return;
    dialog.value = false;
    ElMessage.success('复刻任务已保存，可在此查看进度');
    await refresh();
  } catch (cause) {
    if (!disposed && context === contextGeneration) {
      uncertain.value = true;
      formError.value = `${mediaErrorMessage(cause, '提交响应未收到')}。请刷新列表核对原任务，避免重复创建。`;
      await refresh();
    }
  } finally {
    if (!disposed && context === contextGeneration) submitting.value = false;
  }
}
async function reconcile(profile: VoiceProfile) {
  if (busy.value || submitting.value) return;
  busy.value = profile.id;
  const context = contextGeneration;
  try {
    await reconcileVoiceProfile(profile.id);
    if (!disposed && context === contextGeneration) await refresh();
  } catch (cause) {
    if (!disposed && context === contextGeneration) error.value = mediaErrorMessage(cause, '核对失败，可稍后重新核对原任务。');
  } finally {
    if (!disposed && context === contextGeneration) busy.value = '';
  }
}
function canRetry(profile: VoiceProfile): boolean {
  return profile.canRetry === true && profile.status === 'failed' && capabilities.value?.available === true;
}
async function retry(profile: VoiceProfile) {
  if (busy.value || submitting.value || loading.value || !canRetry(profile)) return;
  const profileId = profile.id;
  const context = contextGeneration;
  // 确认框打开时即锁定，防止连续点击产生多个确认或与停用操作交错。
  busy.value = profileId;
  try {
    try {
      await ElMessageBox.confirm(
        `将沿用“${profile.label}”的原复刻任务和原外传授权，只执行尚未完成的步骤：声音尚未上传时，会首次准备并上传至 MiniMax；已上传则复用原文件继续复刻。不会新建另一条任务，可能产生供应商费用。`,
        '继续原任务',
        { type: 'warning', confirmButtonText: '确认并继续原任务', cancelButtonText: '取消' }
      );
    } catch {
      return;
    }
    if (disposed || context !== contextGeneration) return;
    const current = profiles.value.find((row) => row.id === profileId);
    if (!current || !canRetry(current)) return;
    error.value = '';
    await retryVoiceProfile(profileId);
    if (disposed || context !== contextGeneration) return;
    ElMessage.success('已继续原复刻任务，请在此查看进度');
    await refresh();
  } catch (cause) {
    if (!disposed && context === contextGeneration) {
      const message = `${mediaErrorMessage(cause, '继续复刻响应未收到')}。请刷新原任务核对结果，避免重复提交。`;
      await refresh();
      if (!disposed && context === contextGeneration) error.value = message;
    }
  } finally {
    if (!disposed && context === contextGeneration) busy.value = '';
  }
}
async function revoke(profile: VoiceProfile) {
  if (busy.value || submitting.value) return;
  const context = contextGeneration;
  const cleanupOnly = canRetryVoiceCleanup(profile);
  const profileId = profile.id;
  busy.value = profileId;
  try {
    try {
      await ElMessageBox.confirm(
        cleanupOnly
          ? `重新清理“${profile.label}”的云端音色及原音副本；不会恢复本平台使用权限。`
          : `停用“${profile.label}”后，绑定课程将无法继续使用这个音色。`,
        cleanupOnly ? '重试云端清理' : '停用个人音色',
        {
          type: 'warning',
          confirmButtonText: cleanupOnly ? '重试清理' : '停用',
          cancelButtonText: '取消'
        }
      );
    } catch {
      return;
    }
    if (disposed || context !== contextGeneration) return;
    await revokeVoiceProfile(profileId);
    if (!disposed && context === contextGeneration) await refresh();
  } catch (cause) {
    if (!disposed && context === contextGeneration) error.value = mediaErrorMessage(cause, '停用结果未确认，请刷新核对。');
  } finally {
    if (!disposed && context === contextGeneration) busy.value = '';
  }
}
function visibilityChanged() {
  if (document.visibilityState === 'hidden') clearTimer();
  else void loadProfiles();
}
watch(
  () => props.refreshKey,
  () => {
    if (!submitting.value) void refresh();
  }
);
watch(
  () => [user.userId, user.tenantId],
  () => {
    contextGeneration++;
    generation++;
    sourceGeneration++;
    clearTimer();
    profiles.value = [];
    sources.value = [];
    capabilities.value = null;
    dialog.value = false;
    busy.value = '';
    submitting.value = false;
    void refresh();
  }
);
onMounted(() => {
  document.addEventListener('visibilitychange', visibilityChanged);
  void refresh();
});
onBeforeUnmount(() => {
  disposed = true;
  generation++;
  sourceGeneration++;
  contextGeneration++;
  clearTimer();
  document.removeEventListener('visibilitychange', visibilityChanged);
});
</script>

<style scoped>
.voice-profiles {
  padding: 24px;
  border: 1px solid var(--kgf-border, #303952);
  border-radius: 20px;
  background: rgb(20 27 48 / 65%);
}
.voice-profiles__head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.voice-profiles h2 {
  font-size: 22px;
  margin: 0;
}
.voice-profiles p {
  color: var(--kgf-text-secondary, #a6afc7);
  line-height: 1.7;
  margin: 10px 0;
}
.voice-profiles__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.voice-profiles__actions .el-button + .el-button {
  margin-left: 0;
}
.voice-profiles__list {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(300px, 100%), 1fr));
  gap: 16px;
  margin-top: 20px;
}
.voice-profiles__item {
  padding: 18px;
  border: 1px solid var(--kgf-border, #303952);
  border-radius: 12px;
}
.voice-profiles__form {
  margin-top: 20px;
}
.voice-profiles__form .el-select {
  width: 100%;
}
.voice-profiles__form .el-checkbox {
  height: auto;
  white-space: normal;
  align-items: flex-start;
}
.voice-profiles__form :deep(.el-checkbox__label) {
  white-space: normal;
  line-height: 1.6;
}
.voice-profiles__statement {
  white-space: pre-wrap;
  line-height: 1.7;
  color: var(--kgf-text-secondary, #a6afc7);
}
</style>
