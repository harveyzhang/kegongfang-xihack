<template>
  <div class="kgf-cd">
    <router-link to="/course" class="kgf-cd__back"><KgfIcon name="arrowLeft" :size="16" />返回课程列表</router-link>

    <div v-if="loading && !detail" class="kgf-cd__skeleton kgf-glass" aria-busy="true" aria-label="加载中"><i /><i /><i /><i /></div>

    <div v-else-if="loadError && !detail" class="kgf-cd__state kgf-glass" role="alert">
      <KgfIcon name="alert" :size="22" />
      <p>课程加载失败，可能已被删除或没有查看权限</p>
      <div class="kgf-cd__state-actions">
        <el-button @click="router.push('/course')">返回列表</el-button>
        <el-button type="primary" @click="init">重新加载</el-button>
      </div>
    </div>

    <template v-else-if="detail">
      <header class="kgf-cd__head">
        <div class="kgf-cd__tags">
          <CourseStatusTag :status="progress.status" />
          <span v-if="detail.course.version > 0" class="kgf-cd__chip">v{{ detail.course.version }}</span>
          <span v-if="showFlagChip" class="kgf-cd__chip kgf-cd__chip--warn" title="评测未达标，发布前需要人工确认"><KgfIcon name="alert" :size="13" />需人工确认</span>
          <span v-if="ttsFailed" class="kgf-cd__chip kgf-cd__chip--danger" title="有语音在自动重新合成后仍未通过自检"><KgfIcon name="alert" :size="13" />语音自检未通过</span>
        </div>
        <h2 class="kgf-cd__title">{{ detail.course.title || '未命名课程' }}</h2>
        <p v-if="detail.course.summary" class="kgf-cd__summary">{{ detail.course.summary }}</p>
      </header>

      <div v-if="pollGaveUp" class="kgf-cd__warn" role="alert">
        <KgfIcon name="alert" :size="16" />进度刷新中断了，请检查网络后<button type="button" @click="resume">继续刷新</button>
      </div>

      <CourseProgress
        v-if="progressMode"
        :mode="progressMode"
        :status="progress.status"
        :step="progress.step"
        :error-msg="progress.errorMsg"
        :media-done="mediaDone"
        :media-total="mediaTotal"
        :check-done="checkDone"
      >
        <template v-if="progress.status === 'failed'" #footer>
          <el-button @click="router.push('/course')">返回列表</el-button>
          <el-button
            v-if="progressMode === 'publish'"
            type="primary"
            class="kgf-btn-grad"
            :loading="retrying"
            @click="retryPublish"
          ><KgfIcon name="refresh" :size="16" />继续发布</el-button>
          <el-button v-else type="primary" class="kgf-btn-grad" @click="router.push('/course/create')"><KgfIcon name="plus" :size="16" />重新新建</el-button>
        </template>
      </CourseProgress>

      <CourseReview v-if="hasContent" :detail="detail" :status="progress.status" :reload="refresh" />
    </template>
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { getCourse, getCourseProgress, publishCourse } from '@/api/kgf/course';
import { isBusyStatus, isPublishPhase, ttsFailedCount } from '@/kgf/course';
import { usePoll } from '@/kgf/usePoll';
import type { CourseDetail, CourseProgress as ProgressState } from '@/api/kgf/types';
import CourseStatusTag from './components/CourseStatusTag.vue';
import CourseProgress from './components/CourseProgress.vue';
import CourseReview from './components/CourseReview.vue';

const route = useRoute();
const router = useRouter();
const courseId = String(route.params.id);

const detail = ref<CourseDetail | null>(null);
const loading = ref(true);
const loadError = ref(false);
const pollGaveUp = ref(false);
const retrying = ref(false);
const progress = reactive<ProgressState>({ status: 'generating', step: '', errorMsg: '' });

const hasContent = computed(() => !!detail.value && detail.value.lessons.zh.length > 0 && progress.status !== 'generating');

/** 进度卡：生成中 / 生成失败 → 生成流程；发布中 / 发布失败 → 发布流程；评审与已发布不显示 */
const progressMode = computed<'generate' | 'publish' | null>(() => {
  const { status, step } = progress;
  if (status === 'generating') return 'generate';
  if (status === 'publishing') return 'publish';
  if (status === 'failed') return isPublishPhase(status, step) ? 'publish' : 'generate';
  return null;
});

const mediaDone = computed(() => detail.value?.media.filter((m) => m.kind === 'audio').length ?? 0);
const mediaTotal = computed(() => (detail.value?.lessons.zh.length ?? 0) * 3);
const checkDone = computed(() => detail.value?.media.filter((m) => m.kind === 'audio' && m.check).length ?? 0);

// 语音自检未通过（自动重新合成一次仍未达标）会让课程被标红；评测未达标才显示琥珀色「需人工确认」
const ttsFailed = computed(() => !!detail.value && progress.status !== 'publishing' && ttsFailedCount(detail.value.media) > 0);
const evalFlagged = computed(() => {
  const e = detail.value?.evalReport;
  return !!e && ((e.coverage !== null && e.coverage < 90) || (e.quiz !== null && e.quiz < 90));
});
const showFlagChip = computed(() => !!detail.value?.course.flagged && (evalFlagged.value || !ttsFailed.value));

function sync(d: CourseDetail) {
  detail.value = d;
  progress.status = d.course.status;
  progress.step = d.course.step;
  progress.errorMsg = d.course.errorMsg;
}

async function refresh() {
  sync(await getCourse(courseId));
}

let ticks = 0;
const poller = usePoll(
  async () => {
    const before = progress.status;
    const p = await getCourseProgress(courseId);
    Object.assign(progress, p);
    ticks += 1;
    if (p.status !== before) {
      await refresh();
      if (before === 'generating' && p.status === 'review') ElMessage.success('课程已生成，请审核后发布');
      if (before === 'publishing' && p.status === 'published') ElMessage.success('发布完成，数字人课程页已上线');
    } else if (p.status === 'publishing' && ticks % 2 === 0) {
      await refresh(); // 顺带更新已合成的语音数量
    }
    return isBusyStatus(progress.status);
  },
  2000,
  { onGiveUp: () => (pollGaveUp.value = true) }
);

const resume = () => {
  pollGaveUp.value = false;
  poller.start(true);
};

async function retryPublish() {
  if (retrying.value) return;
  retrying.value = true;
  try {
    const confirmFlagged = !!detail.value?.course.flagged;
    if (confirmFlagged) {
      await ElMessageBox.confirm('评测有未达标项。确认保留当前内容并继续发布吗？', '确认继续发布', {
        confirmButtonText: '继续发布',
        cancelButtonText: '再检查一下',
        type: 'warning'
      });
    }
    await publishCourse(courseId, confirmFlagged);
    ElMessage.success('已继续发布，将从已完成阶段接着处理');
    await refresh();
    poller.start(true);
  } catch {
    /* 请求层已提示 */
  } finally {
    retrying.value = false;
  }
}

async function init() {
  loading.value = true;
  loadError.value = false;
  try {
    await refresh();
    if (isBusyStatus(progress.status)) poller.start();
  } catch {
    loadError.value = true;
  } finally {
    loading.value = false;
  }
}

// 评审页保存、发布、模拟篡改之后由子组件通知刷新；发布后状态变为发布中，开始轮询
watch(
  () => progress.status,
  (status) => {
    if (isBusyStatus(status) && !poller.running.value) poller.start();
  }
);

onMounted(init);
</script>

<style scoped>
.kgf-cd {
  max-width: 1600px;
  margin: 0;
  padding: 8px 8px 48px;
  animation: kgf-cd-rise var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-cd__back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
  padding: 6px 10px 6px 6px;
  border-radius: var(--kgf-radius-pill);
  color: var(--kgf-text-muted) !important;
  font-size: var(--kgf-fs-sm);
  transition: color var(--kgf-dur-fast) var(--kgf-ease);
}

.kgf-cd__back:hover {
  color: var(--kgf-cyan-soft) !important;
}

.kgf-cd__back:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cd__head {
  margin-bottom: 18px;
}

.kgf-cd :deep(.kgf-pg) {
  margin-bottom: 20px;
}

.kgf-cd__tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.kgf-cd__chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 24px;
  padding: 0 10px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid var(--kgf-border-strong);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  line-height: 1;
}

.kgf-cd__chip--warn {
  border-color: rgba(251, 191, 36, 0.34);
  background: rgba(251, 191, 36, 0.1);
  color: #fcd34d;
}

.kgf-cd__chip--danger {
  border-color: rgba(251, 113, 133, 0.45);
  background: rgba(251, 113, 133, 0.12);
  color: #fda4af;
}

.kgf-cd__title {
  margin: 12px 0 0;
  font-size: var(--kgf-fs-2xl);
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.02em;
  color: var(--kgf-text);
}

.kgf-cd__summary {
  max-width: 880px;
  margin: 10px 0 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
}

.kgf-cd__warn {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
  padding: 10px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid rgba(251, 191, 36, 0.32);
  background: rgba(251, 191, 36, 0.08);
  color: #fcd34d;
  font-size: var(--kgf-fs-sm);
}

.kgf-cd__warn button {
  padding: 0;
  border: 0;
  background: none;
  color: var(--kgf-cyan-soft);
  font: inherit;
  text-decoration: underline;
  cursor: pointer;
}

.kgf-cd__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 28px;
}

.kgf-cd__skeleton i {
  display: block;
  height: 16px;
  border-radius: 6px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.04), rgba(255, 255, 255, 0.09), rgba(255, 255, 255, 0.04));
  background-size: 200% 100%;
  animation: kgf-cd-shimmer 1.6s linear infinite;
}

.kgf-cd__skeleton i:nth-child(1) {
  width: 22%;
  height: 24px;
}

.kgf-cd__skeleton i:nth-child(2) {
  width: 60%;
  height: 26px;
}

.kgf-cd__skeleton i:nth-child(3) {
  width: 90%;
}

.kgf-cd__skeleton i:nth-child(4) {
  width: 72%;
}

.kgf-cd__state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 56px 24px;
  color: var(--kgf-text-muted);
  text-align: center;
}

.kgf-cd__state p {
  margin: 0;
  font-size: var(--kgf-fs-md);
}

.kgf-cd__state-actions {
  display: flex;
  gap: 10px;
}

@keyframes kgf-cd-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes kgf-cd-shimmer {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}

@media (max-width: 760px) {
  .kgf-cd {
    padding: 4px 8px 40px;
  }

  .kgf-cd__title {
    font-size: var(--kgf-fs-xl);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-cd,
  .kgf-cd__skeleton i {
    animation: none;
  }
}
</style>
