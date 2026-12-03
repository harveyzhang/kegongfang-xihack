<template>
  <div class="kgf-cc">
    <router-link to="/course" class="kgf-cc__back"><KgfIcon name="arrowLeft" :size="16" />返回课程列表</router-link>

    <form class="kgf-cc__card kgf-glass kgf-glow-border" novalidate @submit.prevent="submit">
      <header class="kgf-cc__head">
        <span class="kgf-cc__badge"><KgfIcon name="ai" :size="22" /></span>
        <div>
          <h2 class="kgf-cc__title">新建课程</h2>
          <p class="kgf-cc__desc">上传一份培训资料，AI 自动设计 3 节微课，核对知识点出处并检查合规；确认后一键发布为中英日三语数字人课程。</p>
        </div>
      </header>

      <div class="kgf-cc__field">
        <label class="kgf-cc__label" for="kgf-cc-title">课程标题</label>
        <el-input id="kgf-cc-title" v-model="title" maxlength="200" show-word-limit clearable placeholder="例如：新员工操作规范" size="large" />
      </div>

      <div class="kgf-cc__field kgf-cc__speaker">
        <div class="kgf-cc__label-row">
          <span class="kgf-cc__label">生成前选择讲师</span>
          <span class="kgf-cc__speaker-hint">形象和音色会随课程保存</span>
        </div>
        <div class="kgf-cc__speaker-grid">
          <el-select
            v-model="avatarMediaId"
            class="kgf-cc__speaker-select"
            placeholder="选择虚拟形象"
            :loading="catalogLoading"
            :disabled="catalogLoading || !avatars.length"
            size="large"
          >
            <el-option v-for="avatar in avatars" :key="avatar.id" :label="avatar.label" :value="avatar.id">
              <span>{{ avatar.label }}</span
              ><small>{{ genderLabel(avatar.gender) }}</small>
            </el-option>
          </el-select>
          <el-select
            v-model="voiceId"
            class="kgf-cc__speaker-select"
            placeholder="选择声音"
            :loading="catalogLoading"
            :disabled="catalogLoading || !voiceOptions.length"
            size="large"
          >
            <el-option v-for="voice in voiceOptions" :key="voice.id" :label="voice.label" :value="voice.id">
              <span>{{ voice.label }}</span
              ><small>{{ genderLabel(voice.gender) }}</small>
            </el-option>
          </el-select>
        </div>
        <p v-if="catalogError" class="kgf-cc__speaker-error">{{ catalogError }}；将使用平台默认讲师</p>
        <p v-else class="kgf-cc__speaker-hint">生成讲解使用平台预设；本人素材可在“真人资产”中管理，并在课程审核页关联。声音克隆与真人口播尚未接入。</p>
      </div>

      <div class="kgf-cc__field">
        <div class="kgf-cc__label-row">
          <span class="kgf-cc__label">课程资料</span>
          <div class="kgf-cc__seg" role="tablist" aria-label="资料来源">
            <button type="button" role="tab" :aria-selected="mode === 'file'" :class="{ 'is-active': mode === 'file' }" @click="mode = 'file'">
              上传文件
            </button>
            <button type="button" role="tab" :aria-selected="mode === 'text'" :class="{ 'is-active': mode === 'text' }" @click="mode = 'text'">
              粘贴文本
            </button>
          </div>
        </div>

        <div
          v-if="mode === 'file'"
          class="kgf-cc__drop"
          :class="{ 'is-over': dragging, 'has-file': !!file }"
          role="button"
          tabindex="0"
          :aria-label="file ? `已选择 ${file.name}，点击更换` : '选择文件，或把文件拖到此处'"
          @click="pickFile"
          @keydown.enter.prevent="pickFile"
          @keydown.space.prevent="pickFile"
          @dragover.prevent="dragging = true"
          @dragleave.prevent="dragging = false"
          @drop.prevent="onDrop"
        >
          <input ref="fileInput" type="file" class="kgf-cc__file" :accept="SOURCE_ACCEPT" tabindex="-1" @click.stop @change="onPick" />
          <template v-if="!file">
            <span class="kgf-cc__drop-icon"><KgfIcon name="upload" :size="26" /></span>
            <p class="kgf-cc__drop-title">把 MD / TXT / DOCX / PDF 文件拖到这里，或<em>点击选择</em></p>
            <p class="kgf-cc__drop-hint">文档不超过 {{ MAX_MB }} MB，纯文本不超过 2 MB；扫描 PDF 请先 OCR</p>
          </template>
          <template v-else>
            <span class="kgf-cc__drop-icon is-file"><KgfIcon name="doc" :size="26" /></span>
            <p class="kgf-cc__drop-title kgf-cc__drop-name">{{ file.name }}</p>
            <p class="kgf-cc__drop-hint">{{ fileSize }} · 点击更换文件</p>
            <button type="button" class="kgf-cc__drop-remove" aria-label="移除文件" @click.stop="clearFile">
              <KgfIcon name="close" :size="16" />
            </button>
          </template>
        </div>
        <p v-if="mode === 'file' && previewLoading" role="status">正在提取正文，不会调用 AI……</p>
        <p v-if="mode === 'file' && previewError" role="alert">{{ previewError }}</p>
        <pre v-if="mode === 'file' && preview" class="kgf-cc__preview" aria-label="解析后的正文预览">{{ preview }}</pre>

        <template v-else-if="mode === 'text'">
          <el-input v-model="text" type="textarea" :rows="12" resize="vertical" placeholder="把培训资料的全文粘贴到这里，段落之间空一行……" />
          <p class="kgf-cc__count">{{ text.trim().length }} 字</p>
        </template>
      </div>

      <footer class="kgf-cc__foot">
        <el-button
          type="primary"
          size="large"
          class="kgf-btn-grad kgf-cc__submit"
          native-type="submit"
          :loading="submitting"
          data-testid="course-submit"
        >
          {{ submitting ? '正在提交' : '开始生成' }}<KgfIcon v-if="!submitting" name="arrowRight" :size="18" />
        </el-button>
        <span class="kgf-cc__tip">{{ blockedReason || '生成在后台进行，可离开本页，稍后在课程列表查看。' }}</span>
      </footer>
    </form>
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { generateCourse, getAvatarCatalog } from '@/api/kgf/course';
import { previewSource, sourceFileError, SOURCE_ACCEPT } from '@/api/kgf/source';
import type { AvatarPreset, VoicePreset } from '@/api/kgf/types';

const MAX_MB = 10;
const MIN_TEXT = 30;

const router = useRouter();
const title = ref('');
const mode = ref<'file' | 'text'>('file');
const text = ref('');
const file = ref<File | null>(null);
const preview = ref('');
const previewLoading = ref(false);
const previewError = ref('');
let previewRequest = 0;
const dragging = ref(false);
const submitting = ref(false);
const fileInput = ref<HTMLInputElement>();
const avatars = ref<AvatarPreset[]>([]);
const voices = ref<VoicePreset[]>([]);
const avatarMediaId = ref('');
const voiceId = ref('');
const catalogLoading = ref(false);
const catalogError = ref('');

const voiceOptions = computed(() => {
  const gender = avatars.value.find((avatar) => avatar.id === avatarMediaId.value)?.gender;
  return gender ? voices.value.filter((voice) => voice.gender === gender) : voices.value;
});
const genderLabel = (gender: string) => (gender === 'male' ? '男' : gender === 'female' ? '女' : '');

async function loadAvatarCatalog() {
  catalogLoading.value = true;
  try {
    const catalog = await getAvatarCatalog();
    avatars.value = catalog.avatars;
    voices.value = catalog.voices;
    avatarMediaId.value = avatars.value[0]?.id ?? '';
    voiceId.value = voiceOptions.value[0]?.id ?? '';
  } catch {
    catalogError.value = '讲师目录暂时不可用';
  } finally {
    catalogLoading.value = false;
  }
}

watch(avatarMediaId, () => {
  if (!voiceOptions.value.some((voice) => voice.id === voiceId.value)) {
    voiceId.value = voiceOptions.value[0]?.id ?? '';
  }
});
onMounted(loadAvatarCatalog);

const fileSize = computed(() => {
  const size = file.value?.size ?? 0;
  return size >= 1024 * 1024 ? `${(size / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(size / 1024))} KB`;
});

const blockedReason = computed(() => {
  if (!title.value.trim()) return '请先填写课程标题';
  if (mode.value === 'file' && !file.value) return '请选择一份课程资料';
  if (mode.value === 'file' && previewLoading.value) return '正在提取正文，请稍候';
  if (mode.value === 'file' && previewError.value) return previewError.value;
  if (mode.value === 'text' && text.value.trim().length < MIN_TEXT) return `资料内容太少，至少需要 ${MIN_TEXT} 个字`;
  return '';
});

const pickFile = () => fileInput.value?.click();

async function accept(f: File | undefined) {
  if (!f) return;
  const problem = sourceFileError(f);
  if (problem) {
    ElMessage.warning(problem);
    return;
  }
  const requestId = ++previewRequest;
  file.value = f;
  preview.value = '';
  previewError.value = '';
  previewLoading.value = true;
  if (!title.value.trim()) title.value = f.name.replace(/\.(md|txt|docx|pdf)$/i, '');
  try {
    const result = await previewSource(f);
    if (requestId !== previewRequest) return;
    preview.value = result.text;
  } catch (error: any) {
    if (requestId !== previewRequest) return;
    previewError.value = error?.message || '资料解析失败，请重选文件或粘贴文本';
  } finally {
    if (requestId === previewRequest) previewLoading.value = false;
  }
}

const onPick = (e: Event) => {
  const input = e.target as HTMLInputElement;
  accept(input.files?.[0]);
  input.value = '';
};

const onDrop = (e: DragEvent) => {
  dragging.value = false;
  accept(e.dataTransfer?.files?.[0]);
};

const clearFile = () => {
  ++previewRequest;
  previewLoading.value = false;
  previewError.value = '';
  file.value = null;
  preview.value = '';
};

async function submit() {
  if (submitting.value) return;
  if (blockedReason.value) {
    ElMessage.warning(blockedReason.value);
    return;
  }
  submitting.value = true;
  try {
    const { courseId } = await generateCourse({
      title: title.value.trim(),
      file: mode.value === 'file' ? file.value : null,
      text: mode.value === 'text' ? text.value : '',
      avatarMediaId: avatarMediaId.value || undefined,
      voiceId: voiceId.value || undefined
    });
    if (!courseId) {
      ElMessage.error('提交成功但没有拿到课程编号，请到课程列表查看');
      router.replace('/course');
      return;
    }
    router.replace(`/course/${courseId}`);
  } catch {
    /* 请求层已提示错误 */
  } finally {
    submitting.value = false;
  }
}
</script>

<style scoped>
.kgf-cc {
  max-width: 760px;
  margin: 0 auto;
  padding: 8px 8px 40px;
  animation: kgf-cc-rise var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-cc__back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 14px;
  padding: 6px 10px 6px 6px;
  border-radius: var(--kgf-radius-pill);
  color: var(--kgf-text-muted) !important;
  font-size: var(--kgf-fs-sm);
  transition: color var(--kgf-dur-fast) var(--kgf-ease);
}

.kgf-cc__back:hover {
  color: var(--kgf-cyan-soft) !important;
}

.kgf-cc__back:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cc__card {
  padding: 32px 36px 30px;
  border-radius: var(--kgf-radius-xl);
}

.kgf-cc__head {
  display: flex;
  gap: 16px;
  margin-bottom: 28px;
}

.kgf-cc__badge {
  display: grid;
  place-items: center;
  flex: 0 0 48px;
  height: 48px;
  border-radius: 14px;
  color: var(--kgf-cyan-soft);
  background: linear-gradient(180deg, #172142, #10172b);
  border: 1px solid rgba(103, 232, 249, 0.3);
  box-shadow: 0 8px 22px -8px rgba(34, 211, 238, 0.55);
}

.kgf-cc__title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.04em;
}

.kgf-cc__desc {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-muted);
}

.kgf-cc__field + .kgf-cc__field {
  margin-top: 24px;
}

.kgf-cc__label {
  display: block;
  margin-bottom: 8px;
  font-size: var(--kgf-fs-sm);
  font-weight: 500;
  color: var(--kgf-text-secondary);
}

.kgf-cc__label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;
}

.kgf-cc__label-row .kgf-cc__label {
  margin-bottom: 0;
}

.kgf-cc__seg {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-surface);
}

.kgf-cc__seg button {
  height: 28px;
  padding: 0 14px;
  border: 0;
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  color: var(--kgf-text-muted);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-cc__seg button:hover {
  color: var(--kgf-text);
}

.kgf-cc__seg button.is-active {
  color: var(--kgf-text);
  background: linear-gradient(120deg, rgba(34, 211, 238, 0.22), rgba(139, 92, 246, 0.22));
}

.kgf-cc__seg button:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cc__file {
  display: none;
}

.kgf-cc__drop {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 34px 20px 30px;
  border: 1.5px dashed rgba(148, 163, 184, 0.34);
  border-radius: var(--kgf-radius-lg);
  background: rgba(255, 255, 255, 0.02);
  text-align: center;
  cursor: pointer;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-cc__drop:hover,
.kgf-cc__drop.is-over {
  border-color: rgba(103, 232, 249, 0.6);
  background: rgba(34, 211, 238, 0.05);
}

.kgf-cc__drop.is-over {
  box-shadow: 0 0 0 4px rgba(34, 211, 238, 0.1);
}

.kgf-cc__drop.has-file {
  border-style: solid;
  border-color: rgba(103, 232, 249, 0.34);
}

.kgf-cc__drop:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cc__drop-icon {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  margin-bottom: 8px;
  border-radius: 14px;
  color: var(--kgf-cyan-soft);
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.22);
}

.kgf-cc__drop-title {
  margin: 0;
  font-size: var(--kgf-fs-md);
  font-weight: 500;
  color: var(--kgf-text);
}

.kgf-cc__drop-title em {
  font-style: normal;
  color: var(--kgf-cyan-soft);
}

.kgf-cc__drop-name {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kgf-cc__drop-hint {
  margin: 0;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-cc__drop-remove {
  position: absolute;
  top: 12px;
  right: 12px;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: 1px solid var(--kgf-border);
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.04);
  color: var(--kgf-text-secondary);
  cursor: pointer;
}

.kgf-cc__drop-remove:hover {
  color: var(--kgf-danger);
  border-color: rgba(251, 113, 133, 0.5);
}

.kgf-cc__preview {
  margin: 12px 0 0;
  padding: 12px 14px;
  max-height: 128px;
  overflow: auto;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(7, 11, 22, 0.55);
  color: var(--kgf-text-muted);
  font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace;
  font-size: var(--kgf-fs-xs);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}

.kgf-cc__count {
  margin: 6px 2px 0;
  text-align: right;
  font-size: var(--kgf-fs-xs);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-cc__speaker-hint {
  margin: 0;
  color: var(--kgf-text-muted);
  font-size: var(--kgf-fs-xs);
}

.kgf-cc__speaker-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.kgf-cc__speaker-select {
  width: 100%;
}

.kgf-cc__speaker-select small {
  float: right;
  color: var(--kgf-text-muted);
}

.kgf-cc__speaker-error {
  margin: 8px 0 0;
  color: var(--kgf-danger);
  font-size: var(--kgf-fs-xs);
}

.kgf-cc__foot {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
  margin-top: 30px;
  padding-top: 22px;
  border-top: 1px solid var(--kgf-border);
}

.el-button.kgf-cc__submit {
  height: 46px;
  padding: 0 28px;
  border-radius: var(--kgf-radius-md);
  font-size: var(--kgf-fs-lg);
}

.kgf-cc__submit :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.kgf-cc__tip {
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

@keyframes kgf-cc-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 640px) {
  .kgf-cc__card {
    padding: 22px 18px 20px;
  }

  .kgf-cc__head {
    flex-direction: column;
    gap: 12px;
  }

  .kgf-cc__speaker-grid {
    grid-template-columns: 1fr;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-cc {
    animation: none;
  }
}
</style>
