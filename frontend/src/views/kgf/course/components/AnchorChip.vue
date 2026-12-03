<template>
  <el-tooltip placement="top" effect="dark" :show-after="50" :enterable="false" popper-class="kgf-anchor-tip" :disabled="false">
    <template #content>
      <div class="kgf-anchor-tip__body">
        <span class="kgf-anchor-tip__head">{{ no }} · 资料原文</span>
        <p v-if="text" class="kgf-anchor-tip__text">{{ text }}</p>
        <p v-else class="kgf-anchor-tip__text is-missing">资料中没有这一段，出处无法核对</p>
      </div>
    </template>
    <button type="button" class="kgf-anchor" :class="{ 'is-missing': !text }" :aria-label="`出处 ${no}，点击在原文中定位`" @click="emit('pick', no)">{{ no }}</button>
  </el-tooltip>
</template>

<script setup lang="ts">
defineProps<{ no: string; text?: string }>();
const emit = defineEmits<{ pick: [no: string] }>();
</script>

<style scoped>
.kgf-anchor {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border: 1px solid rgba(103, 232, 249, 0.3);
  border-radius: var(--kgf-radius-pill);
  background: rgba(34, 211, 238, 0.08);
  color: var(--kgf-cyan-soft);
  font: inherit;
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  line-height: 1;
  cursor: pointer;
  transition:
    background-color var(--kgf-dur-fast) var(--kgf-ease),
    border-color var(--kgf-dur-fast) var(--kgf-ease);
}

.kgf-anchor:hover,
.kgf-anchor:focus-visible {
  outline: none;
  border-color: rgba(103, 232, 249, 0.7);
  background: rgba(34, 211, 238, 0.18);
}

.kgf-anchor.is-missing {
  border-color: rgba(251, 191, 36, 0.4);
  background: rgba(251, 191, 36, 0.1);
  color: #fcd34d;
}
</style>

<style>
.el-popper.kgf-anchor-tip {
  max-width: 380px;
  padding: 12px 14px;
  background: var(--kgf-surface-elevated);
  border: 1px solid rgba(103, 232, 249, 0.3);
  box-shadow: var(--kgf-shadow-pop);
}

.el-popper.kgf-anchor-tip .el-popper__arrow::before {
  background: var(--kgf-surface-elevated);
  border-color: rgba(103, 232, 249, 0.3);
}

.kgf-anchor-tip__head {
  display: block;
  margin-bottom: 6px;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--kgf-cyan-soft);
}

.kgf-anchor-tip__text {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.75;
  color: var(--kgf-text);
  white-space: pre-wrap;
  word-break: break-word;
}

.kgf-anchor-tip__text.is-missing {
  color: #fcd34d;
}
</style>
