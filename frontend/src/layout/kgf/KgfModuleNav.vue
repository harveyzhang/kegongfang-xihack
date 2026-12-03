<template>
  <nav class="kgf-modnav" :class="{ 'kgf-modnav--vertical': vertical }" aria-label="课工坊模块">
    <template v-for="item in KGF_NAV" :key="item.key">
      <router-link
        v-if="item.status === 'ready'"
        :to="item.path"
        class="kgf-modnav__item is-ready"
        :class="{ 'is-active': isActive(item.path) }"
        :aria-current="isActive(item.path) ? 'page' : undefined"
        @click="emit('navigate')"
      >
        <KgfIcon :name="item.icon" :size="17" />
        <span class="kgf-modnav__label">{{ item.label }}</span>
      </router-link>
      <button v-else type="button" class="kgf-modnav__item is-soon" :title="kgfSoonMessage(item.label)" @click="notifySoon(item.label)">
        <KgfIcon :name="item.icon" :size="17" />
        <span class="kgf-modnav__label">{{ item.label }}</span>
        <span class="kgf-modnav__soon">即将上线</span>
      </button>
    </template>
  </nav>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { KGF_NAV, kgfSoonMessage } from '@/kgf/nav';

withDefaults(defineProps<{ vertical?: boolean }>(), { vertical: false });
const emit = defineEmits<{ navigate: [] }>();

const route = useRoute();
const isActive = (path: string) => route.path === path || route.path.startsWith(`${path}/`);

const notifySoon = (label: string) => {
  ElMessage({ message: kgfSoonMessage(label), type: 'info', grouping: true, duration: 2200 });
};
</script>

<style scoped>
.kgf-modnav {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

/* 安全居中：空间不足时从左侧开始排，不会把首项挤出可视区 */
.kgf-modnav:not(.kgf-modnav--vertical) > :first-child {
  margin-left: auto;
}

.kgf-modnav:not(.kgf-modnav--vertical) > :last-child {
  margin-right: auto;
}

.kgf-modnav__item {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 36px;
  padding: 0 12px;
  border: 1px solid transparent;
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  font: inherit;
  font-size: var(--kgf-fs-md);
  white-space: nowrap;
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-modnav__item.is-ready {
  color: var(--kgf-text-secondary);
}

.kgf-modnav__item.is-ready:hover {
  color: var(--kgf-text);
  background: var(--kgf-surface);
}

.kgf-modnav__item.is-active {
  color: var(--kgf-text);
  background: linear-gradient(120deg, rgba(34, 211, 238, 0.16), rgba(139, 92, 246, 0.16));
  border-color: rgba(103, 232, 249, 0.32);
  box-shadow: 0 0 18px -6px rgba(34, 211, 238, 0.55);
}

.kgf-modnav__item.is-active :deep(.kgf-icon) {
  color: var(--kgf-cyan-soft);
}

/* 未就绪：暗色胶囊 */
.kgf-modnav__item.is-soon {
  color: var(--kgf-text-muted);
  background: rgba(148, 163, 184, 0.05);
  border-color: rgba(148, 163, 184, 0.12);
  padding-right: 6px;
}

.kgf-modnav__item.is-soon:hover {
  color: var(--kgf-text-secondary);
  border-color: rgba(148, 163, 184, 0.24);
}

.kgf-modnav__soon {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  background: rgba(139, 92, 246, 0.12);
  border: 1px solid rgba(167, 139, 250, 0.22);
  color: #c4b5fd;
  font-size: var(--kgf-fs-xs);
  line-height: 1;
}

.kgf-modnav__item:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

/* 中等宽度：胶囊文字收成小圆点（悬停有原生提示，点击仍给轻提示） */
@media (max-width: 1799px) {
  .kgf-modnav:not(.kgf-modnav--vertical) .kgf-modnav__soon {
    width: 7px;
    height: 7px;
    padding: 0;
    font-size: 0;
    border: 0;
    background: #a78bfa;
    box-shadow: 0 0 8px rgba(167, 139, 250, 0.9);
  }

  .kgf-modnav:not(.kgf-modnav--vertical) .kgf-modnav__item.is-soon {
    padding-right: 12px;
  }
}

@media (max-width: 1299px) {
  .kgf-modnav:not(.kgf-modnav--vertical) :deep(.kgf-icon) {
    display: none;
  }
}

/* 抽屉里的纵向列表 */
.kgf-modnav--vertical {
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
}

.kgf-modnav--vertical .kgf-modnav__item {
  height: 44px;
  border-radius: var(--kgf-radius-md);
  padding: 0 12px;
}

.kgf-modnav--vertical .kgf-modnav__soon {
  margin-left: auto;
}
</style>
