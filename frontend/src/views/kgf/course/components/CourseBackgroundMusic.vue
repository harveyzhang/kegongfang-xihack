<template>
  <section class="course-bgm kgf-glass">
    <h3>背景音乐</h3>
    <p>上传有权使用的纯音乐，课程讲解时低音量播放。平台记录你的声明，不代替版权审核。</p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" />
    <p v-if="music">{{ music.displayName }} · {{ music.durationSeconds }} 秒</p>
    <audio v-if="previewUrl" :src="previewUrl" controls preload="metadata" />
    <div class="course-bgm__actions">
      <el-button v-if="music" :disabled="busy" @click="preview">试听已保存音乐</el-button>
      <el-button v-if="music && editable" :disabled="busy" @click="remove">移除</el-button>
      <el-button :disabled="busy" @click="load">刷新</el-button>
    </div>
    <template v-if="editable">
      <input
        type="file"
        accept="audio/wav,audio/mpeg,audio/ogg,audio/webm,audio/mp4,.mp3,.wav,.ogg,.webm,.m4a"
        :disabled="busy"
        aria-label="选择背景音乐"
        @change="pick"
      />
      <el-input
        v-model="scope"
        :disabled="busy"
        maxlength="500"
        placeholder="填写授权来源及允许用途，例如本人原创、用于本课程在线播放"
        aria-label="音乐授权来源及用途"
      />
      <label>配乐音量 <el-slider v-model="volume" :min="0" :max="50" :disabled="busy" /></label>
      <el-checkbox v-model="confirmed" :disabled="busy">我确认有权将这段音乐用于本课程及已声明用途。</el-checkbox>
      <el-button :loading="busy" :disabled="!file || !confirmed || !scope.trim() || busy" @click="save">{{
        music ? '替换配乐' : '保存配乐'
      }}</el-button>
    </template>
    <p v-else>已发布课程需先下架才能修改配乐；最长 10 分钟、最大 25 MB。</p>
  </section>
</template>
<script setup lang="ts">
import {
  getBackgroundMusic,
  uploadBackgroundMusic,
  removeBackgroundMusic,
  previewBackgroundMusic,
  type BackgroundMusic
} from '@/api/kgf/backgroundMusic';
import { mediaErrorMessage } from '@/kgf/mediaAssets';
const props = defineProps<{ courseId: string; status: string }>();
const editable = computed(() => ['review', 'failed', 'offline'].includes(props.status));
const music = ref<BackgroundMusic | null>(null);
const file = ref<File | null>(null);
const scope = ref('');
const volume = ref(20);
const confirmed = ref(false);
const busy = ref(false);
const error = ref('');
const previewUrl = ref('');
let generation = 0;
let contextVersion = 0;
function clearPreview() {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value);
  previewUrl.value = '';
}
async function load() {
  const current = ++generation;
  try {
    const result = await getBackgroundMusic(props.courseId);
    if (current === generation) {
      music.value = result;
      error.value = '';
    }
  } catch (cause) {
    if (current === generation) error.value = mediaErrorMessage(cause, '背景音乐暂不可用');
  }
}
function pick(event: Event) {
  const input = event.target as HTMLInputElement;
  const selected = input.files?.[0];
  confirmed.value = false;
  if (selected && (selected.size === 0 || selected.size > 25 * 1024 * 1024)) {
    ElMessage.warning('音乐须非空且不超过 25 MB');
    input.value = '';
    file.value = null;
    return;
  }
  file.value = selected ?? null;
}
async function save() {
  if (!editable.value || busy.value || !file.value || !confirmed.value || !scope.value.trim()) return;
  busy.value = true;
  const id = props.courseId;
  const context = contextVersion;
  const selected = file.value;
  try {
    await uploadBackgroundMusic(id, selected, scope.value.trim(), volume.value / 100);
    if (context === contextVersion && id === props.courseId) {
      clearPreview();
      await load();
      if (context !== contextVersion) return;
      confirmed.value = false;
      file.value = null;
    }
  } catch (cause) {
    if (context === contextVersion) ElMessage.error(mediaErrorMessage(cause));
  } finally {
    if (context === contextVersion) busy.value = false;
  }
}
async function remove() {
  if (!editable.value || busy.value) return;
  const id = props.courseId;
  const context = contextVersion;
  try {
    await ElMessageBox.confirm('移除本课程的背景音乐？', '移除配乐', { type: 'warning' });
  } catch {
    return;
  }
  if (context !== contextVersion || id !== props.courseId || !editable.value || busy.value) return;
  busy.value = true;
  try {
    await removeBackgroundMusic(id);
    if (context !== contextVersion) return;
    clearPreview();
    await load();
  } catch (cause) {
    if (context === contextVersion) ElMessage.error(mediaErrorMessage(cause));
  } finally {
    if (context === contextVersion) busy.value = false;
  }
}
async function preview() {
  if (busy.value) return;
  const context = contextVersion;
  const current = generation;
  busy.value = true;
  try {
    const blob = await previewBackgroundMusic(props.courseId);
    if (current === generation) {
      clearPreview();
      previewUrl.value = URL.createObjectURL(blob);
    }
  } catch (cause) {
    if (context === contextVersion) ElMessage.error(mediaErrorMessage(cause));
  } finally {
    if (context === contextVersion) busy.value = false;
  }
}
watch(
  () => props.courseId,
  () => {
    contextVersion++;
    busy.value = false;
    clearPreview();
    file.value = null;
    confirmed.value = false;
    void load();
  },
  { immediate: true }
);
onBeforeUnmount(() => {
  contextVersion++;
  generation++;
  clearPreview();
});
</script>
<style scoped>
.course-bgm {
  padding: 20px;
  border-radius: 16px;
}
p {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.course-bgm__actions {
  display: flex;
  gap: 8px;
  margin: 12px 0;
}
input,
.el-input,
label,
audio {
  display: block;
  width: 100%;
  margin: 10px 0;
}
</style>
