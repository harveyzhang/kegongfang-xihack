<template>
  <el-popover
    v-if="groups.length"
    v-model:visible="open"
    trigger="click"
    placement="bottom-end"
    :width="panelWidth"
    :offset="10"
    :show-arrow="false"
    popper-class="kgf-platform-popper"
  >
    <template #reference>
      <button type="button" class="kgf-platform-trigger" :class="{ 'is-active': active, 'is-open': open }" :aria-expanded="open" aria-haspopup="true">
        <KgfIcon name="settings" :size="18" />
        <span class="kgf-platform-trigger__text">平台设置</span>
        <KgfIcon name="chevronDown" :size="14" class="kgf-platform-trigger__chev" />
      </button>
    </template>
    <div class="kgf-platform">
      <div class="kgf-platform__head">
        <span class="kgf-platform__title">平台设置</span>
        <span class="kgf-platform__sub">账号、角色与租户</span>
      </div>
      <div class="kgf-platform__groups" :style="{ gridTemplateColumns: `repeat(${groups.length}, minmax(0, 1fr))` }">
        <section v-for="group in groups" :key="group.key" class="kgf-platform__group">
          <h4 class="kgf-platform__group-title">{{ group.title }}</h4>
          <a
            v-for="link in group.links"
            :key="link.key"
            :href="hrefOf(link)"
            class="kgf-platform__link"
            :class="{ 'is-current': isCurrent(link) }"
            @click.prevent="go(link)"
          >
            <svg-icon v-if="link.icon" :icon-class="link.icon" class="kgf-platform__link-icon" />
            <span>{{ link.title }}</span>
          </a>
        </section>
      </div>
    </div>
  </el-popover>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { buildPlatformGroups, isPlatformPath, type KgfPlatformLink } from '@/kgf/nav';
import { usePermissionStore } from '@/store/modules/permission';

const emit = defineEmits<{ navigate: [] }>();

const route = useRoute();
const router = useRouter();
const permissionStore = usePermissionStore();
const open = ref(false);

const groups = computed(() => buildPlatformGroups(permissionStore.getSidebarRoutes()));
const panelWidth = computed(() => Math.max(260, groups.value.length * 210 + 24));
const active = computed(() => isPlatformPath(route.path));

const hrefOf = (link: KgfPlatformLink) => (link.external ? link.path : router.resolve({ path: link.path, query: link.query }).href);
const isCurrent = (link: KgfPlatformLink) => !link.external && route.path === link.path;

const go = (link: KgfPlatformLink) => {
  open.value = false;
  emit('navigate');
  if (link.external) {
    window.open(link.path, '_blank', 'noopener');
    return;
  }
  router.push({ path: link.path, query: link.query });
};

defineExpose({ groups });
</script>

<style scoped>
.kgf-platform-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 12px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid var(--kgf-border);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  white-space: nowrap;
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-platform-trigger:hover,
.kgf-platform-trigger.is-open {
  color: var(--kgf-text);
  border-color: var(--kgf-border-strong);
  background: var(--kgf-surface-strong);
}

.kgf-platform-trigger.is-active {
  color: var(--kgf-text);
  border-color: rgba(103, 232, 249, 0.4);
  box-shadow: 0 0 16px -6px rgba(34, 211, 238, 0.6);
}

.kgf-platform-trigger:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-platform-trigger__chev {
  transition: transform var(--kgf-dur) var(--kgf-ease);
}

.kgf-platform-trigger.is-open .kgf-platform-trigger__chev {
  transform: rotate(180deg);
}

@media (max-width: 1439px) {
  .kgf-platform-trigger__text {
    display: none;
  }
}
</style>

<style>
/* 下拉面板挂在 body 上，样式不能 scoped */
.el-popper.kgf-platform-popper {
  padding: 0;
  border-radius: var(--kgf-radius-lg);
  overflow: hidden;
}

.kgf-platform {
  padding: 14px 12px 12px;
  color: var(--kgf-text);
}

.kgf-platform__head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 0 8px 12px;
  margin-bottom: 8px;
  border-bottom: 1px solid var(--kgf-border);
}

.kgf-platform__title {
  font-size: var(--kgf-fs-md);
  font-weight: 600;
}

.kgf-platform__sub {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-platform__groups {
  display: grid;
  gap: 8px;
}

.kgf-platform__group-title {
  margin: 6px 8px 6px;
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  letter-spacing: 0.12em;
  color: var(--kgf-text-muted);
}

.kgf-platform__link {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 38px;
  padding: 0 10px;
  border-radius: var(--kgf-radius-md);
  color: var(--kgf-text-secondary) !important;
  font-size: var(--kgf-fs-md);
  transition:
    background-color var(--kgf-dur-fast) var(--kgf-ease),
    color var(--kgf-dur-fast) var(--kgf-ease);
}

.kgf-platform__link:hover,
.kgf-platform__link:focus-visible {
  outline: none;
  color: var(--kgf-text) !important;
  background: rgba(34, 211, 238, 0.08);
}

.kgf-platform__link.is-current {
  color: var(--kgf-cyan-soft) !important;
  background: rgba(34, 211, 238, 0.1);
}

html.dark .kgf-platform__link .kgf-platform__link-icon {
  fill: currentColor;
  opacity: 0.85;
}
</style>
