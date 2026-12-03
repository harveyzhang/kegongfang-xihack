<template>
  <svg class="kgf-icon" :width="size" :height="size" viewBox="0 0 24 24" :stroke-width="strokeWidth" aria-hidden="true" focusable="false">
    <path v-for="(d, i) in paths" :key="i" :d="d" />
  </svg>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { KGF_ICONS, type KgfIconName } from './icons';

const props = withDefaults(defineProps<{ name: KgfIconName; size?: number | string; strokeWidth?: number }>(), {
  size: 18,
  strokeWidth: 1.75
});

const paths = computed(() => KGF_ICONS[props.name] ?? []);
</script>

<style scoped>
/* 特异度高于全局 `html.dark svg { fill: ... }`，保证线性图标不被填充 */
.kgf-icon {
  display: inline-block;
  flex-shrink: 0;
  vertical-align: middle;
  fill: none;
  stroke: currentColor;
  stroke-linecap: round;
  stroke-linejoin: round;
}
</style>
