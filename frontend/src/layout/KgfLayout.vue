<template>
  <div class="kgf-shell">
    <KgfSpaceBackdrop fixed />

    <header class="kgf-header">
      <div class="kgf-header__inner">
        <router-link to="/index" class="kgf-header__brand" aria-label="课工坊工作台">
          <img :src="logoUrl" alt="" width="30" height="30" class="kgf-header__mark" />
          <span class="kgf-header__name">课工坊</span>
        </router-link>

        <KgfModuleNav class="kgf-header__nav" />

        <div class="kgf-header__actions">
          <KgfPlatformMenu />
          <KgfActions />
          <button type="button" class="kgf-header__burger" aria-label="打开导航" @click="drawerOpen = true">
            <KgfIcon name="menu" :size="20" />
          </button>
        </div>
      </div>
    </header>

    <div v-if="crumbs.length" class="kgf-pagebar">
      <div class="kgf-pagebar__inner">
        <h1 class="kgf-pagebar__title">{{ crumbs[crumbs.length - 1] }}</h1>
        <ol v-if="crumbs.length > 1" class="kgf-pagebar__crumbs" aria-label="位置">
          <li v-for="(crumb, i) in crumbs" :key="i">{{ crumb }}</li>
        </ol>
      </div>
    </div>

    <main class="kgf-main" :class="{ 'kgf-main--workbench': isWorkbench }">
      <app-main />
    </main>

    <!-- 窄屏导航抽屉 -->
    <el-drawer v-model="drawerOpen" direction="rtl" size="300px" :with-header="false" class="kgf-drawer" append-to-body>
      <div class="kgf-drawer__head">
        <img :src="logoUrl" alt="" width="26" height="26" />
        <span>课工坊</span>
        <button type="button" class="kgf-drawer__close" aria-label="关闭导航" @click="drawerOpen = false">
          <KgfIcon name="close" :size="18" />
        </button>
      </div>
      <p class="kgf-drawer__label">模块</p>
      <KgfModuleNav vertical @navigate="drawerOpen = false" />
      <template v-if="platformGroups.length">
        <p class="kgf-drawer__label">平台设置</p>
        <nav class="kgf-drawer__links" aria-label="平台设置">
          <router-link
            v-for="link in platformLinks"
            :key="link.key"
            :to="{ path: link.path, query: link.query }"
            class="kgf-drawer__link"
            @click="drawerOpen = false"
          >
            {{ link.title }}
          </router-link>
        </nav>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import KgfIcon from '@/kgf/KgfIcon.vue';
import KgfSpaceBackdrop from '@/kgf/KgfSpaceBackdrop.vue';
import { buildPlatformGroups, isPlatformPath } from '@/kgf/nav';
import { usePermissionStore } from '@/store/modules/permission';
import AppMain from './components/AppMain.vue';
import KgfModuleNav from './kgf/KgfModuleNav.vue';
import KgfPlatformMenu from './kgf/KgfPlatformMenu.vue';
import KgfActions from './kgf/KgfActions.vue';
import { initWebSocket } from '@/utils/websocket';
import { initSSE } from '@/utils/sse';

const route = useRoute();
const permissionStore = usePermissionStore();
const drawerOpen = ref(false);

const isWorkbench = computed(() => route.path === '/index');
const platformGroups = computed(() => buildPlatformGroups(permissionStore.getSidebarRoutes()));
const platformLinks = computed(() => platformGroups.value.flatMap((group) => group.links.filter((link) => !link.external)));

// 页面标题条：工作台自带欢迎区，不显示；平台设置下的页面前缀「平台设置」
const crumbs = computed<string[]>(() => {
  if (isWorkbench.value) return [];
  const titles = route.matched.map((record) => record.meta?.title).filter((title): title is string => !!title);
  if (!titles.length) return [];
  return isPlatformPath(route.path) ? ['平台设置', ...titles] : titles;
});

watch(
  () => route.fullPath,
  () => {
    drawerOpen.value = false;
  }
);

onMounted(() => {
  const protocol = window.location.protocol === 'https:' ? 'wss://' : 'ws://';
  initWebSocket(protocol + window.location.host + import.meta.env.VITE_APP_BASE_API + '/resource/websocket');
  initSSE(import.meta.env.VITE_APP_BASE_API + '/resource/sse');
});
</script>

<style scoped>
.kgf-shell {
  position: relative;
  min-height: 100%;
  color: var(--kgf-text);
  font-family: var(--kgf-font);
}

.kgf-header,
.kgf-pagebar,
.kgf-main {
  position: relative;
  z-index: 1;
}

/* 顶部玻璃导航栏 */
.kgf-header {
  position: sticky;
  top: 0;
  z-index: 20;
  height: var(--kgf-header-h);
  background: rgba(9, 13, 27, 0.72);
  border-bottom: 1px solid var(--kgf-border);
  backdrop-filter: blur(18px) saturate(150%);
  -webkit-backdrop-filter: blur(18px) saturate(150%);
}

.kgf-header::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 1px;
  background: var(--kgf-grad-line);
  opacity: 0.55;
  pointer-events: none;
}

.kgf-header__inner {
  display: flex;
  align-items: center;
  gap: 20px;
  height: 100%;
  padding: 0 24px;
}

.kgf-header__brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
  border-radius: var(--kgf-radius-md);
}

.kgf-header__brand:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-header__mark {
  display: block;
  filter: drop-shadow(0 3px 10px rgba(34, 211, 238, 0.35));
}

.kgf-header__name {
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--kgf-text);
}

.kgf-header__nav {
  flex: 1;
  overflow-x: auto;
  scrollbar-width: none;
}

.kgf-header__nav::-webkit-scrollbar {
  display: none;
}

.kgf-header__actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
  margin-left: auto;
}

.kgf-header__burger {
  display: none;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  cursor: pointer;
}

/* 页面标题条（平台设置等页面；替代面包屑与标签页） */
.kgf-pagebar__inner {
  display: flex;
  align-items: baseline;
  gap: 14px;
  padding: 22px 32px 6px;
}

.kgf-pagebar__title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text);
}

.kgf-pagebar__crumbs {
  display: flex;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-pagebar__crumbs li + li::before {
  content: '/';
  margin-right: 6px;
  color: var(--kgf-text-faint);
}

/* 内容区：沿用 AppMain（keep-alive + 过渡），去掉上游按旧导航高度计算的最小高度 */
.kgf-main {
  padding: 12px 24px 40px;
}

.kgf-main--workbench {
  padding: 0;
}

.kgf-main :deep(.app-main) {
  min-height: 0;
  overflow: visible;
}

@media (max-width: 1099px) {
  .kgf-header__nav {
    display: none;
  }

  .kgf-header__burger {
    display: inline-flex;
  }
}

@media (max-width: 760px) {
  .kgf-header__inner {
    padding: 0 14px;
    gap: 12px;
  }

  .kgf-header__actions :deep(.kgf-platform-trigger) {
    display: none;
  }

  .kgf-pagebar__inner {
    padding: 18px 16px 4px;
  }

  .kgf-main {
    padding: 8px 8px 32px;
  }
}
</style>

<style>
/* 抽屉挂在 body 上 */
.kgf-drawer.el-drawer {
  background: var(--kgf-surface-elevated);
  border-left: 1px solid var(--kgf-border-strong);
}

.kgf-drawer .el-drawer__body {
  padding: 16px;
}

.kgf-drawer__head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--kgf-text);
}

.kgf-drawer__close {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 1px solid var(--kgf-border);
  border-radius: 50%;
  background: transparent;
  color: var(--kgf-text-secondary);
  cursor: pointer;
}

.kgf-drawer__label {
  margin: 18px 4px 8px;
  font-size: var(--kgf-fs-xs);
  letter-spacing: 0.16em;
  color: var(--kgf-text-muted);
}

.kgf-drawer__links {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.kgf-drawer__link {
  display: flex;
  align-items: center;
  height: 40px;
  padding: 0 12px;
  border-radius: var(--kgf-radius-md);
  color: var(--kgf-text-secondary) !important;
}

.kgf-drawer__link.router-link-active {
  color: var(--kgf-cyan-soft) !important;
  background: rgba(34, 211, 238, 0.08);
}
</style>
