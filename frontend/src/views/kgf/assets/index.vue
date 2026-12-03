<template>
  <main class="kgf-assets" data-testid="media-assets-page">
    <header class="kgf-assets__head">
      <div>
        <p class="kgf-assets__eyebrow">真人讲师资产</p>
        <h1>真人形象与声音</h1>
        <p class="kgf-assets__muted">上传到私有对象存储，完成本人授权后才可绑定课程和发布。</p>
      </div>
      <div class="kgf-assets__head-actions">
        <el-tag :type="canUseAssets ? 'info' : 'warning'" effect="plain">{{ canUseAssets ? '功能开关已启用' : '采集与上传暂不可用' }}</el-tag>
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button :disabled="saving || !canUseAssets" @click="openCapture">拍照 / 录音录像</el-button>
        <el-button type="primary" :disabled="saving || !canUseAssets" @click="openRegister">上传资产</el-button>
      </div>
    </header>

    <el-alert class="kgf-assets__notice" type="info" :closable="false">
      <template #title>上传前可本地预览；授权后的私有素材提供最长 120 秒预览。</template>
      <template #default
        >服务端校验文件类型、大小、时长和 SHA-256；支持图片及 WAV、MP3、OGG、WebM、MP4、MOV 等音视频。
        音视频解析取决于服务器解析器；未就绪时保留素材供重新校验，校验通过后才能授权、绑定或发布。撤回或删除会使课程绑定失效。</template
      >
    </el-alert>

    <el-card shadow="never" class="kgf-assets__card">
      <el-form inline @submit.prevent>
        <el-form-item label="类型">
          <el-select v-model="query.kind" clearable placeholder="全部类型" style="width: 140px" @change="filterChanged">
            <el-option label="真人形象" value="avatar" />
            <el-option label="真人声音" value="voice" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" clearable placeholder="全部状态" style="width: 150px" @change="filterChanged">
            <el-option v-for="(label, key) in MEDIA_ASSET_STATUS_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-button @click="resetQuery">重置</el-button>
      </el-form>
    </el-card>

    <section v-if="!canUseAssets" class="kgf-assets__state" :role="servicePhase === 'error' ? 'alert' : 'status'">
      <strong>{{
        servicePhase === 'disabled' ? '真人素材功能尚未启用' : servicePhase === 'error' ? '素材服务状态未确认' : '正在检查素材服务'
      }}</strong>
      <span>{{ serviceReason }}</span>
      <el-button :loading="loading" @click="load">重新检查</el-button>
    </section>
    <section v-else-if="!loading && !rows.length" class="kgf-assets__state">
      <strong>暂时没有真人资产</strong>
      <span>点击“上传资产”上传本人图片、视频或声音文件。</span>
    </section>
    <el-card v-else shadow="never" class="kgf-assets__table-card">
      <el-table v-loading="loading" :data="rows" row-key="id" empty-text="暂无资产">
        <el-table-column prop="displayName" label="名称" min-width="190" show-overflow-tooltip />
        <el-table-column label="类型" width="120">
          <template #default="{ row }">{{ mediaAssetKindLabel(row.kind) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="130">
          <template #default="{ row }"
            ><el-tooltip :content="mediaAssetStatusHintFor(row)" placement="top">
              <el-tag :type="statusTagType(row.status)" effect="plain">{{ mediaAssetStatusLabel(row.status) }}</el-tag>
            </el-tooltip></template
          >
        </el-table-column>
        <el-table-column label="版本" width="80"
          ><template #default="{ row }">v{{ row.version }}</template></el-table-column
        >
        <el-table-column prop="contentType" label="媒体类型" min-width="150" show-overflow-tooltip />
        <el-table-column label="更新时间" min-width="170"
          ><template #default="{ row }">{{ row.updatedAt || row.createdAt || '—' }}</template></el-table-column
        >
        <el-table-column label="操作" min-width="270" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'ready'" link type="primary" @click="previewAsset = row">预览</el-button>
            <el-button
              v-if="!['deleted', 'revoked'].includes(row.status)"
              link
              :loading="actionBusy === row.id"
              :disabled="Boolean(actionBusy)"
              @click="revalidate(row)"
              >重新校验</el-button
            >
            <el-button v-if="canConsent(row)" link type="primary" @click="openConsent(row)">授权</el-button>
            <el-button v-if="canRevoke(row.status)" link type="warning" @click="revoke(row)">撤回</el-button>
            <el-button link @click="openAudit(row)">审计</el-button>
            <el-button v-if="canDelete(row.status)" link type="danger" @click="remove(row)">删除</el-button>
            <el-button
              v-if="row.status === 'deleted' && row.objectRetained"
              link
              type="danger"
              :loading="actionBusy === row.id"
              :disabled="Boolean(actionBusy)"
              @click="cleanup(row)"
              >清理原文件</el-button
            >
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="total > query.pageSize"
        v-model:current-page="query.pageNum"
        layout="prev, pager, next"
        :page-size="query.pageSize"
        :total="total"
        @current-change="load"
      />
    </el-card>

    <VoiceProfilesPanel :refresh-key="assetsRevision" />

    <el-dialog
      v-model="registerDialog"
      title="上传真人资产"
      width="min(620px, 94vw)"
      :close-on-click-modal="!saving"
      :close-on-press-escape="!saving"
      :show-close="!saving"
    >
      <el-alert type="info" :closable="false" title="文件会保存到私有对象存储，服务器不会返回永久对象键。" />
      <el-alert v-if="!canUseAssets" type="warning" :closable="false" :title="serviceReason" />
      <el-form ref="registerFormRef" class="kgf-assets__dialog-form" :model="registerForm" label-width="110px" :disabled="saving || !canUseAssets">
        <el-form-item label="资产类型" required
          ><el-radio-group v-model="registerForm.kind" @change="clearUpload"
            ><el-radio value="avatar">真人形象</el-radio><el-radio value="voice">真人声音</el-radio></el-radio-group
          ></el-form-item
        >
        <el-form-item label="显示名称" required
          ><el-input v-model="registerForm.displayName" maxlength="80" show-word-limit placeholder="例如：我的中文讲师声音"
        /></el-form-item>
        <el-form-item label="文件" required
          ><input ref="uploadInput" type="file" :accept="uploadAccept" :disabled="saving || !canUseAssets" @change="onFileChange"
        /></el-form-item>
        <el-form-item v-if="uploadPreviewUrl" label="上传前预览">
          <img v-if="uploadFile?.type.startsWith('image/')" :src="uploadPreviewUrl" alt="待上传照片" class="kgf-assets__local-preview" />
          <audio
            v-else-if="uploadFile?.type.startsWith('audio/')"
            :key="uploadPreviewUrl"
            :src="uploadPreviewUrl"
            controls
            preload="metadata"
            @loadedmetadata="readDuration"
          />
          <video
            v-else
            :key="uploadPreviewUrl"
            :src="uploadPreviewUrl"
            controls
            playsinline
            preload="metadata"
            class="kgf-assets__local-preview"
            @loadedmetadata="readDuration"
          />
        </el-form-item>
        <el-form-item>
          <span class="kgf-assets__dialog-hint">{{ uploadHelpText }}</span>
        </el-form-item>
        <el-form-item v-if="uploadDurationRequired" label="时长（秒）" required
          ><el-input-number v-model="uploadDuration" :min="1" :max="600"
        /></el-form-item>
      </el-form>
      <template #footer
        ><el-button :disabled="saving" @click="registerDialog = false">取消</el-button
        ><el-button type="primary" :loading="saving" :disabled="!canUseAssets" @click="register">上传</el-button></template
      >
    </el-dialog>

    <el-dialog
      v-model="consentDialog"
      title="确认本人授权"
      width="min(640px, 94vw)"
      :close-on-click-modal="!saving"
      :close-on-press-escape="!saving"
      :show-close="!saving"
    >
      <p class="kgf-assets__dialog-hint">资产：{{ selected?.displayName || '—' }}。请确认用途、范围和期限；授权不可默认勾选。</p>
      <el-form class="kgf-assets__dialog-form" :model="consentForm" label-width="110px" :disabled="saving">
        <el-form-item label="授权本人">{{ userStore.nickname || '当前用户' }}（账号 {{ subjectId || '未取得登录身份' }}）</el-form-item>
        <el-form-item label="使用范围" required><el-input v-model="consentForm.scope" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="使用用途" required><el-input v-model="consentForm.purpose" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="有效期至"
          ><el-date-picker v-model="consentForm.expiresAt" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选"
        /></el-form-item>
        <el-form-item label="授权确认内容">
          <pre class="kgf-assets__consent-statement">{{ displayedConsent }}</pre>
        </el-form-item>
        <el-form-item><el-checkbox v-model="consentChecked">我确认本人已阅读用途、保存期限、撤回方式和公开范围。</el-checkbox></el-form-item>
      </el-form>
      <template #footer
        ><el-button :disabled="saving" @click="consentDialog = false">取消</el-button
        ><el-button type="primary" :loading="saving" :disabled="!consentChecked || !subjectId" @click="consent">确认授权</el-button></template
      >
    </el-dialog>

    <el-dialog v-model="auditDialog" title="资产审计记录" width="720px">
      <el-alert v-if="auditError" :title="auditError" type="error" :closable="false" />
      <el-empty v-else-if="!auditLoading && !auditRows.length" description="暂无审计记录" />
      <el-table v-else v-loading="auditLoading" :data="auditRows" size="small">
        <el-table-column prop="eventType" label="事件" width="150" />
        <el-table-column prop="actorId" label="操作人" width="150" />
        <el-table-column label="状态变化" width="180"
          ><template #default="{ row }">{{ row.fromStatus || '—' }} → {{ row.toStatus || '—' }}</template></el-table-column
        >
        <el-table-column prop="createdAt" label="时间" min-width="180" />
        <el-table-column label="元数据" min-width="180"
          ><template #default="{ row }"
            ><code>{{ JSON.stringify(row.metadata) }}</code></template
          ></el-table-column
        >
      </el-table>
    </el-dialog>
    <MediaAssetPreview :asset="previewAsset" @close="previewAsset = null" />
    <MediaCaptureDialog v-if="captureDialog && canUseAssets" @close="captureDialog = false" @captured="useCapturedFile" />
  </main>
</template>

<script setup lang="ts">
import { useUserStore } from '@/store/modules/user';
import { buildConsentEvidence, consentStatement, mediaErrorMessage, mediaUploadError, sha256Bytes } from '@/kgf/mediaAssets';
import MediaAssetPreview from './MediaAssetPreview.vue';
import MediaCaptureDialog from './MediaCaptureDialog.vue';
import VoiceProfilesPanel from './VoiceProfilesPanel.vue';
import {
  consentMediaAsset,
  deleteMediaAsset,
  deleteMediaAssetObject,
  getMediaAssetStatus,
  retryMediaAsset,
  listMediaAssetAudit,
  listMediaAssets,
  MEDIA_ASSET_STATUS_LABELS,
  mediaAssetCanConsent,
  mediaAssetKindLabel,
  mediaAssetStatusHintFor,
  mediaAssetStatusLabel,
  uploadMediaAsset,
  revokeMediaAsset,
  type MediaAsset,
  type MediaAssetAudit,
  type MediaAssetKind,
  type MediaAssetQuery
} from '@/api/kgf/assets';

const rows = ref<MediaAsset[]>([]);
const assetsRevision = ref(0);
let listGeneration = 0;
const total = ref(0);
const loading = ref(false);
const error = ref('');
const servicePhase = ref<'unknown' | 'loading' | 'enabled' | 'disabled' | 'error'>('unknown');
const serviceReason = ref('服务状态确认前，采集和上传保持关闭。');
const canUseAssets = computed(() => servicePhase.value === 'enabled' && !loading.value);
const userStore = useUserStore();
const subjectId = computed(() => String(userStore.userId || ''));
const captureDialog = ref(false);
const previewAsset = ref<MediaAsset | null>(null);
const saving = ref(false);
let saveGeneration = 0;
let saveAbort: AbortController | undefined;
function cancelSave() {
  saveGeneration++;
  saveAbort?.abort();
  saving.value = false;
}
const actionBusy = ref('');
const query = reactive<Required<Pick<MediaAssetQuery, 'pageNum' | 'pageSize'>> & Pick<MediaAssetQuery, 'kind' | 'status'>>({
  pageNum: 1,
  pageSize: 20,
  kind: '',
  status: ''
});
const registerDialog = ref(false);
const consentDialog = ref(false);
const auditDialog = ref(false);
const auditLoading = ref(false);
const auditError = ref('');
const consentChecked = ref(false);
const selected = ref<MediaAsset | null>(null);
const auditRows = ref<MediaAssetAudit[]>([]);
const registerForm = reactive({ kind: 'avatar' as MediaAssetKind, displayName: '' });
const uploadInput = ref<HTMLInputElement>();
const uploadFile = ref<File | null>(null);
const uploadDuration = ref<number | undefined>();
const uploadPreviewUrl = ref('');
const uploadAccept = computed(() =>
  registerForm.kind === 'avatar'
    ? 'image/jpeg,image/png,image/webp,video/mp4,video/webm,video/quicktime'
    : 'audio/wav,audio/x-wav,audio/mpeg,audio/ogg,audio/webm,audio/mp4'
);
const uploadHelpText = computed(() =>
  registerForm.kind === 'avatar'
    ? '支持 JPEG、PNG、WebP、MP4、WebM、MOV；音视频需服务器解析器可用后才能授权。'
    : '支持 WAV、MP3、OGG、WebM 或 MP4 音频；解析器未就绪时保留素材，可稍后重新校验。'
);
const uploadDurationRequired = computed(() =>
  Boolean(uploadFile.value && (uploadFile.value.type.startsWith('audio/') || uploadFile.value.type.startsWith('video/')))
);
const consentForm = reactive({
  scope: '仅用于本人课程的讲师形象或声音生成',
  purpose: '课工坊课程制作与已授权分发',
  expiresAt: ''
});
const consentFields = computed(() => ({
  ...consentForm,
  subjectId: subjectId.value,
  assetId: selected.value?.id || '',
  assetVersion: selected.value?.version || 1
}));
const displayedConsent = computed(() => consentStatement(consentFields.value));
watch(
  displayedConsent,
  () => {
    consentChecked.value = false;
  },
  { flush: 'sync' }
);

const statusTagType = (status: string): 'info' | 'warning' | 'primary' | 'success' | 'danger' =>
  (({
    uploaded: 'info',
    consent_pending: 'primary',
    ready: 'success',
    consented: 'success',
    revoked: 'warning',
    deleted: 'info',
    failed: 'danger',
    processing: 'warning'
  })[status] as 'info' | 'warning' | 'primary' | 'success' | 'danger') || 'info';
const canConsent = (asset: MediaAsset) => mediaAssetCanConsent(asset);
const canRevoke = (status: string) => status === 'consented' || status === 'ready' || status === 'processing';
const canDelete = (status: string) => ['uploaded', 'consent_pending', 'consented', 'processing', 'ready', 'revoked', 'failed'].includes(status);

async function load() {
  const current = ++listGeneration;
  loading.value = true;
  servicePhase.value = 'loading';
  serviceReason.value = '正在检查功能开关，确认前暂不能采集或上传。';
  error.value = '';
  try {
    const status = await getMediaAssetStatus();
    if (current !== listGeneration) return;
    serviceReason.value = status.reason;
    if (!status.enabled) {
      servicePhase.value = 'disabled';
      rows.value = [];
      total.value = 0;
      return;
    }
    const page = await listMediaAssets(query);
    if (current !== listGeneration) return;
    rows.value = page.rows;
    total.value = page.total;
    servicePhase.value = 'enabled';
    assetsRevision.value++;
  } catch {
    if (current === listGeneration) {
      error.value = '暂时无法确认素材服务状态，请刷新重试；采集和上传暂不可用';
      servicePhase.value = 'error';
      serviceReason.value = error.value;
      rows.value = [];
      total.value = 0;
    }
  } finally {
    if (current === listGeneration) loading.value = false;
  }
}

function openCapture() {
  if (saving.value || !canUseAssets.value) return;
  captureDialog.value = true;
}

function openRegister() {
  if (saving.value || !canUseAssets.value) return;
  registerDialog.value = true;
}

function resetQuery() {
  query.pageNum = 1;
  query.kind = '';
  query.status = '';
  load();
}
function filterChanged() {
  query.pageNum = 1;
  void load();
}

async function register() {
  if (saving.value || !canUseAssets.value) return;
  if (!registerForm.displayName.trim() || !uploadFile.value) return ElMessage.warning('请填写名称并选择文件');
  const validation = mediaUploadError(uploadFile.value, registerForm.kind, uploadDuration.value);
  if (validation) return ElMessage.warning(validation);
  saving.value = true;
  const current = ++saveGeneration;
  const controller = new AbortController();
  saveAbort = controller;
  const file = uploadFile.value;
  const kind = registerForm.kind;
  const name = registerForm.displayName.trim();
  const duration = uploadDuration.value;
  try {
    const sha256 = await sha256Bytes(await file.arrayBuffer());
    if (current !== saveGeneration || controller.signal.aborted) return;
    const asset = await uploadMediaAsset(file, kind, name, sha256, duration, controller.signal);
    if (current !== saveGeneration || controller.signal.aborted) return;
    ElMessage.success(asset.status === 'consent_pending' ? '文件已上传，请完成本人授权' : '文件已上传，等待服务端解析，暂不可授权');
    registerDialog.value = false;
    Object.assign(registerForm, { kind: 'avatar', displayName: '' });
    uploadFile.value = null;
    uploadDuration.value = undefined;
    if (uploadInput.value) uploadInput.value.value = '';
    await load();
  } catch (cause) {
    if (current === saveGeneration && !controller.signal.aborted) ElMessage.error(mediaErrorMessage(cause, '上传失败，素材保留在本页，可重试。'));
  } finally {
    if (current === saveGeneration) saving.value = false;
  }
}

function onFileChange(event: Event) {
  if (saving.value || !canUseAssets.value) return;
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0] ?? null;
  clearUpload(false);
  uploadFile.value = file;
  if (file) uploadPreviewUrl.value = URL.createObjectURL(file);
}

function clearUpload(clearInput = true) {
  if (uploadPreviewUrl.value) URL.revokeObjectURL(uploadPreviewUrl.value);
  uploadPreviewUrl.value = '';
  uploadFile.value = null;
  uploadDuration.value = undefined;
  if (clearInput && uploadInput.value) uploadInput.value.value = '';
}

function readDuration(event: Event) {
  const media = event.target as HTMLMediaElement;
  if (media.currentSrc === uploadPreviewUrl.value && Number.isFinite(media.duration)) uploadDuration.value = media.duration;
}

function useCapturedFile(file: File, kind: MediaAssetKind, duration?: number) {
  if (saving.value || !canUseAssets.value) return;
  clearUpload();
  registerForm.kind = kind;
  registerForm.displayName = file.name.replace(/\.[^.]+$/, '');
  uploadFile.value = file;
  uploadDuration.value = duration;
  uploadPreviewUrl.value = URL.createObjectURL(file);
  registerDialog.value = true;
}

function openConsent(asset: MediaAsset) {
  if (saving.value) return;
  selected.value = asset;
  consentChecked.value = false;
  consentDialog.value = true;
}

async function consent() {
  if (saving.value) return;
  if (!selected.value || !consentChecked.value) return ElMessage.warning('请阅读授权内容并勾选确认');
  saving.value = true;
  const current = ++saveGeneration;
  const controller = new AbortController();
  saveAbort = controller;
  try {
    const fields = { ...consentFields.value };
    const evidence = await buildConsentEvidence(fields);
    if (current !== saveGeneration || controller.signal.aborted) return;
    await consentMediaAsset(
      fields.assetId,
      {
        subjectId: fields.subjectId,
        scope: fields.scope.trim(),
        purpose: fields.purpose.trim(),
        evidenceHash: evidence.evidenceHash,
        policyVersion: evidence.policyVersion,
        expiresAt: fields.expiresAt || undefined
      },
      controller.signal
    );
    if (current !== saveGeneration || controller.signal.aborted) return;
    ElMessage.success('授权已记录，资产已通过当前版本的媒体校验');
    consentDialog.value = false;
    await load();
  } catch (cause) {
    if (current === saveGeneration && !controller.signal.aborted) ElMessage.error(mediaErrorMessage(cause));
  } finally {
    if (current === saveGeneration) saving.value = false;
  }
}

async function revoke(asset: MediaAsset) {
  try {
    await ElMessageBox.confirm('撤回后将禁止新生成任务，已有课程可能需要重新审核。确定撤回吗？', '撤回授权', { type: 'warning' });
    await revokeMediaAsset(asset.id);
    previewAsset.value = null;
    ElMessage.success('授权已撤回');
    await load();
  } catch {
    // 用户取消确认或请求失败时由请求层提示，列表保持原状。
  }
}

async function revalidate(asset: MediaAsset) {
  if (actionBusy.value) return;
  actionBusy.value = asset.id;
  previewAsset.value = null;
  try {
    const updated = await retryMediaAsset(asset.id);
    if (updated.status === 'ready') ElMessage.success('媒体重新校验通过');
    else if (updated.status === 'consent_pending') ElMessage.success('媒体校验完成，请完成本人授权');
    else ElMessage.warning('媒体尚未通过校验，素材仍保留，请查看状态后重试');
    await load();
  } catch (cause) {
    ElMessage.error(mediaErrorMessage(cause));
  } finally {
    actionBusy.value = '';
  }
}

async function cleanup(asset: MediaAsset) {
  if (actionBusy.value || asset.status !== 'deleted' || !asset.objectRetained) return;
  try {
    await ElMessageBox.confirm(`将永久清理「${asset.displayName}」的原始文件。此操作不可恢复，元数据和审计记录仍保留。确认继续？`, '永久清理原文件', {
      type: 'warning',
      confirmButtonText: '永久清理',
      cancelButtonText: '保留原文件',
      confirmButtonClass: 'el-button--danger'
    });
  } catch {
    return;
  }
  actionBusy.value = asset.id;
  try {
    await deleteMediaAssetObject(asset.id);
    ElMessage.success('原文件已清理，元数据和审计记录保留');
    await load();
  } catch (cause) {
    ElMessage.error(mediaErrorMessage(cause));
  } finally {
    actionBusy.value = '';
  }
}

async function remove(asset: MediaAsset) {
  try {
    await ElMessageBox.confirm('删除会使派生引用失效，并保留不可逆审计事件。确定删除吗？', '删除资产', {
      type: 'warning',
      confirmButtonText: '删除',
      confirmButtonClass: 'el-button--danger'
    });
    await deleteMediaAsset(asset.id);
    previewAsset.value = null;
    ElMessage.success('资产已删除');
    await load();
  } catch {
    // 用户取消确认或请求失败时由请求层提示，列表保持原状。
  }
}

async function openAudit(asset: MediaAsset) {
  selected.value = asset;
  auditDialog.value = true;
  auditLoading.value = true;
  auditError.value = '';
  try {
    auditRows.value = await listMediaAssetAudit(asset.id);
  } catch (cause) {
    auditRows.value = [];
    auditError.value = mediaErrorMessage(cause, '审计记录加载失败。');
  } finally {
    auditLoading.value = false;
  }
}

watch(registerDialog, (open) => {
  if (!open) {
    cancelSave();
    clearUpload();
  }
});
watch(consentDialog, (open) => {
  if (!open) cancelSave();
});
onBeforeUnmount(() => {
  listGeneration++;
  cancelSave();
  clearUpload();
});
onMounted(load);
</script>

<style scoped>
.kgf-assets__local-preview {
  max-width: 100%;
  max-height: 240px;
}
.kgf-assets__consent-statement {
  white-space: pre-wrap;
  word-break: break-word;
  font: inherit;
  line-height: 1.6;
  margin: 0;
}
.kgf-assets {
  padding: 24px;
  max-width: 1500px;
  margin: 0 auto;
  color: var(--kgf-text, #e5e7eb);
}
.kgf-assets__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
  margin-bottom: 18px;
}
.kgf-assets__head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.kgf-assets__eyebrow {
  margin: 0 0 6px;
  color: var(--kgf-cyan, #67e8f9);
  font-size: 13px;
}
.kgf-assets h1 {
  margin: 0;
  font-size: 28px;
}
.kgf-assets__muted {
  margin: 8px 0 0;
  color: var(--kgf-text-secondary, #b9c2d6);
}
.kgf-assets__notice {
  margin-bottom: 18px;
}
.kgf-assets__card,
.kgf-assets__table-card {
  margin-bottom: 18px;
  background: var(--el-bg-color-overlay);
}
.kgf-assets__state {
  min-height: 220px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  border: 1px solid var(--kgf-border, #29334a);
  border-radius: 14px;
  color: var(--kgf-text-secondary, #b9c2d6);
}
.kgf-assets__state strong {
  color: var(--kgf-text, #e5e7eb);
  font-size: 17px;
}
.kgf-assets__dialog-form {
  margin-top: 20px;
}
.kgf-assets__dialog-hint {
  color: var(--el-text-color-secondary);
}
code {
  color: var(--kgf-purple-soft, #c4b5fd);
  white-space: pre-wrap;
  word-break: break-all;
}
.el-pagination {
  padding: 14px 0 0;
  justify-content: flex-end;
}
@media (max-width: 720px) {
  .kgf-assets {
    padding: 16px;
  }
  .kgf-assets__head {
    flex-direction: column;
  }
}
</style>
