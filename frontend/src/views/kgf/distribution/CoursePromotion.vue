<template>
  <el-card class="course-promotion" shadow="never">
    <template #header><h3>课程宣传短片 · AI 生成</h3></template>
    <p>海螺生成 10 秒画面，并合成本课程讲解或已声明使用权的配乐。不是本人数字人口型视频。</p>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" />
    <p v-if="result">
      {{ PROMOTION_LABELS[result.status] || result.status }} <span v-if="result.taskId">· 原任务 {{ result.taskId }}</span>
    </p>
    <p v-if="result?.errorMessage" role="alert">{{ result.errorMessage }}</p>
    <el-alert v-if="result && !result.enabled" title="宣传短片尚未启用，需管理员确认供应商与费用配置。" type="info" :closable="false" />
    <video v-if="video" :src="video" controls playsinline preload="metadata" style="width: 100%; max-height: 360px" />
    <el-checkbox v-if="result?.enabled && ['none', 'failed', 'complete', 'stale'].includes(result.status)" v-model="confirmed" :disabled="busy">
      我确认此次生成可能消耗供应商额度，配置估算费用约 ¥{{ result.estimatedCostYuan }}；全平台每天共享 5 次额度，每租户不超过 5 次，实际账单以供应商为准。
    </el-checkbox>
    <div class="course-promotion__actions">
      <el-button :disabled="busy" @click="load">读取已存状态</el-button>
      <el-button
        v-if="result?.enabled && ['none', 'failed', 'complete', 'stale'].includes(result.status)"
        :disabled="busy || !confirmed"
        :loading="busy"
        @click="create"
        >{{ result.status === 'none' ? '确认生成' : '重新生成（新的计费任务）' }}</el-button
      >
      <el-button v-if="result?.enabled && canRefreshPromotion(result.status, result.taskId)" :disabled="busy" :loading="busy" @click="refresh"
        >查询 / 继续合成原任务</el-button
      >
      <el-button v-if="result?.status === 'complete'" :disabled="busy" @click="preview">预览成片</el-button>
      <a v-if="video" :href="video" download="course-promotion.mp4">下载 MP4</a>
    </div>
    <p v-if="result?.status === 'unknown' && !result?.taskId">为避免重复扣费，无法直接新建，请管理员核对供应商任务记录。</p>
    <p>刷新页面会保留原任务；“读取已存状态”不请求供应商。“继续”只检查原任务，不重新创建。</p>
  </el-card>
</template>
<script setup lang="ts">
import {
  getPromotion,
  createPromotion,
  refreshPromotion,
  promotionContent,
  PROMOTION_LABELS,
  canRefreshPromotion,
  type Promotion
} from '@/api/kgf/promotion';
import { mediaErrorMessage } from '@/kgf/mediaAssets';
const props = defineProps<{ courseId: string }>();
const result = ref<Promotion | null>(null),
  error = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  video = ref('');
let generation = 0;
let abort: AbortController | undefined;
function clean() {
  generation++;
  abort?.abort();
  if (video.value) URL.revokeObjectURL(video.value);
  video.value = '';
  busy.value = false;
  confirmed.value = false;
}
async function load() {
  const id = props.courseId,
    g = ++generation;
  error.value = '';
  try {
    const data = await getPromotion(id);
    if (g === generation) result.value = data;
  } catch (e) {
    if (g === generation) error.value = mediaErrorMessage(e, '无法读取宣传短片状态');
  }
}
async function run(action: (id: string, signal: AbortSignal) => Promise<Promotion>) {
  if (busy.value) return;
  const g = ++generation,
    id = props.courseId;
  abort?.abort();
  abort = new AbortController();
  busy.value = true;
  error.value = '';
  try {
    const data = await action(id, abort.signal);
    if (g === generation) {
      result.value = data;
      confirmed.value = false;
    }
  } catch (e) {
    if (g === generation) error.value = mediaErrorMessage(e, '请求中断，请读取已存状态后继续原任务');
  } finally {
    if (g === generation) busy.value = false;
  }
}
function create() {
  if (!confirmed.value || !result.value?.enabled) return;
  const newAttempt = result.value.status !== 'none';
  void run((id, signal) => createPromotion(id, newAttempt, signal));
}
function refresh() {
  if (result.value?.enabled && canRefreshPromotion(result.value.status, result.value.taskId)) void run(refreshPromotion);
}
async function preview() {
  if (busy.value) return;
  const g = ++generation,
    id = props.courseId;
  abort?.abort();
  abort = new AbortController();
  busy.value = true;
  try {
    const blob = await promotionContent(id, abort.signal);
    if (g === generation) {
      if (video.value) URL.revokeObjectURL(video.value);
      video.value = URL.createObjectURL(blob);
    }
  } catch (e) {
    if (g === generation) error.value = mediaErrorMessage(e);
  } finally {
    if (g === generation) busy.value = false;
  }
}
watch(
  () => props.courseId,
  () => {
    clean();
    result.value = null;
    if (props.courseId) void load();
  },
  { immediate: true }
);
onBeforeUnmount(clean);
</script>
<style scoped>
.course-promotion {
  margin-bottom: 18px;
}
h3 {
  margin: 0;
}
p {
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.course-promotion__actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 14px;
}
.el-checkbox {
  height: auto;
  white-space: normal;
}
a {
  color: var(--el-color-primary);
}
</style>
