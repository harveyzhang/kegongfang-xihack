<template>
  <div class="kgf-ring" :class="{ 'is-pass': state === 'pass', 'is-fail': state === 'fail' }">
    <div class="kgf-ring__chart">
      <svg viewBox="0 0 120 120" width="88" height="88" aria-hidden="true" focusable="false">
        <defs>
          <linearGradient :id="gradId" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" :stop-color="state === 'fail' ? '#fbbf24' : '#34d399'" />
            <stop offset="100%" :stop-color="state === 'fail' ? '#fb7185' : '#22d3ee'" />
          </linearGradient>
        </defs>
        <circle class="kgf-ring__track" cx="60" cy="60" r="50" fill="none" stroke-width="9" />
        <circle
          v-if="value !== null"
          class="kgf-ring__bar"
          cx="60"
          cy="60"
          r="50"
          fill="none"
          stroke-width="9"
          stroke-linecap="round"
          :stroke="`url(#${gradId})`"
          :stroke-dasharray="C"
          :stroke-dashoffset="offset"
          transform="rotate(-90 60 60)"
        />
        <!-- 达标线 -->
        <line class="kgf-ring__tick" x1="60" y1="3" x2="60" y2="15" :transform="`rotate(${threshold * 3.6} 60 60)`" stroke-width="2" stroke-linecap="round" />
      </svg>
      <div class="kgf-ring__num">
        <template v-if="value !== null"
          ><b>{{ Math.round(value) }}</b
          ><small>%</small></template
        >
        <b v-else class="is-empty">—</b>
      </div>
    </div>
    <p class="kgf-ring__label">{{ label }}</p>
    <span class="kgf-ring__state">{{ state === 'pass' ? '达标' : state === 'fail' ? '未达标' : '待接入' }}</span>
  </div>
</template>

<script setup lang="ts">
import { useId } from 'vue';

const props = withDefaults(defineProps<{ value: number | null; label: string; threshold?: number }>(), { threshold: 90 });

const C = 2 * Math.PI * 50;
const gradId = `kgf-ring-${useId()}`;
const shown = ref(false);

const state = computed<'pass' | 'fail' | 'none'>(() => (props.value === null ? 'none' : props.value >= props.threshold ? 'pass' : 'fail'));
const offset = computed(() => (shown.value ? C * (1 - Math.min(100, Math.max(0, props.value ?? 0)) / 100) : C));

onMounted(() => requestAnimationFrame(() => (shown.value = true)));
</script>

<style scoped>
.kgf-ring {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.kgf-ring__chart {
  position: relative;
  width: 88px;
  height: 88px;
}

.kgf-ring__chart svg {
  display: block;
  overflow: visible;
}

.kgf-ring__track {
  stroke: rgba(148, 163, 184, 0.16);
}

.kgf-ring__bar {
  transition: stroke-dashoffset 900ms var(--kgf-ease);
  filter: drop-shadow(0 0 6px rgba(34, 211, 238, 0.35));
}

.kgf-ring.is-fail .kgf-ring__bar {
  filter: drop-shadow(0 0 6px rgba(251, 113, 133, 0.35));
}

.kgf-ring__tick {
  stroke: rgba(230, 234, 245, 0.55);
}

.kgf-ring__num {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: baseline;
  justify-content: center;
  padding-top: 31px;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text);
}

.kgf-ring__num b {
  font-size: 22px;
  font-weight: 600;
  line-height: 1;
}

.kgf-ring__num b.is-empty {
  font-weight: 500;
  color: var(--kgf-text-secondary);
}

.kgf-ring__num small {
  margin-left: 1px;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.kgf-ring__label {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-secondary);
  text-align: center;
}

.kgf-ring__state {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  background: rgba(148, 163, 184, 0.1);
  color: var(--kgf-text-muted);
  font-size: var(--kgf-fs-xs);
  line-height: 1;
}

.kgf-ring.is-pass .kgf-ring__state {
  background: rgba(52, 211, 153, 0.12);
  color: #6ee7b7;
}

.kgf-ring.is-fail .kgf-ring__state {
  background: rgba(251, 191, 36, 0.12);
  color: #fcd34d;
}

@media (prefers-reduced-motion: reduce) {
  .kgf-ring__bar {
    transition: none;
  }
}
</style>
