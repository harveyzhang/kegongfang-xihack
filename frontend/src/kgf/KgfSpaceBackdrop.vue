<template>
  <div class="kgf-space" :class="{ 'kgf-space--fixed': fixed }" aria-hidden="true">
    <div class="kgf-space__glow kgf-space__glow--cyan" />
    <div class="kgf-space__glow kgf-space__glow--violet" />
    <div class="kgf-space__grid" />
    <div class="kgf-space__stars" />
    <div class="kgf-space__stars kgf-space__stars--twinkle" />
    <div v-if="horizon" class="kgf-space__horizon" />
  </div>
</template>

<script setup lang="ts">
withDefaults(defineProps<{ horizon?: boolean; fixed?: boolean }>(), {
  horizon: false,
  fixed: false
});
</script>

<style scoped>
/* 深空背景：渐变光斑 + 细网格 + 星点（纯 CSS），不拦截点击 */
.kgf-space {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  background: var(--kgf-bg);
  z-index: 0;
}

.kgf-space--fixed {
  position: fixed;
}

.kgf-space__glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(20px);
  will-change: transform;
}

.kgf-space__glow--cyan {
  width: 70vmax;
  height: 46vmax;
  left: -18vmax;
  top: -22vmax;
  background: radial-gradient(closest-side, rgba(34, 211, 238, 0.2), rgba(34, 211, 238, 0));
  animation: kgf-drift-a 26s var(--kgf-ease-in-out) infinite alternate;
}

.kgf-space__glow--violet {
  width: 64vmax;
  height: 44vmax;
  right: -20vmax;
  top: -6vmax;
  background: radial-gradient(closest-side, rgba(139, 92, 246, 0.22), rgba(139, 92, 246, 0));
  animation: kgf-drift-b 32s var(--kgf-ease-in-out) infinite alternate;
}

.kgf-space__grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(148, 163, 184, 0.07) 1px, transparent 1px),
    linear-gradient(90deg, rgba(148, 163, 184, 0.07) 1px, transparent 1px);
  background-size: 56px 56px;
  background-position: center top;
  -webkit-mask-image: radial-gradient(ellipse 80% 70% at 50% 30%, #000 20%, transparent 75%);
  mask-image: radial-gradient(ellipse 80% 70% at 50% 30%, #000 20%, transparent 75%);
}

.kgf-space__stars {
  position: absolute;
  inset: 0;
  background-image:
    radial-gradient(1px 1px at 23px 41px, rgba(255, 255, 255, 0.55), transparent 60%),
    radial-gradient(1px 1px at 151px 97px, rgba(255, 255, 255, 0.4), transparent 60%),
    radial-gradient(1.5px 1.5px at 271px 173px, rgba(165, 243, 252, 0.6), transparent 60%),
    radial-gradient(1px 1px at 97px 241px, rgba(255, 255, 255, 0.35), transparent 60%),
    radial-gradient(1px 1px at 331px 29px, rgba(255, 255, 255, 0.45), transparent 60%),
    radial-gradient(1.5px 1.5px at 203px 311px, rgba(196, 181, 253, 0.55), transparent 60%);
  background-size: 360px 340px;
  opacity: 0.7;
}

.kgf-space__stars--twinkle {
  background-size: 520px 460px;
  background-position: 130px 90px;
  opacity: 0.45;
  animation: kgf-twinkle 7s ease-in-out infinite alternate;
}

.kgf-space__horizon {
  position: absolute;
  left: 50%;
  bottom: -84vh;
  width: 170vw;
  height: 100vh;
  transform: translateX(-50%);
  border-radius: 50%;
  background: radial-gradient(ellipse at 50% 0%, rgba(34, 211, 238, 0.12), rgba(11, 16, 32, 0) 55%);
  box-shadow:
    0 -1px 0 rgba(103, 232, 249, 0.28),
    0 -24px 80px -20px rgba(34, 211, 238, 0.28);
}

@keyframes kgf-drift-a {
  to {
    transform: translate3d(6vmax, 4vmax, 0) scale(1.08);
  }
}

@keyframes kgf-drift-b {
  to {
    transform: translate3d(-5vmax, 5vmax, 0) scale(1.05);
  }
}

@keyframes kgf-twinkle {
  from {
    opacity: 0.15;
  }
  to {
    opacity: 0.6;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-space__glow,
  .kgf-space__stars--twinkle {
    animation: none;
  }
}
</style>
