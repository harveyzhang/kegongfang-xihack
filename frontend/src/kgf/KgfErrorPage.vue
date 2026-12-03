<template>
  <div class="kgf-err">
    <KgfSpaceBackdrop />

    <header class="kgf-err__top">
      <router-link to="/" class="kgf-err__brand" aria-label="返回课工坊首页">
        <img :src="logoUrl" alt="" class="kgf-err__mark" width="32" height="32" />
        <span class="kgf-err__name">课工坊</span>
      </router-link>
    </header>

    <main class="kgf-err__main">
      <section class="kgf-err__copy">
        <p class="kgf-err__code kgf-grad-text">{{ code }}</p>
        <h1 class="kgf-err__title">{{ title }}</h1>
        <p class="kgf-err__desc">{{ desc }}</p>
        <div class="kgf-err__actions">
          <el-button type="primary" size="large" class="kgf-btn-grad kgf-err__btn" @click="router.push('/')">
            返回首页<KgfIcon name="arrowRight" :size="18" />
          </el-button>
          <el-button v-if="showSecondary" size="large" class="kgf-err__btn" @click="goSecondary">{{ secondaryLabel }}</el-button>
        </div>
      </section>

      <div class="kgf-err__art" aria-hidden="true">
        <!-- 404：失联的探测器与星球轨道 -->
        <svg v-if="code === '404'" class="kgf-err__svg" viewBox="0 0 400 320" focusable="false">
          <defs>
            <linearGradient id="kgfe-grad" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" stop-color="#22D3EE" />
              <stop offset="1" stop-color="#8B5CF6" />
            </linearGradient>
            <radialGradient id="kgfe-planet" cx="0.35" cy="0.3" r="0.8">
              <stop offset="0" stop-color="#2E3F78" />
              <stop offset="0.55" stop-color="#162040" />
              <stop offset="1" stop-color="#0B1020" />
            </radialGradient>
            <radialGradient id="kgfe-halo" cx="0.5" cy="0.5" r="0.5">
              <stop offset="0" stop-color="#22D3EE" stop-opacity="0.22" />
              <stop offset="0.6" stop-color="#8B5CF6" stop-opacity="0.12" />
              <stop offset="1" stop-color="#8B5CF6" stop-opacity="0" />
            </radialGradient>
          </defs>
          <circle cx="200" cy="164" r="156" fill="url(#kgfe-halo)" />
          <!-- 轨道（后半圈） -->
          <ellipse cx="200" cy="170" rx="152" ry="36" transform="rotate(-18 200 170)" fill="none" stroke="url(#kgfe-grad)" stroke-opacity="0.4" stroke-width="1.4" stroke-dasharray="3 7" />
          <!-- 星球 -->
          <circle cx="200" cy="164" r="84" fill="url(#kgfe-planet)" stroke="url(#kgfe-grad)" stroke-opacity="0.65" stroke-width="1.5" />
          <path d="M130 150C172 132 232 132 272 152" fill="none" stroke="#67E8F9" stroke-opacity="0.16" stroke-width="2" />
          <path d="M122 176C170 160 238 162 282 182" fill="none" stroke="#A78BFA" stroke-opacity="0.16" stroke-width="2" />
          <circle cx="238" cy="130" r="9" fill="#fff" fill-opacity="0.04" stroke="#67E8F9" stroke-opacity="0.2" />
          <circle cx="164" cy="200" r="6" fill="#fff" fill-opacity="0.04" stroke="#A78BFA" stroke-opacity="0.25" />
          <!-- 轨道（前半圈，压在星球上） -->
          <path d="M48 170A152 36 0 0 0 352 170" transform="rotate(-18 200 170)" fill="none" stroke="url(#kgfe-grad)" stroke-opacity="0.85" stroke-width="2" stroke-linecap="round" />
          <!-- 失联的探测器 -->
          <g class="kgf-err__probe" transform="translate(316 78) rotate(22)">
            <rect x="-34" y="-7" width="22" height="14" rx="3" fill="#0F162B" stroke="url(#kgfe-grad)" stroke-width="1.4" />
            <rect x="12" y="-7" width="22" height="14" rx="3" fill="#0F162B" stroke="url(#kgfe-grad)" stroke-width="1.4" />
            <path d="M-23-7v14M-17-7v14M23-7v14M17-7v14" stroke="#67E8F9" stroke-opacity="0.5" />
            <rect x="-12" y="-11" width="24" height="22" rx="6" fill="url(#kgfe-grad)" />
            <circle cx="0" cy="0" r="4.5" fill="#0B1020" />
            <path d="M0-11V-20" stroke="#A5F3FC" stroke-width="1.6" stroke-linecap="round" />
            <circle cx="0" cy="-23" r="3" fill="#A5F3FC" />
          </g>
          <!-- 中断的信号 -->
          <path d="M296 56A30 30 0 0 1 332 44M290 44A44 44 0 0 1 342 28" fill="none" stroke="#67E8F9" stroke-opacity="0.45" stroke-width="1.6" stroke-linecap="round" stroke-dasharray="2 6" />
          <path d="M288 104C270 118 250 126 236 128" fill="none" stroke="#A78BFA" stroke-opacity="0.5" stroke-width="1.4" stroke-dasharray="2 6" stroke-linecap="round" />
          <!-- 星点 -->
          <g fill="#fff">
            <circle cx="46" cy="60" r="1.6" fill-opacity="0.7" />
            <circle cx="90" cy="28" r="1.2" fill-opacity="0.5" />
            <circle cx="352" cy="214" r="1.6" fill-opacity="0.6" />
            <circle cx="60" cy="256" r="1.3" fill-opacity="0.5" />
            <circle cx="318" cy="276" r="1.2" fill-opacity="0.45" />
            <circle class="kgf-err__twinkle" cx="136" cy="44" r="2" fill="#A5F3FC" />
            <circle class="kgf-err__twinkle" cx="372" cy="132" r="1.8" fill="#C4B5FD" style="animation-delay: -1.2s" />
          </g>
        </svg>

        <!-- 401：被锁住的盾牌 -->
        <svg v-else class="kgf-err__svg" viewBox="0 0 400 320" focusable="false">
          <defs>
            <linearGradient id="kgfe-grad" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" stop-color="#22D3EE" />
              <stop offset="1" stop-color="#8B5CF6" />
            </linearGradient>
            <linearGradient id="kgfe-shield" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stop-color="#26356A" />
              <stop offset="1" stop-color="#0E1530" />
            </linearGradient>
            <linearGradient id="kgfe-beam" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stop-color="#67E8F9" stop-opacity="0" />
              <stop offset="0.5" stop-color="#67E8F9" stop-opacity="0.4" />
              <stop offset="1" stop-color="#67E8F9" stop-opacity="0" />
            </linearGradient>
            <radialGradient id="kgfe-halo" cx="0.5" cy="0.5" r="0.5">
              <stop offset="0" stop-color="#22D3EE" stop-opacity="0.22" />
              <stop offset="0.6" stop-color="#8B5CF6" stop-opacity="0.12" />
              <stop offset="1" stop-color="#8B5CF6" stop-opacity="0" />
            </radialGradient>
            <clipPath id="kgfe-clip">
              <path d="M200 62 282 94V158C282 208 248 240 200 258 152 240 118 208 118 158V94Z" />
            </clipPath>
          </defs>
          <circle cx="200" cy="164" r="156" fill="url(#kgfe-halo)" />
          <circle class="kgf-err__orbit" cx="200" cy="160" r="128" fill="none" stroke="url(#kgfe-grad)" stroke-opacity="0.45" stroke-width="1.2" stroke-dasharray="2 9" stroke-linecap="round" />
          <circle cx="200" cy="160" r="104" fill="none" stroke="#94A3B8" stroke-opacity="0.16" />
          <path d="M200 62 282 94V158C282 208 248 240 200 258 152 240 118 208 118 158V94Z" fill="url(#kgfe-shield)" stroke="url(#kgfe-grad)" stroke-width="2" stroke-linejoin="round" />
          <g clip-path="url(#kgfe-clip)">
            <rect class="kgf-err__beam" x="110" y="60" width="180" height="44" fill="url(#kgfe-beam)" />
          </g>
          <!-- 锁 -->
          <path d="M180 152V138a20 20 0 0 1 40 0V152" fill="none" stroke="url(#kgfe-grad)" stroke-width="9" stroke-linecap="round" />
          <rect x="166" y="150" width="68" height="54" rx="13" fill="url(#kgfe-grad)" />
          <circle cx="200" cy="170" r="6.5" fill="#0B1020" />
          <rect x="197" y="172" width="6" height="15" rx="3" fill="#0B1020" />
          <!-- 提示徽标 -->
          <circle cx="280" cy="84" r="17" fill="#FB7185" />
          <rect x="278" y="74" width="4" height="12" rx="2" fill="#1A0710" />
          <circle cx="280" cy="92" r="2.4" fill="#1A0710" />
          <g fill="#fff">
            <circle cx="52" cy="70" r="1.6" fill-opacity="0.7" />
            <circle cx="96" cy="258" r="1.3" fill-opacity="0.5" />
            <circle cx="350" cy="206" r="1.6" fill-opacity="0.6" />
            <circle class="kgf-err__twinkle" cx="330" cy="40" r="2" fill="#A5F3FC" />
            <circle class="kgf-err__twinkle" cx="64" cy="170" r="1.8" fill="#C4B5FD" style="animation-delay: -1.2s" />
          </g>
        </svg>
      </div>
    </main>

    <footer class="kgf-err__footer">© 2026 课工坊</footer>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import { getToken } from '@/utils/auth';
import KgfIcon from './KgfIcon.vue';
import KgfSpaceBackdrop from './KgfSpaceBackdrop.vue';

/**
 * 401 / 404 共用的深空风格错误页。
 * secondary：back = 返回上一页（带 noGoBack 查询参数时回首页）；workbench = 已登录时显示「回到工作台」。
 */
const props = withDefaults(defineProps<{ code: '401' | '404'; title: string; desc: string; secondary?: 'back' | 'workbench' | 'none' }>(), {
  secondary: 'none'
});

const route = useRoute();
const router = useRouter();

const showSecondary = computed(() => props.secondary === 'back' || (props.secondary === 'workbench' && !!getToken()));
const secondaryLabel = computed(() => (props.secondary === 'back' ? '返回上一页' : '回到工作台'));

const goSecondary = () => {
  if (props.secondary === 'workbench') {
    router.push('/index');
  } else if (route.query.noGoBack) {
    router.push('/');
  } else {
    router.go(-1);
  }
};
</script>

<style scoped>
.kgf-err {
  position: relative;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  color: var(--kgf-text);
  font-family: var(--kgf-font);
  background: var(--kgf-bg);
  overflow-x: hidden;
}

.kgf-err__top,
.kgf-err__main,
.kgf-err__footer {
  position: relative;
  z-index: 1;
}

.kgf-err__top {
  padding: 28px 40px 0;
}

.kgf-err__brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  border-radius: var(--kgf-radius-md);
}

.kgf-err__brand:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-err__mark {
  display: block;
  filter: drop-shadow(0 4px 14px rgba(34, 211, 238, 0.35));
}

.kgf-err__name {
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--kgf-text);
}

.kgf-err__main {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  align-items: center;
  gap: 48px;
  width: 100%;
  max-width: 1100px;
  margin: 0 auto;
  padding: 24px 40px;
}

.kgf-err__code {
  margin: 0;
  font-size: clamp(72px, 10vw, 120px);
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0.06em;
  animation: kgf-err-in 560ms var(--kgf-ease) both;
}

.kgf-err__title {
  margin: 18px 0 0;
  font-size: var(--kgf-fs-3xl);
  font-weight: 600;
  letter-spacing: 0.03em;
  color: var(--kgf-text);
  animation: kgf-err-in 560ms var(--kgf-ease) 80ms both;
}

.kgf-err__desc {
  max-width: 28em;
  margin: 14px 0 0;
  font-size: var(--kgf-fs-lg);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
  animation: kgf-err-in 560ms var(--kgf-ease) 160ms both;
}

.kgf-err__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  margin-top: 32px;
  animation: kgf-err-in 560ms var(--kgf-ease) 240ms both;
}

.kgf-err__actions .el-button + .el-button {
  margin-left: 0;
}

.el-button.kgf-err__btn {
  height: 48px;
  padding: 0 26px;
  border-radius: var(--kgf-radius-md);
  font-size: var(--kgf-fs-lg);
}

.kgf-err__btn :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.kgf-err__art {
  min-width: 0;
  animation: kgf-err-in 700ms var(--kgf-ease) 120ms both;
}

.kgf-err__svg {
  display: block;
  width: 100%;
  max-width: 460px;
  height: auto;
  margin-inline: auto;
  overflow: visible;
}

.kgf-err__probe {
  animation: kgf-err-drift 6s ease-in-out infinite alternate;
}

.kgf-err__orbit {
  transform-box: fill-box;
  transform-origin: center;
  animation: kgf-err-spin 56s linear infinite;
}

.kgf-err__beam {
  animation: kgf-err-beam 3.6s linear infinite;
}

.kgf-err__twinkle {
  animation: kgf-err-twinkle 3.2s ease-in-out infinite alternate;
}

.kgf-err__footer {
  padding: 16px 24px 24px;
  text-align: center;
  font-size: var(--kgf-fs-xs);
  letter-spacing: 0.12em;
  color: var(--kgf-text-muted);
}

@keyframes kgf-err-in {
  from {
    opacity: 0;
    transform: translateY(12px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes kgf-err-drift {
  to {
    transform: translate(316px, 70px) rotate(14deg);
  }
}

@keyframes kgf-err-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-err-beam {
  0% {
    opacity: 0;
    transform: translateY(-20px);
  }
  15%,
  85% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: translateY(210px);
  }
}

@keyframes kgf-err-twinkle {
  from {
    opacity: 0.25;
  }
  to {
    opacity: 1;
  }
}

@media (max-width: 860px) {
  .kgf-err__top {
    padding: 20px 20px 0;
  }

  .kgf-err__main {
    grid-template-columns: minmax(0, 1fr);
    gap: 16px;
    padding: 16px 24px 8px;
    text-align: center;
  }

  .kgf-err__art {
    order: -1;
  }

  .kgf-err__svg {
    max-width: 320px;
  }

  .kgf-err__title {
    font-size: var(--kgf-fs-2xl);
  }

  .kgf-err__desc {
    margin-inline: auto;
    font-size: var(--kgf-fs-md);
  }

  .kgf-err__actions {
    justify-content: center;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-err__code,
  .kgf-err__title,
  .kgf-err__desc,
  .kgf-err__actions,
  .kgf-err__art,
  .kgf-err__probe,
  .kgf-err__orbit,
  .kgf-err__twinkle {
    animation: none;
  }

  .kgf-err__beam {
    display: none;
  }
}
</style>
