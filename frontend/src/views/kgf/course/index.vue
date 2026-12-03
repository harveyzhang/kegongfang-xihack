<template>
  <div class="kgf-cl">
    <div class="kgf-cl__toolbar">
      <div class="kgf-cl__filters" role="group" aria-label="按状态筛选">
        <button
          v-for="f in COURSE_STATUS_FILTERS"
          :key="f.value || 'all'"
          type="button"
          class="kgf-cl__filter"
          :class="{ 'is-active': query.status === f.value }"
          :aria-pressed="query.status === f.value"
          @click="setStatus(f.value)"
        >
          {{ f.label }}
        </button>
      </div>
      <div class="kgf-cl__actions">
        <button type="button" class="kgf-cl__icon-btn" aria-label="刷新列表" title="刷新" @click="load()">
          <KgfIcon name="refresh" :size="17" :class="{ 'is-spin': loading }" />
        </button>
        <el-button type="primary" class="kgf-btn-grad kgf-cl__new" data-testid="course-new" @click="router.push('/course/create')">
          <KgfIcon name="plus" :size="16" />新建课程
        </el-button>
      </div>
    </div>

    <ul v-if="loading && !rows.length" class="kgf-cl__grid" aria-busy="true" aria-label="加载中">
      <li v-for="n in 6" :key="n" class="kgf-cl__skeleton kgf-glass"><i /><i /><i /></li>
    </ul>

    <div v-else-if="error && !rows.length" class="kgf-cl__state kgf-glass" role="alert">
      <KgfIcon name="alert" :size="22" />
      <p>课程列表加载失败</p>
      <el-button @click="load()">重新加载</el-button>
    </div>

    <div v-else-if="!rows.length" class="kgf-cl__state kgf-glass">
      <KgfIcon name="course" :size="22" />
      <p>{{ query.status ? '该状态下暂无课程' : '还没有课程，上传一份资料开始第一门课' }}</p>
      <el-button v-if="!query.status" type="primary" class="kgf-btn-grad" @click="router.push('/course/create')">
        <KgfIcon name="plus" :size="16" />新建课程
      </el-button>
    </div>

    <ul v-else class="kgf-cl__grid">
      <li v-for="c in rows" :key="c.id">
        <router-link :to="`/course/${c.id}`" class="kgf-cl__card kgf-glass" :data-testid="`course-card-${c.id}`">
          <div class="kgf-cl__card-top">
            <CourseStatusTag :status="c.status" />
            <span v-if="c.flagged" class="kgf-cl__flag" title="评测未达标，发布前需要人工确认"><KgfIcon name="alert" :size="13" />需人工确认</span>
            <span v-if="c.version > 0" class="kgf-cl__ver">v{{ c.version }}</span>
          </div>
          <h3 class="kgf-cl__title">{{ c.title || '未命名课程' }}</h3>
          <p class="kgf-cl__summary">{{ c.summary || summaryFallback(c) }}</p>
          <footer class="kgf-cl__foot">
            <span class="kgf-cl__time">
              <template v-if="c.status === 'published' && c.publishedAt">发布于 {{ fmtShortTime(c.publishedAt) }}</template>
              <template v-else>创建于 {{ fmtShortTime(c.createTime) }}</template>
            </span>
            <KgfIcon name="arrowRight" :size="16" class="kgf-cl__go" />
          </footer>
          <div
            v-if="courseLifecycleActions(c.status).length"
            class="kgf-cl__lifecycle"
            data-testid="course-lifecycle-actions"
            @click.prevent.stop
          >
            <button
              v-if="courseLifecycleActions(c.status).includes('offline')"
              type="button"
              class="kgf-cl__lifecycle-btn"
              :disabled="mutatingId === c.id"
              @click="runLifecycle(c, 'offline')"
            >下架</button>
            <button
              v-if="courseLifecycleActions(c.status).includes('online')"
              type="button"
              class="kgf-cl__lifecycle-btn kgf-cl__lifecycle-btn--primary"
              :disabled="mutatingId === c.id"
              @click="runLifecycle(c, 'online')"
            >重新上架</button>
            <button
              v-if="courseLifecycleActions(c.status).includes('delete')"
              type="button"
              class="kgf-cl__lifecycle-btn kgf-cl__lifecycle-btn--danger"
              :disabled="mutatingId === c.id"
              @click="runLifecycle(c, 'delete')"
            >删除</button>
          </div>
          <i v-if="isBusyStatus(c.status)" class="kgf-cl__bar" aria-hidden="true" />
        </router-link>
      </li>
    </ul>

    <el-pagination
      v-if="total > query.pageSize"
      v-model:current-page="query.pageNum"
      class="kgf-cl__pager"
      background
      layout="prev, pager, next"
      :page-size="query.pageSize"
      :total="total"
      @current-change="load()"
    />
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { deleteCourse, listCourses, offlineCourse, onlineCourse } from '@/api/kgf/course';
import { COURSE_STATUS_FILTERS, GENERATE_STEPS, PUBLISH_STEPS, fmtShortTime, isBusyStatus, matchStepIndex } from '@/kgf/course';
import { courseLifecycleActions, type CourseLifecycleAction } from '@/kgf/courseLifecycle';
import { usePoll } from '@/kgf/usePoll';
import type { CourseListItem, CourseStatus } from '@/api/kgf/types';
import CourseStatusTag from './components/CourseStatusTag.vue';

const router = useRouter();

const rows = ref<CourseListItem[]>([]);
const total = ref(0);
const loading = ref(false);
const error = ref(false);
const mutatingId = ref('');
const query = reactive<{ pageNum: number; pageSize: number; status: CourseStatus | '' }>({ pageNum: 1, pageSize: 12, status: '' });

/** silent：后台轮询刷新，不显示加载态、不清空错误提示以外的状态 */
async function load(silent = false) {
  if (!silent) loading.value = true;
  try {
    const res = await listCourses({ pageNum: query.pageNum, pageSize: query.pageSize, status: query.status });
    rows.value = res.rows;
    total.value = res.total;
    error.value = false;
  } catch (err) {
    if (!silent) error.value = true;
    throw err;
  } finally {
    if (!silent) loading.value = false;
  }
}

const loadSafe = async () => {
  try {
    await load();
  } catch {
    /* 错误态已在页面显示，请求层已给出提示 */
  }
};

const setStatus = (value: CourseStatus | '') => {
  if (query.status === value) return;
  query.status = value;
  query.pageNum = 1;
  loadSafe();
};

// 有进行中的课程时每 4 秒静默刷新一次
const poller = usePoll(
  async () => {
    await load(true);
    return rows.value.some((c) => isBusyStatus(c.status));
  },
  4000
);

watch(
  () => rows.value.some((c) => isBusyStatus(c.status)),
  (busy) => (busy ? poller.start() : poller.stop()),
  { immediate: true }
);

const stepLabel = (c: CourseListItem) => {
  const defs = c.status === 'publishing' ? PUBLISH_STEPS : GENERATE_STEPS;
  const idx = matchStepIndex(defs, c.step);
  return idx >= 0 ? defs[idx].label : '';
};

const summaryFallback = (c: CourseListItem) => {
  if (c.status === 'generating') return stepLabel(c) ? `正在${stepLabel(c)}…` : '正在生成课程，请稍候…';
  if (c.status === 'publishing') return stepLabel(c) ? `发布中：${stepLabel(c)}` : '正在发布，请稍候…';
  if (c.status === 'failed') return '生成没有完成，点击查看原因';
  return '暂无简介';
};

async function runLifecycle(course: CourseListItem, action: CourseLifecycleAction) {
  const messages: Record<CourseLifecycleAction, { title: string; body: string; success: string }> = {
    offline: {
      title: '确认下架课程',
      body: '下架后公开课程页会立即不可访问，存证、订单和结算会保留。',
      success: '课程已下架，公开页已同步隐藏'
    },
    online: {
      title: '确认重新上架',
      body: '重新上架会恢复公开课程页，不会重新合成语音或新增版本。',
      success: '课程已重新上架，公开页已同步恢复'
    },
    delete: {
      title: '确认删除课程',
      body: '删除会清理课程、课节、媒体和分发数据；已有订单的课程无法删除。',
      success: '课程已删除，列表和公开页已同步更新'
    }
  };
  const message = messages[action];
  try {
    await ElMessageBox.confirm(message.body, message.title, {
      confirmButtonText: action === 'delete' ? '删除' : '确认',
      cancelButtonText: '取消',
      type: action === 'delete' || action === 'offline' ? 'warning' : 'info'
    });
    mutatingId.value = course.id;
    if (action === 'offline') await offlineCourse(course.id);
    if (action === 'online') await onlineCourse(course.id);
    if (action === 'delete') await deleteCourse(course.id);
    ElMessage.success(message.success);
    await loadSafe();
    // 删除最后一张分页卡后回退一页，避免列表停在空页造成“数据没有同步”的错觉。
    if (!rows.value.length && query.pageNum > 1) {
      query.pageNum -= 1;
      await loadSafe();
    }
  } catch {
    /* 用户取消或请求层已提示，列表保留服务端原状 */
  } finally {
    mutatingId.value = '';
  }
}

onMounted(loadSafe);
</script>

<style scoped>
.kgf-cl {
  max-width: 1600px;
  margin: 0;
  padding: 8px 8px 24px;
  animation: kgf-cl-rise var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-cl__toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 14px;
  margin-bottom: 20px;
}

.kgf-cl__filters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.kgf-cl__filter {
  height: 34px;
  padding: 0 15px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-cl__filter:hover {
  color: var(--kgf-text);
  border-color: var(--kgf-border-strong);
}

.kgf-cl__filter.is-active {
  color: var(--kgf-text);
  border-color: rgba(103, 232, 249, 0.4);
  background: linear-gradient(120deg, rgba(34, 211, 238, 0.16), rgba(139, 92, 246, 0.16));
  box-shadow: 0 0 18px -8px rgba(34, 211, 238, 0.6);
}

.kgf-cl__filter:focus-visible,
.kgf-cl__icon-btn:focus-visible,
.kgf-cl__card:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-cl__actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.kgf-cl__icon-btn {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-md);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-cl__icon-btn:hover {
  color: var(--kgf-cyan-soft);
  border-color: var(--kgf-border-glow);
}

.kgf-cl__icon-btn .is-spin {
  animation: kgf-cl-spin 0.9s linear infinite;
}

.el-button.kgf-cl__new {
  height: 38px;
  padding: 0 18px;
  border-radius: var(--kgf-radius-md);
}

.kgf-cl__new :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.kgf-cl__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-cl__card {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 188px;
  padding: 18px 20px 16px;
  color: inherit;
  overflow: hidden;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-cl__card:hover {
  border-color: rgba(103, 232, 249, 0.3);
  box-shadow: var(--kgf-shadow-card), 0 0 24px -10px rgba(34, 211, 238, 0.45);
}

.kgf-cl__card-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.kgf-cl__flag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 22px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(251, 191, 36, 0.34);
  background: rgba(251, 191, 36, 0.1);
  color: #fcd34d;
  font-size: var(--kgf-fs-xs);
  line-height: 1;
}

.kgf-cl__ver {
  margin-left: auto;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.06em;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-cl__title {
  margin: 14px 0 0;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  line-height: 1.45;
  color: var(--kgf-text);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.kgf-cl__summary {
  margin: 8px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.65;
  color: var(--kgf-text-muted);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.kgf-cl__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
  padding-top: 16px;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-cl__lifecycle {
  position: relative;
  z-index: 1;
  display: flex;
  gap: 6px;
  margin-top: 12px;
}

.kgf-cl__lifecycle-btn {
  min-height: 28px;
  padding: 0 9px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-sm);
  background: rgba(15, 23, 42, 0.42);
  color: var(--kgf-text-secondary);
  font: inherit;
  font-size: var(--kgf-fs-xs);
  cursor: pointer;
}

.kgf-cl__lifecycle-btn:hover:not(:disabled) {
  color: var(--kgf-text);
  border-color: var(--kgf-border-glow);
}

.kgf-cl__lifecycle-btn--primary { color: var(--kgf-cyan-soft); }
.kgf-cl__lifecycle-btn--danger { color: #fda4af; }
.kgf-cl__lifecycle-btn:disabled { opacity: 0.55; cursor: wait; }

.kgf-cl__time {
  font-variant-numeric: tabular-nums;
}

.kgf-cl__go {
  color: var(--kgf-text-faint);
  transition:
    color var(--kgf-dur) var(--kgf-ease),
    transform var(--kgf-dur) var(--kgf-ease);
}

.kgf-cl__card:hover .kgf-cl__go {
  color: var(--kgf-cyan-soft);
  transform: translateX(3px);
}

/* 进行中：底部流光 */
.kgf-cl__bar {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--kgf-cyan), var(--kgf-violet), transparent);
  background-size: 50% 100%;
  background-repeat: no-repeat;
  animation: kgf-cl-bar 1.8s var(--kgf-ease-in-out) infinite;
}

/* 骨架 */
.kgf-cl__skeleton {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-height: 188px;
  padding: 20px;
  list-style: none;
}

.kgf-cl__skeleton i {
  display: block;
  height: 14px;
  border-radius: 6px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.04), rgba(255, 255, 255, 0.09), rgba(255, 255, 255, 0.04));
  background-size: 200% 100%;
  animation: kgf-cl-shimmer 1.6s linear infinite;
}

.kgf-cl__skeleton i:nth-child(1) {
  width: 28%;
  height: 22px;
}

.kgf-cl__skeleton i:nth-child(2) {
  width: 78%;
  height: 18px;
}

.kgf-cl__skeleton i:nth-child(3) {
  width: 55%;
}

.kgf-cl__state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 56px 24px;
  color: var(--kgf-text-muted);
  text-align: center;
}

.kgf-cl__state p {
  margin: 0;
  font-size: var(--kgf-fs-md);
}

.kgf-cl__pager {
  justify-content: center;
  margin-top: 28px;
}

@keyframes kgf-cl-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes kgf-cl-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-cl-bar {
  from {
    background-position: -60% 0;
  }
  to {
    background-position: 160% 0;
  }
}

@keyframes kgf-cl-shimmer {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}

@media (max-width: 760px) {
  .kgf-cl {
    padding: 4px 8px 24px;
  }

  .kgf-cl__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-cl,
  .kgf-cl__bar,
  .kgf-cl__skeleton i,
  .kgf-cl__icon-btn .is-spin {
    animation: none;
  }
}
</style>
