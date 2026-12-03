<template>
  <section class="kgf-std" aria-label="六大通用标准">
    <p class="kgf-std__caption" aria-hidden="true">六大通用标准</p>
    <ul class="kgf-std__list">
      <li v-for="(item, i) in KGF_STANDARDS" :key="item.key" class="kgf-std__item" :class="{ 'is-violet': i >= 3 }" :style="{ '--i': i }">
        <span class="kgf-std__icon"><KgfIcon :name="item.icon" :size="18" /></span>
        <span class="kgf-std__label">{{ item.title }}</span>
      </li>
    </ul>
  </section>
</template>

<script setup lang="ts">
import KgfIcon from './KgfIcon.vue';
import { KGF_STANDARDS } from './pipeline';
</script>

<style scoped>
.kgf-std__caption {
  margin: 0 0 14px;
  font-size: var(--kgf-fs-xs);
  letter-spacing: 0.24em;
  color: var(--kgf-text-muted);
}

.kgf-std__list {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-std__item {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding: 9px 12px 9px 9px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.05), rgba(255, 255, 255, 0.02));
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    transform var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
  /* backwards：只在延迟期间保持起始态，结束后交还给悬停样式 */
  animation: kgf-std-in 520ms var(--kgf-ease) backwards;
  animation-delay: calc(var(--i) * 70ms + 240ms);
}

.kgf-std__item:hover {
  border-color: rgba(34, 211, 238, 0.4);
  transform: translateY(-2px);
  box-shadow: var(--kgf-glow);
}

.kgf-std__item.is-violet:hover {
  border-color: rgba(167, 139, 250, 0.5);
  box-shadow:
    0 0 0 1px rgba(139, 92, 246, 0.25),
    0 8px 28px -10px rgba(139, 92, 246, 0.45);
}

.kgf-std__icon {
  display: grid;
  place-items: center;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  color: var(--kgf-cyan-soft);
  background: linear-gradient(180deg, #151d36, #0f162b);
  border: 1px solid rgba(103, 232, 249, 0.22);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.06),
    0 6px 18px -8px rgba(34, 211, 238, 0.45);
}

.kgf-std__item.is-violet .kgf-std__icon {
  color: var(--kgf-violet-soft);
  border-color: rgba(167, 139, 250, 0.26);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.06),
    0 6px 18px -8px rgba(139, 92, 246, 0.5);
}

.kgf-std__label {
  font-size: var(--kgf-fs-md);
  line-height: 1.35;
  letter-spacing: 0.02em;
  color: var(--kgf-text);
}

@keyframes kgf-std-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 1100px) {
  .kgf-std__list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .kgf-std__item {
    gap: 8px;
    padding: 8px 10px 8px 8px;
  }

  .kgf-std__icon {
    flex-basis: 30px;
    width: 30px;
    height: 30px;
    border-radius: 9px;
  }

  .kgf-std__label {
    font-size: var(--kgf-fs-sm);
  }
}

@media (max-width: 340px) {
  .kgf-std__list {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-std__item {
    animation: none;
    transition: none;
  }

  .kgf-std__item:hover {
    transform: none;
  }
}
</style>
