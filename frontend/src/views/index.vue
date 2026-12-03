<template>
  <div class="kgf-wb">
    <!-- 欢迎区 -->
    <section class="kgf-wb__hero">
      <p class="kgf-wb__eyebrow">工作台 · {{ today }}</p>
      <h1 class="kgf-wb__greet">{{ greeting }}，欢迎回到<span class="kgf-grad-text">课工坊</span></h1>
      <div class="kgf-wb__identity">
        <span class="kgf-wb__chip">
          <KgfIcon name="building" :size="16" />
          <span class="kgf-wb__chip-label">租户</span>
          <span class="kgf-wb__chip-value">{{ tenantName || '—' }}</span>
        </span>
        <span class="kgf-wb__chip">
          <KgfIcon name="evidence" :size="16" />
          <span class="kgf-wb__chip-label">角色</span>
          <span class="kgf-wb__chip-value">{{ roleNames || '—' }}</span>
        </span>
      </div>
    </section>

    <!-- 主线六步 -->
    <section class="kgf-wb__section" aria-labelledby="kgf-wb-pipeline">
      <div class="kgf-wb__section-head">
        <h2 id="kgf-wb-pipeline" class="kgf-wb__title">主线六步</h2>
        <p class="kgf-wb__desc">从一份资料到一门能讲、能卖、能出海的课程</p>
      </div>
      <ol class="kgf-wb__pipeline">
        <li v-for="step in KGF_PIPELINE" :key="step.key" class="kgf-wb__step kgf-glass">
          <div class="kgf-wb__step-top">
            <span class="kgf-wb__step-index">{{ step.index }}</span>
            <span v-if="step.status === 'soon'" class="kgf-soon">即将上线</span>
            <span v-else class="kgf-wb__live">已上线</span>
          </div>
          <span class="kgf-wb__step-icon"><KgfIcon :name="step.icon" :size="22" /></span>
          <h3 class="kgf-wb__step-title">{{ step.title }}</h3>
          <p class="kgf-wb__step-desc">{{ step.desc }}</p>
        </li>
      </ol>
    </section>

    <div class="kgf-wb__split">
      <!-- 指标：课程、分发点击、订单与 AI 用量来自统计接口；未取到数据时只显示「—」 -->
      <section class="kgf-wb__section" aria-labelledby="kgf-wb-metrics">
        <div class="kgf-wb__section-head">
          <h2 id="kgf-wb-metrics" class="kgf-wb__title">关键指标</h2>
          <p class="kgf-wb__desc">课程、分发、订单与 AI 用量实时统计</p>
        </div>
        <div class="kgf-wb__metrics">
          <div v-for="metric in metricCards" :key="metric.key" class="kgf-wb__metric kgf-glass" :data-testid="`metric-${metric.key}`">
            <div class="kgf-wb__metric-head">
              <span class="kgf-wb__metric-label">{{ metric.label }}</span>
              <KgfIcon :name="metric.icon" :size="18" class="kgf-wb__metric-icon" />
            </div>
            <div
              class="kgf-wb__metric-value"
              :class="{ 'has-value': metric.value !== null }"
              :aria-label="metric.value === null ? '暂无数据' : undefined"
            >
              {{ metric.value ?? '—' }}
            </div>
            <span class="kgf-wb__metric-note">{{ metric.note }}</span>
          </div>
        </div>
      </section>

      <!-- 快捷入口 -->
      <section class="kgf-wb__section" aria-labelledby="kgf-wb-quick">
        <div class="kgf-wb__section-head">
          <h2 id="kgf-wb-quick" class="kgf-wb__title">快捷入口</h2>
        </div>
        <div class="kgf-wb__quick">
          <button
            v-for="entry in QUICK_ENTRIES"
            :key="entry.key"
            type="button"
            class="kgf-wb__entry kgf-glass"
            :data-testid="`entry-${entry.key}`"
            @click="openEntry(entry)"
          >
            <span class="kgf-wb__entry-icon"><KgfIcon :name="entry.icon" :size="20" /></span>
            <span class="kgf-wb__entry-text">
              <span class="kgf-wb__entry-title">{{ entry.title }}</span>
              <span class="kgf-wb__entry-desc">{{ entry.desc }}</span>
            </span>
            <KgfIcon v-if="entry.to" name="arrowRight" :size="18" class="kgf-wb__entry-go" />
            <span v-else class="kgf-soon">即将上线</span>
          </button>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup name="Index" lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import type { KgfIconName } from '@/kgf/icons';
import { KGF_PIPELINE } from '@/kgf/pipeline';
import { kgfSoonMessage } from '@/kgf/nav';
import { getStatOverview } from '@/api/kgf/course';
import { getPromoterOverview } from '@/api/kgf/distribution';
import { listOrders } from '@/api/kgf/orders';
import type { StatOverview } from '@/api/kgf/types';
import { getTenantList } from '@/api/login';
import { getUserProfile } from '@/api/system/user';
import { useUserStore } from '@/store/modules/user';

interface QuickEntry {
  key: string;
  title: string;
  desc: string;
  icon: KgfIconName;
  /** 已上线入口的跳转路径；缺省表示即将上线 */
  to?: string;
}

interface MetricDef {
  key: string;
  label: string;
  icon: KgfIconName;
  /** 缺省表示统计接口未覆盖，固定显示「—」与「待接入」 */
  read?: (s: WorkbenchStat) => number | null;
  format?: (n: number) => string;
  note?: (s: WorkbenchStat) => string;
}

/** 工作台统计：课程与 AI 用量（/kgf/stat/overview）+ 分发点击（/kgf/promoter/overview）+ 订单总数（/kgf/order/list） */
type WorkbenchStat = StatOverview & { clickCount: number | null; orderCount: number | null };

const formatCount = (n: number) => n.toLocaleString('zh-CN');
// AI 成本为「元」，数值很小时保留到四位小数
const formatYuan = (n: number) => n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 4 });

const METRICS: MetricDef[] = [
  {
    key: 'courses',
    label: '课程数',
    icon: 'course',
    read: (s) => s.courseCount,
    format: formatCount,
    note: (s) => (s.publishedCount === null ? '' : `其中已发布 ${s.publishedCount} 门`)
  },
  { key: 'languages', label: '覆盖语种', icon: 'globe', read: (s) => s.langCount, format: formatCount, note: () => '已发布课程的语种数' },
  { key: 'clicks', label: '分发点击', icon: 'cursor', read: (s) => s.clickCount, format: formatCount, note: () => '达人专属链接累计点击' },
  { key: 'orders', label: '订单数', icon: 'order', read: (s) => s.orderCount, format: formatCount, note: () => '含课程购买与机构授权' },
  { key: 'aiCalls', label: 'AI 调用次数', icon: 'chip', read: (s) => s.aiRunCount, format: formatCount, note: () => '含生成、评测、翻译、语音' },
  { key: 'aiCost', label: 'AI 成本（元）', icon: 'yuan', read: (s) => s.aiCostYuan, format: formatYuan, note: () => '按调用用量估算' }
];

const QUICK_ENTRIES: QuickEntry[] = [
  { key: 'generate', title: '上传资料生成课程', desc: '导入讲义，一键生成课程', icon: 'upload', to: '/course/create' },
  { key: 'presenter', title: '讲师形象', desc: '数字人讲师的形象与声音', icon: 'avatar' },
  { key: 'distribution', title: '分发中心', desc: '推广链接、二维码与点击统计', icon: 'distribution', to: '/kgf/distribution' },
  { key: 'aiRuns', title: 'AI 运行记录', desc: '每次 AI 调用的明细与成本', icon: 'activity' }
];

const router = useRouter();
const userStore = useUserStore();
const tenantName = ref('');
const roleNames = ref('');
const stat = ref<WorkbenchStat | null>(null);
const statFailed = ref(false);

const metricCards = computed(() =>
  METRICS.map((m) => {
    if (!m.read) return { key: m.key, label: m.label, icon: m.icon, value: null as string | null, note: '待接入' };
    const raw = stat.value ? m.read(stat.value) : null;
    if (raw === null)
      return { key: m.key, label: m.label, icon: m.icon, value: null as string | null, note: statFailed.value ? '暂无数据' : '统计中' };
    return { key: m.key, label: m.label, icon: m.icon, value: (m.format ?? String)(raw), note: m.note?.(stat.value as WorkbenchStat) ?? '' };
  })
);

const now = new Date();
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'short' }).format(now);
const greeting = (() => {
  const hour = now.getHours();
  if (hour < 6) return '夜深了';
  if (hour < 12) return '早上好';
  if (hour < 18) return '下午好';
  return '晚上好';
})();

const openEntry = (entry: QuickEntry) => {
  if (entry.to) {
    router.push(entry.to);
    return;
  }
  ElMessage({ message: kgfSoonMessage(entry.title), type: 'info', grouping: true, duration: 2200 });
};

onMounted(async () => {
  Promise.allSettled([getStatOverview(), getPromoterOverview(), listOrders({ pageNum: 1, pageSize: 1 })]).then(([base, dist, orders]) => {
    if (base.status === 'rejected') {
      statFailed.value = true;
      console.warn('[kgf] 工作台：统计接口加载失败', base.reason);
      return;
    }
    if (dist.status === 'rejected') console.warn('[kgf] 工作台：分发概览加载失败', dist.reason);
    if (orders.status === 'rejected') console.warn('[kgf] 工作台：订单统计加载失败', orders.reason);
    stat.value = {
      ...base.value,
      clickCount: dist.status === 'fulfilled' ? dist.value.clicks : null,
      orderCount: orders.status === 'fulfilled' ? orders.value.total : null
    };
  });
  const [tenantRes, profileRes] = await Promise.allSettled([getTenantList(true), getUserProfile()]);
  if (tenantRes.status === 'fulfilled') {
    const list = tenantRes.value.data?.voList ?? [];
    tenantName.value = list.find((item) => item.tenantId === userStore.tenantId)?.companyName ?? '';
  } else {
    console.warn('[kgf] 工作台：租户列表加载失败', tenantRes.reason);
  }
  if (profileRes.status === 'fulfilled') {
    roleNames.value = profileRes.value.data?.roleGroup ?? '';
  } else {
    console.warn('[kgf] 工作台：个人资料加载失败', profileRes.reason);
  }
});
</script>

<style scoped>
.kgf-wb {
  max-width: 1360px;
  margin: 0 auto;
  padding: 36px 32px 56px;
  color: var(--kgf-text);
  animation: kgf-rise var(--kgf-dur-slow) var(--kgf-ease) both;
}

/* 欢迎区 */
.kgf-wb__eyebrow {
  margin: 0 0 10px;
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.1em;
  color: var(--kgf-text-muted);
}

.kgf-wb__greet {
  margin: 0;
  font-size: 30px;
  line-height: 1.3;
  font-weight: 600;
  letter-spacing: 0.02em;
}

.kgf-wb__identity {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 18px;
}

.kgf-wb__chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 14px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid var(--kgf-border);
  background: var(--kgf-surface);
  color: var(--kgf-cyan-soft);
  font-size: var(--kgf-fs-sm);
}

.kgf-wb__chip-label {
  color: var(--kgf-text-muted);
}

.kgf-wb__chip-value {
  color: var(--kgf-text);
  font-weight: 500;
}

/* 分区 */
.kgf-wb__section {
  margin-top: 40px;
  min-width: 0;
}

.kgf-wb__section-head {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.kgf-wb__title {
  margin: 0;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.06em;
}

.kgf-wb__desc {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

/* 主线六步：卡片 + 贯穿的渐变连线与流光 */
.kgf-wb__pipeline {
  position: relative;
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-wb__pipeline::before,
.kgf-wb__pipeline::after {
  content: '';
  position: absolute;
  top: 74px;
  left: 24px;
  right: 24px;
  height: 1px;
  pointer-events: none;
}

.kgf-wb__pipeline::before {
  background: linear-gradient(90deg, rgba(34, 211, 238, 0.5), rgba(139, 92, 246, 0.5));
}

.kgf-wb__pipeline::after {
  right: auto;
  width: 96px;
  background: linear-gradient(90deg, rgba(103, 232, 249, 0), #a5f3fc, rgba(167, 139, 250, 0));
  box-shadow: 0 0 14px rgba(103, 232, 249, 0.9);
  animation: kgf-wb-flow 6s var(--kgf-ease-in-out) infinite;
}

.kgf-wb__step {
  display: flex;
  flex-direction: column;
  padding: 16px 16px 18px;
  min-width: 0;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-wb__step:hover {
  border-color: rgba(103, 232, 249, 0.3);
  box-shadow:
    var(--kgf-shadow-card),
    0 0 24px -10px rgba(34, 211, 238, 0.45);
}

.kgf-wb__step-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 22px;
}

/* 已上线胶囊：与「即将上线」同尺寸，绿色发光点 */
.kgf-wb__live {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 22px;
  padding: 0 9px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(52, 211, 153, 0.3);
  background: rgba(52, 211, 153, 0.1);
  color: #6ee7b7;
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  line-height: 1;
  white-space: nowrap;
}

.kgf-wb__live::before {
  content: '';
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 8px rgba(52, 211, 153, 0.8);
}

.kgf-wb__step-index {
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.14em;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-wb__step-icon {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  margin: 16px 0 14px;
  border-radius: 12px;
  color: var(--kgf-cyan-soft);
  background: linear-gradient(180deg, #172142, #10172b);
  border: 1px solid rgba(103, 232, 249, 0.28);
  box-shadow: 0 6px 18px -8px rgba(34, 211, 238, 0.55);
}

.kgf-wb__step:nth-child(n + 4) .kgf-wb__step-icon {
  color: var(--kgf-violet-soft);
  border-color: rgba(167, 139, 250, 0.3);
  box-shadow: 0 6px 18px -8px rgba(139, 92, 246, 0.6);
}

.kgf-wb__step-title {
  margin: 0;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
}

.kgf-wb__step-desc {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.55;
  color: var(--kgf-text-muted);
}

/* 指标 + 快捷入口 */
.kgf-wb__split {
  display: grid;
  grid-template-columns: minmax(0, 1.7fr) minmax(320px, 1fr);
  gap: 28px;
  align-items: start;
}

.kgf-wb__metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}

.kgf-wb__metric {
  padding: 16px 18px 18px;
}

.kgf-wb__metric-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.kgf-wb__metric-label {
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-secondary);
}

.kgf-wb__metric-icon {
  color: var(--kgf-text-muted);
}

.kgf-wb__metric-value {
  margin-top: 14px;
  font-size: var(--kgf-fs-3xl);
  line-height: 1;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-secondary);
}

.kgf-wb__metric-value.has-value {
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-wb__metric-note {
  display: inline-block;
  margin-top: 10px;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-wb__quick {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kgf-wb__entry {
  display: flex;
  align-items: center;
  gap: 14px;
  width: 100%;
  padding: 14px 14px 14px 16px;
  font: inherit;
  text-align: left;
  color: inherit;
  cursor: pointer;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-wb__entry:hover {
  border-color: rgba(103, 232, 249, 0.3);
}

.kgf-wb__entry:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-wb__entry-icon {
  display: grid;
  place-items: center;
  flex: 0 0 40px;
  height: 40px;
  border-radius: 11px;
  color: var(--kgf-cyan-soft);
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.2);
}

.kgf-wb__entry-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  flex: 1;
  min-width: 0;
}

.kgf-wb__entry-title {
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-wb__entry-desc {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-wb__entry-go {
  flex-shrink: 0;
  color: var(--kgf-text-faint);
  transition:
    color var(--kgf-dur) var(--kgf-ease),
    transform var(--kgf-dur) var(--kgf-ease);
}

.kgf-wb__entry:hover .kgf-wb__entry-go {
  color: var(--kgf-cyan-soft);
  transform: translateX(3px);
}

@keyframes kgf-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes kgf-wb-flow {
  0% {
    left: 24px;
    opacity: 0;
  }
  10% {
    opacity: 1;
  }
  90% {
    opacity: 1;
  }
  100% {
    left: calc(100% - 24px - 96px);
    opacity: 0;
  }
}

@media (max-width: 1279px) {
  .kgf-wb__pipeline {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .kgf-wb__pipeline::before,
  .kgf-wb__pipeline::after {
    display: none;
  }

  .kgf-wb__split {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 760px) {
  .kgf-wb {
    padding: 24px 16px 40px;
  }

  .kgf-wb__greet {
    font-size: var(--kgf-fs-2xl);
  }

  .kgf-wb__pipeline,
  .kgf-wb__metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-wb {
    animation: none;
  }

  .kgf-wb__pipeline::after {
    display: none;
  }
}
</style>
