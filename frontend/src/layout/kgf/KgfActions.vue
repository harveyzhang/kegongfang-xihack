<template>
  <div class="kgf-actions">
    <!-- 租户切换：沿用上游逻辑，仅平台管理员（userId 1）且开启多租户时可见 -->
    <el-select
      v-if="isPlatformAdmin && tenantEnabled"
      v-model="companyName"
      class="kgf-actions__tenant"
      clearable
      filterable
      reserve-keyword
      placeholder="切换租户"
      @change="dynamicTenantEvent"
      @clear="dynamicClearEvent"
    >
      <el-option v-for="item in tenantList" :key="item.tenantId" :label="item.companyName" :value="item.tenantId"> </el-option>
      <template #prefix><KgfIcon name="building" :size="16" /></template>
    </el-select>

    <!-- 消息 -->
    <el-popover trigger="click" placement="bottom-end" :width="320" :offset="10" :show-arrow="false" popper-class="kgf-notice-popper">
      <template #reference>
        <button type="button" class="kgf-actions__icon" :aria-label="unread > 0 ? `消息，${unread} 条未读` : '消息'">
          <KgfIcon name="bell" :size="19" />
          <span v-if="unread > 0" class="kgf-actions__badge">{{ unread > 99 ? '99+' : unread }}</span>
        </button>
      </template>
      <div class="kgf-notice">
        <div class="kgf-notice__head">
          <span>消息</span>
          <button v-if="notices.length" type="button" class="kgf-notice__readall" @click="noticeStore.readAll()">全部已读</button>
        </div>
        <ul v-if="notices.length" class="kgf-notice__list">
          <li v-for="(item, index) in notices" :key="index" class="kgf-notice__item" :class="{ 'is-unread': !item.read }" @click="item.read = true">
            <span class="kgf-notice__dot" />
            <div class="kgf-notice__body">
              <p class="kgf-notice__msg">{{ item.message }}</p>
              <time class="kgf-notice__time">{{ item.time }}</time>
            </div>
          </li>
        </ul>
        <div v-else class="kgf-notice__empty">
          <KgfIcon name="bell" :size="22" />
          <span>暂无消息</span>
        </div>
      </div>
    </el-popover>

    <!-- 用户菜单 -->
    <el-dropdown trigger="click" placement="bottom-end" popper-class="kgf-user-popper" @command="handleCommand">
      <button type="button" class="kgf-actions__user" aria-label="账号菜单">
        <img :src="userStore.avatar" alt="" class="kgf-actions__avatar" />
        <KgfIcon name="chevronDown" :size="14" />
      </button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item v-if="!dynamic" command="profile">
            <KgfIcon name="user" :size="16" class="kgf-actions__menu-icon" />个人中心
          </el-dropdown-item>
          <el-dropdown-item :divided="!dynamic" command="logout">
            <KgfIcon name="logout" :size="16" class="kgf-actions__menu-icon" />退出登录
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { useUserStore } from '@/store/modules/user';
import { useNoticeStore } from '@/store/modules/notice';
import { getTenantList } from '@/api/login';
import { dynamicClear, dynamicTenant } from '@/api/system/tenant';
import { TenantVO } from '@/api/types';
import { ElMessageBoxOptions } from 'element-plus/es/components/message-box/src/message-box.type';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const router = useRouter();
const userStore = useUserStore();
const noticeStore = useNoticeStore();

const isPlatformAdmin = computed(() => String(userStore.userId) === '1');
const companyName = ref(undefined);
const tenantList = ref<TenantVO[]>([]);
// 是否切换了租户
const dynamic = ref(false);
// 租户开关
const tenantEnabled = ref(true);

const notices = computed(() => noticeStore.state.notices);
const unread = computed(() => notices.value.filter((item) => !item.read).length);

// 动态切换（与上游 Navbar 一致）
const dynamicTenantEvent = async (tenantId: string) => {
  if (companyName.value != null && companyName.value !== '') {
    await dynamicTenant(tenantId);
    dynamic.value = true;
    await proxy?.$router.push('/index');
    await proxy?.$tab.closeAllPage();
    await proxy?.$tab.refreshPage();
  }
};

const dynamicClearEvent = async () => {
  await dynamicClear();
  dynamic.value = false;
  await proxy?.$router.push('/index');
  await proxy?.$tab.closeAllPage();
  await proxy?.$tab.refreshPage();
};

/** 租户列表 */
const initTenantList = async () => {
  const { data } = await getTenantList(true);
  tenantEnabled.value = data.tenantEnabled === undefined ? true : data.tenantEnabled;
  if (tenantEnabled.value) {
    tenantList.value = data.voList;
  }
};

const logout = async () => {
  try {
    await ElMessageBox.confirm('确定退出课工坊吗？', '退出登录', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    } as ElMessageBoxOptions);
  } catch {
    // 点「取消」或关闭弹窗：不退出，也不留下未捕获的 Promise 拒绝
    return;
  }
  await userStore.logout();
  // 退出后回到课工坊首页（免登录）
  await router.replace('/');
  proxy?.$tab.closeAllPage();
};

const handleCommand = (command: string) => {
  if (command === 'profile') {
    router.push('/user/profile');
  } else if (command === 'logout') {
    logout();
  }
};

onMounted(() => {
  initTenantList();
});
</script>

<style scoped>
.kgf-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.kgf-actions__tenant {
  width: 176px;
}

.kgf-actions__tenant :deep(.el-select__wrapper) {
  min-height: 36px;
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-surface);
  box-shadow: 0 0 0 1px var(--kgf-border) inset;
}

.kgf-actions__tenant :deep(.el-select__prefix) {
  color: var(--kgf-text-muted);
}

.kgf-actions__icon,
.kgf-actions__user {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 36px;
  border: 1px solid transparent;
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  color: var(--kgf-text-secondary);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-actions__icon {
  width: 36px;
}

.kgf-actions__user {
  gap: 4px;
  padding: 0 6px 0 3px;
}

.kgf-actions__icon:hover,
.kgf-actions__user:hover {
  color: var(--kgf-text);
  background: var(--kgf-surface-strong);
  border-color: var(--kgf-border);
}

.kgf-actions__icon:focus-visible,
.kgf-actions__user:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-actions__badge {
  position: absolute;
  top: 3px;
  right: 1px;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: var(--kgf-radius-pill);
  background: var(--kgf-danger);
  color: #1a0710;
  font-size: 11px;
  font-weight: 600;
  line-height: 16px;
  text-align: center;
}

.kgf-actions__avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  object-fit: cover;
  box-shadow: 0 0 0 1px rgba(103, 232, 249, 0.35);
}

.kgf-actions__menu-icon {
  margin-right: 8px;
}

@media (max-width: 1279px) {
  .kgf-actions__tenant {
    width: 140px;
  }
}

@media (max-width: 760px) {
  .kgf-actions__tenant {
    display: none;
  }
}
</style>

<style>
/* 弹层挂在 body 上 */
.el-popper.kgf-notice-popper {
  padding: 0;
  border-radius: var(--kgf-radius-lg);
  overflow: hidden;
}

.kgf-notice__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  border-bottom: 1px solid var(--kgf-border);
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-notice__readall {
  border: 0;
  background: none;
  padding: 0;
  font: inherit;
  font-size: var(--kgf-fs-sm);
  font-weight: 400;
  color: var(--kgf-cyan-soft);
  cursor: pointer;
}

.kgf-notice__list {
  max-height: 320px;
  margin: 0;
  padding: 6px;
  overflow-y: auto;
  list-style: none;
}

.kgf-notice__item {
  display: flex;
  gap: 10px;
  padding: 10px;
  border-radius: var(--kgf-radius-md);
  cursor: pointer;
}

.kgf-notice__item:hover {
  background: rgba(148, 163, 184, 0.08);
}

.kgf-notice__dot {
  flex: 0 0 6px;
  height: 6px;
  margin-top: 7px;
  border-radius: 50%;
  background: transparent;
}

.kgf-notice__item.is-unread .kgf-notice__dot {
  background: var(--kgf-cyan);
  box-shadow: 0 0 8px var(--kgf-cyan);
}

.kgf-notice__msg {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.5;
  color: var(--kgf-text-secondary);
  word-break: break-word;
}

.kgf-notice__item.is-unread .kgf-notice__msg {
  color: var(--kgf-text);
}

.kgf-notice__time {
  display: block;
  margin-top: 4px;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-notice__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 32px 16px;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.el-popper.kgf-user-popper .el-dropdown-menu__item {
  min-width: 140px;
  padding: 8px 16px;
  font-size: var(--kgf-fs-md);
}
</style>
