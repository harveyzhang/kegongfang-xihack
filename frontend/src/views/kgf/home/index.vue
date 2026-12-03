<template>
  <div class="kgf-home">
    <KgfSpaceBackdrop fixed />

    <header class="kgf-home__bar">
      <div class="kgf-home__bar-inner">
        <router-link to="/" class="kgf-home__brand" aria-label="课工坊首页">
          <img :src="logoUrl" alt="" class="kgf-home__mark" width="34" height="34" />
          <span class="kgf-home__name">课工坊</span>
          <span class="kgf-home__tag">AI 课程工场</span>
        </router-link>
        <!-- 登录态只看令牌：首页免登录，不拉取用户信息 -->
        <router-link v-if="loggedIn" to="/index" class="kgf-home__bar-btn kgf-home__bar-btn--solid" data-testid="bar-enter">
          进入工作台<KgfIcon name="arrowRight" :size="16" />
        </router-link>
        <router-link v-else to="/login" class="kgf-home__bar-btn" data-testid="bar-login">登录</router-link>
      </div>
    </header>

    <main class="kgf-home__main">
      <section class="kgf-home__hero" aria-label="课工坊简介">
        <div class="kgf-home__left">
          <div class="kgf-home__copy">
            <KgfPositioning size="lg" />
            <div class="kgf-home__cta-row">
              <el-button type="primary" size="large" class="kgf-btn-grad kgf-home__cta" data-testid="cta-enter" @click="enterWorkbench">
                进入工作台<KgfIcon name="arrowRight" :size="18" />
              </el-button>
              <el-button size="large" class="kgf-home__cta" data-testid="cta-demo" :loading="demoLoading" @click="tryDemo">
                <KgfIcon name="presenter" :size="18" />体验数字人课程
              </el-button>
            </div>
            <p class="kgf-home__hint">{{ loggedIn ? '你已登录，可直接进入课程工作区' : '使用租户账号登录，进入你的课程工作区' }}</p>
          </div>
          <KgfStandards class="kgf-home__std" />
        </div>
        <div class="kgf-home__art">
          <HomePresenter />
        </div>
      </section>

      <section class="kgf-home__section" aria-labelledby="kgf-home-audience">
        <div class="kgf-home__head">
          <p class="kgf-home__kicker">适用对象</p>
          <h2 id="kgf-home-audience" class="kgf-home__title">一个平台，服务三类用户</h2>
          <p class="kgf-home__lead">从内容生产到网点落地、渠道分销与结算，各取所需。</p>
        </div>
        <ul class="kgf-home__cards">
          <li v-for="card in AUDIENCES" :key="card.key" class="kgf-home__card kgf-glass kgf-glow-border">
            <span class="kgf-home__card-icon"><KgfIcon :name="card.icon" :size="24" /></span>
            <h3 class="kgf-home__card-title">{{ card.title }}</h3>
            <p class="kgf-home__card-tag">{{ card.tagline }}</p>
            <p class="kgf-home__card-desc">{{ card.desc }}</p>
          </li>
        </ul>
        <ul class="kgf-home__badges" aria-label="能力徽章">
          <li v-for="badge in BADGES" :key="badge.key" class="kgf-home__badge kgf-glass">
            <span class="kgf-home__badge-icon"><KgfIcon :name="badge.icon" :size="20" /></span>
            <span class="kgf-home__badge-text">
              <span class="kgf-home__badge-title">{{ badge.title }}</span>
              <span class="kgf-home__badge-sub">{{ badge.sub }}</span>
            </span>
          </li>
        </ul>
      </section>
    </main>

    <footer class="kgf-home__footer">
      <p class="kgf-home__copyright">© 2026 课工坊</p>
      <p class="kgf-home__ai">
        <span class="kgf-home__ai-tag"><KgfIcon name="ai" :size="14" />AI 辅助生成</span>
        本站内容由 AI 辅助生成，已标注
      </p>
    </footer>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import KgfIcon from '@/kgf/KgfIcon.vue';
import KgfPositioning from '@/kgf/KgfPositioning.vue';
import KgfSpaceBackdrop from '@/kgf/KgfSpaceBackdrop.vue';
import KgfStandards from '@/kgf/KgfStandards.vue';
import type { KgfIconName } from '@/kgf/icons';
import { getToken } from '@/utils/auth';
import { getFeaturedCourse } from '@/api/kgf/course';
import HomePresenter from './HomePresenter.vue';

interface AudienceCard {
  key: string;
  title: string;
  tagline: string;
  desc: string;
  icon: KgfIconName;
}

interface Badge {
  key: string;
  title: string;
  sub: string;
  icon: KgfIconName;
}

const AUDIENCES: AudienceCard[] = [
  {
    key: 'creator',
    title: '企业与讲师',
    tagline: '资料一键成课 · 出处可溯',
    desc: '上传讲义与课件，自动整理成标准化课程；每段讲解保留资料出处，可核对、可追溯。',
    icon: 'course'
  },
  {
    key: 'campus',
    title: '教培网点',
    tagline: '实训包落地',
    desc: '课程与配套资料打包成实训包，网点拿到即可按统一标准开课。',
    icon: 'building'
  },
  {
    key: 'mcn',
    title: 'MCN 达人',
    tagline: '分销链接 · 短片 · 分账',
    desc: '为课程生成专属分销链接与推广短片，订单自动结算，收益按约定分账。',
    icon: 'distribution'
  }
];

const BADGES: Badge[] = [
  { key: 'global', title: '中英日出海', sub: '中文 · English · 日本語', icon: 'globe' },
  { key: 'evidence', title: '版权存证', sub: '内容存证，授权可追溯', icon: 'evidence' }
];

const router = useRouter();
const loggedIn = ref(!!getToken());

// 未登录去登录页，已登录直达工作台
const enterWorkbench = () => router.push(loggedIn.value ? '/index' : '/login');

// 体验数字人课程：跳到最近发布的课程；还没有已发布课程时保持「即将开放」提示
const demoLoading = ref(false);
const tryDemo = async () => {
  if (demoLoading.value) return;
  demoLoading.value = true;
  let featured: Awaited<ReturnType<typeof getFeaturedCourse>> = null;
  try {
    featured = await getFeaturedCourse();
  } catch {
    // 请求层已提示接口异常，不再叠加「即将开放」
    return;
  } finally {
    demoLoading.value = false;
  }
  if (featured?.id) {
    router.push(`/p/course/${featured.id}`);
    return;
  }
  ElMessage({ message: '数字人课程体验即将开放，敬请期待', type: 'info', grouping: true, duration: 2200 });
};

onMounted(() => {
  loggedIn.value = !!getToken();
  // 从工作台等页面回到首页时，把标题还原为产品名
  document.title = import.meta.env.VITE_APP_TITLE;
});
</script>

<style scoped>
.kgf-home {
  position: relative;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  color: var(--kgf-text);
  font-family: var(--kgf-font);
  background: var(--kgf-bg);
  /* clip 不会形成滚动容器，顶栏的 sticky 仍相对视口生效 */
  overflow-x: clip;
}

.kgf-home__bar,
.kgf-home__main,
.kgf-home__footer {
  position: relative;
  z-index: 1;
}

/* 顶栏 */
.kgf-home__bar {
  position: sticky;
  top: 0;
  z-index: 20;
  height: var(--kgf-header-h);
  background: rgba(9, 13, 27, 0.66);
  border-bottom: 1px solid var(--kgf-border);
  backdrop-filter: blur(18px) saturate(150%);
  -webkit-backdrop-filter: blur(18px) saturate(150%);
}

.kgf-home__bar::after {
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

.kgf-home__bar-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  max-width: 1200px;
  height: 100%;
  margin: 0 auto;
  padding: 0 40px;
}

.kgf-home__brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  border-radius: var(--kgf-radius-md);
}

.kgf-home__brand:focus-visible,
.kgf-home__bar-btn:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-home__mark {
  display: block;
  filter: drop-shadow(0 4px 14px rgba(34, 211, 238, 0.35));
}

.kgf-home__name {
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--kgf-text);
}

.kgf-home__tag {
  padding-left: 10px;
  margin-left: 2px;
  border-left: 1px solid var(--kgf-border-strong);
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.08em;
  color: var(--kgf-text-muted);
}

.kgf-home__bar-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 18px;
  border: 1px solid var(--kgf-border-strong);
  border-radius: var(--kgf-radius-pill);
  color: var(--kgf-text) !important;
  font-size: var(--kgf-fs-md);
  font-weight: 500;
  white-space: nowrap;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-home__bar-btn:hover {
  border-color: var(--kgf-border-glow);
  background: var(--kgf-surface-strong);
}

.kgf-home__bar-btn--solid {
  border: 0;
  color: var(--kgf-text-on-accent) !important;
  font-weight: 600;
  letter-spacing: 0.04em;
  background-image: var(--kgf-grad);
  background-size: 140% 100%;
  background-position: 0% 50%;
  box-shadow: 0 8px 22px -10px rgba(34, 211, 238, 0.65);
  transition:
    background-position var(--kgf-dur-slow) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-home__bar-btn--solid:hover {
  background-color: transparent;
  background-position: 100% 50%;
  box-shadow: 0 10px 26px -10px rgba(139, 92, 246, 0.7);
}

/* 首屏 */
.kgf-home__main {
  flex: 1;
}

.kgf-home__hero {
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(0, 0.92fr);
  align-items: center;
  gap: 56px;
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding: 56px 40px 24px;
}

.kgf-home__left {
  display: flex;
  flex-direction: column;
  gap: 36px;
  min-width: 0;
}

.kgf-home__cta-row {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  margin-top: 32px;
  animation: kgf-home-rise 600ms var(--kgf-ease) 240ms both;
}

.kgf-home__cta-row .el-button + .el-button {
  margin-left: 0;
}

.el-button.kgf-home__cta {
  height: 50px;
  padding: 0 28px;
  border-radius: var(--kgf-radius-md);
  font-size: var(--kgf-fs-lg);
}

.kgf-home__cta :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.kgf-home__hint {
  margin: 14px 0 0;
  font-size: var(--kgf-fs-sm);
  color: var(--kgf-text-muted);
  animation: kgf-home-rise 600ms var(--kgf-ease) 300ms both;
}

.kgf-home__art {
  min-width: 0;
  animation: kgf-home-rise 720ms var(--kgf-ease) 120ms both;
}

/* 适用对象 */
.kgf-home__section {
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding: 72px 40px 24px;
}

.kgf-home__head {
  margin-bottom: 36px;
  text-align: center;
}

.kgf-home__kicker {
  margin: 0 0 12px;
  font-size: var(--kgf-fs-xs);
  letter-spacing: 0.32em;
  color: var(--kgf-cyan-soft);
}

.kgf-home__title {
  margin: 0;
  font-size: var(--kgf-fs-3xl);
  font-weight: 600;
  letter-spacing: 0.03em;
  color: var(--kgf-text);
}

.kgf-home__lead {
  margin: 12px 0 0;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text-muted);
}

.kgf-home__cards {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 20px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-home__card {
  padding: 28px 26px 26px;
  border-radius: var(--kgf-radius-xl);
  transition:
    transform var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-home__card:hover {
  transform: translateY(-4px);
  box-shadow:
    var(--kgf-glow),
    var(--kgf-shadow-card);
}

.kgf-home__card-icon {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  margin-bottom: 18px;
  border-radius: 14px;
  color: var(--kgf-cyan-soft);
  background: linear-gradient(180deg, #151d36, #0f162b);
  border: 1px solid rgba(103, 232, 249, 0.24);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.06),
    0 8px 22px -10px rgba(34, 211, 238, 0.5);
}

.kgf-home__card:nth-child(2) .kgf-home__card-icon {
  color: #8ee7f5;
}

.kgf-home__card:nth-child(3) .kgf-home__card-icon {
  color: var(--kgf-violet-soft);
  border-color: rgba(167, 139, 250, 0.28);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.06),
    0 8px 22px -10px rgba(139, 92, 246, 0.55);
}

.kgf-home__card-title {
  margin: 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.03em;
  color: var(--kgf-text);
}

.kgf-home__card-tag {
  margin: 8px 0 0;
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.04em;
  color: var(--kgf-cyan-soft);
}

.kgf-home__card-desc {
  margin: 14px 0 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
}

.kgf-home__badges {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 16px;
  margin: 28px 0 0;
  padding: 0;
  list-style: none;
}

.kgf-home__badge {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  padding: 12px 22px 12px 14px;
  border-radius: var(--kgf-radius-pill);
}

.kgf-home__badge-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  color: var(--kgf-cyan-soft);
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.3);
}

.kgf-home__badge-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.kgf-home__badge-title {
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-home__badge-sub {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

/* 页脚 */
.kgf-home__footer {
  margin-top: 56px;
  padding: 28px 24px 34px;
  border-top: 1px solid var(--kgf-border);
  text-align: center;
}

.kgf-home__copyright {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.12em;
  color: var(--kgf-text-secondary);
}

.kgf-home__ai {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 8px;
  margin: 12px 0 0;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-home__ai-tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 9px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(167, 139, 250, 0.32);
  background: rgba(139, 92, 246, 0.1);
  color: var(--kgf-violet-soft);
  font-weight: 500;
}

@keyframes kgf-home-rise {
  from {
    opacity: 0;
    transform: translateY(14px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 960px) {
  .kgf-home__bar-inner {
    padding: 0 20px;
  }

  /* 窄屏：左列拆开，次序为 文案 → 讲师示意 → 六大标准 */
  .kgf-home__hero {
    grid-template-columns: minmax(0, 1fr);
    gap: 28px;
    padding: 36px 24px 8px;
  }

  .kgf-home__left {
    display: contents;
  }

  .kgf-home__copy {
    order: 1;
  }

  .kgf-home__art {
    order: 2;
  }

  .kgf-home__std {
    order: 3;
  }

  .kgf-home__section {
    padding: 56px 24px 16px;
  }

  .kgf-home__title {
    font-size: var(--kgf-fs-2xl);
  }
}

@media (max-width: 760px) {
  .kgf-home__cards {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 600px) {
  .kgf-home__hero {
    padding: 28px 20px 4px;
  }

  .kgf-home__tag {
    display: none;
  }

  .kgf-home__cta-row {
    margin-top: 24px;
  }

  .el-button.kgf-home__cta {
    flex: 1 1 100%;
    height: 48px;
  }

  .kgf-home__section {
    padding: 48px 20px 8px;
  }

  .kgf-home__card {
    padding: 22px 20px 20px;
  }

  .kgf-home__footer {
    margin-top: 40px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-home__cta-row,
  .kgf-home__hint,
  .kgf-home__art {
    animation: none;
  }

  .kgf-home__card,
  .kgf-home__bar-btn,
  .kgf-home__bar-btn--solid {
    transition: none;
  }

  .kgf-home__card:hover {
    transform: none;
  }
}
</style>
