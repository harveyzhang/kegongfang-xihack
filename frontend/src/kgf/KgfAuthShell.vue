<template>
  <div class="kgf-auth">
    <KgfSpaceBackdrop horizon />

    <header class="kgf-auth__top">
      <router-link to="/" class="kgf-auth__brand" aria-label="返回课工坊首页">
        <img :src="logoUrl" alt="" class="kgf-auth__mark" width="36" height="36" />
        <span class="kgf-auth__name">课工坊</span>
        <span class="kgf-auth__tag">AI 课程工场</span>
      </router-link>
    </header>

    <main class="kgf-auth__main">
      <section class="kgf-auth__story">
        <KgfPositioning size="md" />
        <KgfStandards class="kgf-auth__std" />
      </section>

      <section class="kgf-auth__panel">
        <slot />
      </section>
    </main>

    <footer class="kgf-auth__footer">© 2026 课工坊</footer>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import KgfPositioning from './KgfPositioning.vue';
import KgfSpaceBackdrop from './KgfSpaceBackdrop.vue';
import KgfStandards from './KgfStandards.vue';
</script>

<style scoped>
.kgf-auth {
  position: relative;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  color: var(--kgf-text);
  font-family: var(--kgf-font);
  background: var(--kgf-bg);
  overflow-x: hidden;
}

.kgf-auth__top,
.kgf-auth__main,
.kgf-auth__footer {
  position: relative;
  z-index: 1;
}

.kgf-auth__top {
  padding: 28px 40px 0;
}

.kgf-auth__brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  border-radius: var(--kgf-radius-md);
}

.kgf-auth__brand:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-auth__mark {
  display: block;
  filter: drop-shadow(0 4px 14px rgba(34, 211, 238, 0.35));
}

.kgf-auth__name {
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--kgf-text);
}

.kgf-auth__tag {
  padding-left: 10px;
  margin-left: 2px;
  border-left: 1px solid var(--kgf-border-strong);
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
  letter-spacing: 0.08em;
}

.kgf-auth__main {
  flex: 1;
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding: 40px 40px 24px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 420px;
  align-items: center;
  gap: 72px;
}

.kgf-auth__std {
  margin-top: 36px;
}

.kgf-auth__panel {
  display: flex;
  justify-content: center;
}

.kgf-auth__footer {
  padding: 16px 24px 24px;
  text-align: center;
  font-size: var(--kgf-fs-xs);
  letter-spacing: 0.12em;
  color: var(--kgf-text-muted);
}

@media (max-width: 1100px) {
  .kgf-auth__main {
    grid-template-columns: minmax(0, 1fr) 400px;
    gap: 48px;
  }
}

@media (max-width: 900px) {
  .kgf-auth__top {
    padding: 20px 20px 0;
  }

  .kgf-auth__main {
    grid-template-columns: minmax(0, 1fr);
    gap: 28px;
    padding: 24px 20px 8px;
    align-items: start;
  }

  .kgf-auth__std {
    margin-top: 22px;
  }

  .kgf-auth__panel {
    display: block;
  }
}

@media (max-width: 420px) {
  .kgf-auth__tag {
    display: none;
  }
}
</style>

<style lang="scss">
// 登录 / 注册共用的玻璃表单卡片（非 scoped：login.vue、register.vue 的表单使用这些类名）
.kgf-auth-card {
  position: relative;
  width: 100%;
  max-width: 420px;
  padding: 32px 32px 28px;
  border-radius: var(--kgf-radius-xl);
  --el-component-size-large: 44px;
  --el-input-bg-color: rgba(255, 255, 255, 0.035);
  --el-input-border-color: var(--kgf-border-strong);
  --el-input-hover-border-color: rgba(148, 163, 184, 0.42);
  --el-input-text-color: var(--kgf-text);
  --el-input-placeholder-color: var(--el-text-color-placeholder);
  --el-input-border-radius: var(--kgf-radius-md);

  .el-form-item {
    margin-bottom: 20px;
  }

  .el-input__wrapper,
  .el-select__wrapper {
    border-radius: var(--kgf-radius-md);
    background-color: rgba(255, 255, 255, 0.035);
  }

  .el-select__wrapper {
    min-height: 44px;
    box-shadow: 0 0 0 1px var(--kgf-border-strong) inset;
  }

  .el-input__prefix-inner > :last-child {
    margin-right: 10px;
  }

  .el-checkbox__label {
    color: var(--kgf-text-secondary);
  }
}

.kgf-auth-card__head {
  margin-bottom: 26px;
}

.kgf-auth-card__title {
  margin: 0;
  font-size: var(--kgf-fs-2xl);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text);
}

.kgf-auth-card__sub {
  margin: 8px 0 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
}

.kgf-auth-card__icon {
  color: var(--kgf-text-muted);
}

.kgf-auth-card__captcha {
  display: flex;
  gap: 10px;
  width: 100%;

  .el-input {
    flex: 1;
  }
}

.kgf-auth-card__code {
  flex: 0 0 128px;
  height: 44px;
  padding: 0;
  border: 1px solid var(--kgf-border-strong);
  border-radius: var(--kgf-radius-md);
  overflow: hidden;
  background: rgba(255, 255, 255, 0.9);
  cursor: pointer;

  img {
    display: block;
    width: 100%;
    height: 100%;
    object-fit: cover;
  }

  &:focus-visible {
    outline: none;
    box-shadow: var(--kgf-focus-ring);
  }
}

.kgf-auth-card__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: -4px 0 22px;
}

.kgf-auth-card__link {
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-cyan-soft) !important;
  transition: color var(--kgf-dur-fast) var(--kgf-ease);

  &:hover {
    color: #a5f3fc !important;
  }
}

.el-button.kgf-auth-card__submit {
  width: 100%;
  height: 46px;
  font-size: var(--kgf-fs-lg);
  border-radius: var(--kgf-radius-md);
}

@media (max-width: 900px) {
  .kgf-auth-card {
    max-width: none;
    padding: 24px 20px 22px;
  }

  .kgf-auth-card__head {
    margin-bottom: 20px;
  }

  .kgf-auth-card__title {
    font-size: var(--kgf-fs-xl);
  }
}
</style>
