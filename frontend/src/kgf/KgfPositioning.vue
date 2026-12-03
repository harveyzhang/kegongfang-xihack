<template>
  <div class="kgf-pos" :class="`kgf-pos--${size}`">
    <p class="kgf-pos__eyebrow"><span class="kgf-pos__dot" />{{ KGF_EYEBROW }}</p>
    <h1 class="kgf-pos__title">{{ KGF_HEADLINE.lead }}<br /><span class="kgf-grad-text">{{ KGF_HEADLINE.accent }}</span>{{ KGF_HEADLINE.tail }}</h1>
    <p class="kgf-pos__sub">{{ KGF_SUBTITLE }}</p>
  </div>
</template>

<script setup lang="ts">
import { KGF_EYEBROW, KGF_HEADLINE, KGF_SUBTITLE } from './pipeline';

// 登录页（md）与产品首页（lg）共用同一份主张文案，只在字号上区分
withDefaults(defineProps<{ size?: 'md' | 'lg' }>(), { size: 'md' });
</script>

<style scoped>
.kgf-pos {
  --kgf-pos-title: var(--kgf-fs-display);
  --kgf-pos-sub: var(--kgf-fs-lg);
  color: var(--kgf-text);
}

.kgf-pos--lg {
  --kgf-pos-title: clamp(36px, 4.4vw, 56px);
  --kgf-pos-sub: 17px;
}

.kgf-pos__eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  margin: 0 0 20px;
  padding: 6px 14px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid var(--kgf-border);
  background: rgba(255, 255, 255, 0.03);
  color: var(--kgf-text-secondary);
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.06em;
  animation: kgf-pos-in 520ms var(--kgf-ease) both;
}

.kgf-pos__dot {
  flex: 0 0 6px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--kgf-cyan);
  box-shadow: 0 0 10px var(--kgf-cyan);
}

.kgf-pos__title {
  margin: 0;
  font-size: var(--kgf-pos-title);
  line-height: 1.25;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--kgf-text);
  animation: kgf-pos-in 560ms var(--kgf-ease) 80ms both;
}

.kgf-pos__sub {
  max-width: 36em;
  margin: 18px 0 0;
  font-size: var(--kgf-pos-sub);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
  animation: kgf-pos-in 600ms var(--kgf-ease) 160ms both;
}

@keyframes kgf-pos-in {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 1100px) {
  .kgf-pos {
    --kgf-pos-title: var(--kgf-fs-3xl);
  }
}

@media (max-width: 900px) {
  .kgf-pos {
    --kgf-pos-title: 28px;
    --kgf-pos-sub: var(--kgf-fs-md);
  }

  .kgf-pos--lg {
    --kgf-pos-title: clamp(30px, 6vw, 44px);
    --kgf-pos-sub: var(--kgf-fs-lg);
  }

  .kgf-pos__eyebrow {
    margin-bottom: 14px;
  }

  .kgf-pos__sub {
    margin-top: 14px;
  }
}

@media (max-width: 600px) {
  .kgf-pos--lg {
    --kgf-pos-title: clamp(26px, 7.6vw, 34px);
    --kgf-pos-sub: var(--kgf-fs-md);
  }
}

@media (max-width: 420px) {
  .kgf-pos__eyebrow {
    padding: 5px 12px;
    font-size: var(--kgf-fs-xs);
    letter-spacing: 0.02em;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-pos__eyebrow,
  .kgf-pos__title,
  .kgf-pos__sub {
    animation: none;
  }
}
</style>
