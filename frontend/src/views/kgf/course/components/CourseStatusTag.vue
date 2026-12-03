<template>
  <span class="kgf-st" :class="[`kgf-st--${meta.tone}`, { 'is-busy': meta.busy }]">
    <i class="kgf-st__dot" aria-hidden="true" />{{ meta.label }}
  </span>
</template>

<script setup lang="ts">
import { statusMeta } from '@/kgf/course';

const props = defineProps<{ status: string }>();
const meta = computed(() => statusMeta(props.status));
</script>

<style scoped>
.kgf-st {
  --st-rgb: 34, 211, 238;
  --st-text: #67e8f9;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 24px;
  padding: 0 11px 0 9px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(var(--st-rgb), 0.34);
  background: rgba(var(--st-rgb), 0.12);
  color: var(--st-text);
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  line-height: 1;
  white-space: nowrap;
}

.kgf-st--violet {
  --st-rgb: 139, 92, 246;
  --st-text: #c4b5fd;
}

.kgf-st--green {
  --st-rgb: 52, 211, 153;
  --st-text: #6ee7b7;
}

.kgf-st--red {
  --st-rgb: 251, 113, 133;
  --st-text: #fda4af;
}

.kgf-st__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: rgb(var(--st-rgb));
  box-shadow: 0 0 8px rgba(var(--st-rgb), 0.9);
}

.kgf-st.is-busy .kgf-st__dot {
  animation: kgf-st-pulse 1.4s var(--kgf-ease-in-out) infinite;
}

@keyframes kgf-st-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(0.7);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-st.is-busy .kgf-st__dot {
    animation: none;
  }
}
</style>
