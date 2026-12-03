<template>
  <section class="kgf-pg kgf-glass" :class="{ 'is-failed': failed, 'is-busy': busy }" aria-live="polite">
    <header class="kgf-pg__head">
      <div>
        <h2 class="kgf-pg__title">{{ title }}</h2>
        <p class="kgf-pg__sub">{{ subtitle }}</p>
      </div>
      <slot name="aside" />
    </header>

    <ol class="kgf-pg__steps">
      <li
        v-for="(def, i) in defs"
        :key="def.key"
        class="kgf-pg__step"
        :class="{
          'is-done': state(i) === 'done',
          'is-active': state(i) === 'active',
          'is-failed': state(i) === 'failed',
          'is-lit': i <= activeIdx,
          'is-flow': busy && i === activeIdx + 1
        }"
        :aria-current="state(i) === 'active' ? 'step' : undefined"
      >
        <span class="kgf-pg__node">
          <KgfIcon :name="state(i) === 'done' && def.key !== 'review' && def.key !== 'done' ? 'check' : def.icon" :size="20" />
          <i v-if="state(i) === 'active' && busy" class="kgf-pg__spin" aria-hidden="true" />
        </span>
        <span class="kgf-pg__text">
          <span class="kgf-pg__label">{{ def.label }}</span>
          <span class="kgf-pg__hint">{{ def.hint }}</span>
        </span>
      </li>
    </ol>

    <div v-if="failed" class="kgf-pg__error" role="alert">
      <KgfIcon name="alert" :size="18" />
      <div>
        <p class="kgf-pg__error-title">{{ failedTitle }}</p>
        <p class="kgf-pg__error-msg">{{ errorMsg || '处理过程中出现问题，请稍后重试。' }}</p>
      </div>
    </div>
    <template v-else>
      <div v-if="fraction" class="kgf-pg__bar" role="progressbar" :aria-valuenow="fraction.done" aria-valuemin="0" :aria-valuemax="fraction.total">
        <div class="kgf-pg__bar-track">
          <i class="kgf-pg__bar-fill" :style="{ width: `${Math.min(100, (fraction.done / fraction.total) * 100)}%` }" />
        </div>
        <span class="kgf-pg__bar-num">{{ fraction.done }} / {{ fraction.total }}</span>
      </div>
      <p v-if="busy" class="kgf-pg__doing"><i class="kgf-pg__doing-dot" aria-hidden="true" />{{ doing }}</p>
    </template>

    <footer v-if="$slots.footer" class="kgf-pg__foot"><slot name="footer" /></footer>
  </section>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { GENERATE_STEPS, PUBLISH_STEPS, matchStepIndex, parseStepFraction } from '@/kgf/course';

const props = withDefaults(
  defineProps<{
    mode: 'generate' | 'publish';
    status: string;
    step: string;
    errorMsg?: string;
    /** 发布阶段已合成 / 应合成的语音数量（来自媒体列表） */
    mediaDone?: number;
    mediaTotal?: number;
    /** 发布阶段已完成自检的语音数量 */
    checkDone?: number;
  }>(),
  { errorMsg: '', mediaDone: undefined, mediaTotal: undefined, checkDone: undefined }
);

const defs = computed(() => (props.mode === 'publish' ? PUBLISH_STEPS : GENERATE_STEPS));
const failed = computed(() => props.status === 'failed');
const busy = computed(() => props.status === 'generating' || props.status === 'publishing');
const finished = computed(() => (props.mode === 'publish' ? props.status === 'published' : props.status === 'review'));

/** 当前所在步；全部完成时等于步骤总数 */
const activeIdx = computed(() => {
  if (finished.value) return defs.value.length;
  const idx = matchStepIndex(defs.value, props.step);
  return idx >= 0 ? idx : 0;
});

const state = (i: number): 'done' | 'active' | 'failed' | 'pending' => {
  if (i < activeIdx.value) return 'done';
  if (i === activeIdx.value) return failed.value ? 'failed' : 'active';
  return 'pending';
};

const activeDef = computed(() => defs.value[Math.min(activeIdx.value, defs.value.length - 1)]);
const doing = computed(() => activeDef.value.doing);

const fraction = computed(() => {
  if (!busy.value || props.mode !== 'publish') return null;
  const fromStep = parseStepFraction(props.step);
  if (fromStep) return fromStep;
  if (activeDef.value.key === 'speech' && props.mediaTotal && props.mediaTotal > 0) return { done: props.mediaDone ?? 0, total: props.mediaTotal };
  if (activeDef.value.key === 'check' && props.mediaTotal && props.mediaTotal > 0) return { done: props.checkDone ?? 0, total: props.mediaTotal };
  return null;
});

const title = computed(() => {
  if (failed.value) return props.mode === 'publish' ? '发布没有完成' : '生成没有完成';
  if (finished.value) return props.mode === 'publish' ? '已发布' : '生成完成';
  return props.mode === 'publish' ? '正在发布' : '正在生成课程';
});
const subtitle = computed(() => {
  if (failed.value) return '可以修改资料后重新生成';
  if (finished.value) return '全部步骤已完成';
  return '你可以离开本页，进度会保留；回来时自动继续刷新。';
});
const failedTitle = computed(() => `${activeDef.value.label}环节出错`);
</script>

<style scoped>
.kgf-pg {
  padding: 24px 28px 26px;
}

.kgf-pg__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 26px;
}

.kgf-pg__title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text);
}

.kgf-pg__sub {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.kgf-pg__steps {
  display: grid;
  grid-template-columns: repeat(v-bind('defs.length'), minmax(0, 1fr));
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-pg__step {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  text-align: center;
  min-width: 0;
}

/* 横向连线：连接上一节点与本节点（亮起 = 上一步已完成） */
.kgf-pg__step:not(:first-child)::before {
  content: '';
  position: absolute;
  top: 21px;
  left: calc(-50% + 30px);
  right: calc(50% + 30px);
  height: 2px;
  border-radius: 2px;
  background: rgba(148, 163, 184, 0.18);
}

.kgf-pg__step.is-lit:not(:first-child)::before {
  background: var(--kgf-grad);
  box-shadow: 0 0 10px -2px rgba(34, 211, 238, 0.7);
}

.kgf-pg__step.is-flow::before {
  background: linear-gradient(90deg, rgba(34, 211, 238, 0.05), rgba(103, 232, 249, 0.9), rgba(34, 211, 238, 0.05));
  background-size: 200% 100%;
  animation: kgf-pg-flow 1.8s linear infinite;
}

.kgf-pg__node {
  position: relative;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border-radius: 12px;
  color: var(--kgf-text-faint);
  background: linear-gradient(180deg, #131b33, #0e1528);
  border: 1px solid rgba(148, 163, 184, 0.2);
  transition:
    color var(--kgf-dur) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-pg__step.is-done .kgf-pg__node {
  color: var(--kgf-cyan-soft);
  border-color: rgba(103, 232, 249, 0.34);
  background: linear-gradient(180deg, #172142, #10172b);
}

.kgf-pg__step.is-active .kgf-pg__node {
  color: var(--kgf-cyan-soft);
  border-color: rgba(103, 232, 249, 0.7);
  background: linear-gradient(180deg, #19264a, #10172b);
  box-shadow:
    0 0 0 4px rgba(34, 211, 238, 0.1),
    0 8px 24px -8px rgba(34, 211, 238, 0.7);
}

.kgf-pg__step.is-failed .kgf-pg__node {
  color: var(--kgf-danger);
  border-color: rgba(251, 113, 133, 0.6);
  box-shadow: 0 0 0 4px rgba(251, 113, 133, 0.1);
}

.kgf-pg__spin {
  position: absolute;
  inset: -5px;
  border-radius: 16px;
  border: 2px solid transparent;
  border-top-color: var(--kgf-cyan);
  border-right-color: rgba(139, 92, 246, 0.8);
  animation: kgf-pg-spin 1.1s linear infinite;
}

.kgf-pg__text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.kgf-pg__label {
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text-muted);
}

.kgf-pg__hint {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-pg__step.is-done .kgf-pg__label,
.kgf-pg__step.is-active .kgf-pg__label {
  color: var(--kgf-text);
}

.kgf-pg__step.is-failed .kgf-pg__label {
  color: #fda4af;
}

.kgf-pg__doing {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin: 26px 0 0;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text-secondary);
}

.kgf-pg__doing-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--kgf-cyan);
  box-shadow: 0 0 12px rgba(34, 211, 238, 0.9);
  animation: kgf-pg-pulse 1.4s var(--kgf-ease-in-out) infinite;
}

.kgf-pg__bar {
  display: flex;
  align-items: center;
  gap: 14px;
  max-width: 460px;
  margin: 26px auto 0;
}

.kgf-pg__bar-track {
  flex: 1;
  height: 6px;
  border-radius: 6px;
  background: rgba(148, 163, 184, 0.16);
  overflow: hidden;
}

.kgf-pg__bar-fill {
  display: block;
  height: 100%;
  border-radius: 6px;
  background: var(--kgf-grad);
  box-shadow: 0 0 12px rgba(34, 211, 238, 0.6);
  transition: width var(--kgf-dur-slow) var(--kgf-ease);
}

.kgf-pg__bar-num {
  min-width: 48px;
  text-align: right;
  font-size: var(--kgf-fs-sm);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-secondary);
}

.kgf-pg__error {
  display: flex;
  gap: 12px;
  margin-top: 28px;
  padding: 14px 16px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid rgba(251, 113, 133, 0.32);
  background: rgba(251, 113, 133, 0.08);
  color: #fda4af;
}

.kgf-pg__error :deep(.kgf-icon) {
  margin-top: 2px;
}

.kgf-pg__error-title {
  margin: 0;
  font-size: var(--kgf-fs-md);
  font-weight: 600;
}

.kgf-pg__error-msg {
  margin: 4px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.6;
  color: var(--kgf-text-secondary);
  word-break: break-word;
}

.kgf-pg__foot {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  justify-content: center;
  margin-top: 26px;
}

.kgf-pg__foot :deep(.el-button span) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

@keyframes kgf-pg-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-pg-flow {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}

@keyframes kgf-pg-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.4;
    transform: scale(0.7);
  }
}

/* 窄屏：纵向列表 */
@media (max-width: 720px) {
  .kgf-pg {
    padding: 20px 18px 22px;
  }

  .kgf-pg__steps {
    grid-template-columns: minmax(0, 1fr);
    gap: 18px;
  }

  .kgf-pg__step {
    flex-direction: row;
    align-items: center;
    gap: 14px;
    text-align: left;
  }

  .kgf-pg__step:not(:first-child)::before {
    display: none;
  }

  .kgf-pg__step:not(:last-child)::after {
    content: '';
    position: absolute;
    left: 21px;
    top: 48px;
    bottom: -16px;
    width: 2px;
    border-radius: 2px;
    background: rgba(148, 163, 184, 0.18);
  }

  .kgf-pg__step.is-done:not(:last-child)::after {
    background: var(--kgf-grad);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-pg__spin,
  .kgf-pg__doing-dot,
  .kgf-pg__step.is-flow::before {
    animation: none;
  }
}
</style>
