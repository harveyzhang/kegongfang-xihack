<template>
  <div class="kgf-art">
    <div class="kgf-art__stage">
      <svg class="kgf-art__svg" viewBox="0 0 540 540" role="img" aria-label="数字人讲师示意图：讲师剪影、声波光环与课程播放面板" focusable="false">
        <defs>
          <linearGradient id="kgfh-grad" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#22D3EE" />
            <stop offset="1" stop-color="#8B5CF6" />
          </linearGradient>
          <linearGradient id="kgfh-rim" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0" stop-color="#67E8F9" />
            <stop offset="1" stop-color="#A78BFA" />
          </linearGradient>
          <linearGradient id="kgfh-body" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#26356A" />
            <stop offset="1" stop-color="#0E1530" />
          </linearGradient>
          <linearGradient id="kgfh-soft" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#22D3EE" stop-opacity="0.28" />
            <stop offset="1" stop-color="#8B5CF6" stop-opacity="0.3" />
          </linearGradient>
          <linearGradient id="kgfh-beam" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="#67E8F9" stop-opacity="0" />
            <stop offset="0.5" stop-color="#67E8F9" stop-opacity="0.38" />
            <stop offset="1" stop-color="#67E8F9" stop-opacity="0" />
          </linearGradient>
          <linearGradient id="kgfh-fade-grad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0.64" stop-color="#fff" />
            <stop offset="0.9" stop-color="#000" />
          </linearGradient>
          <radialGradient id="kgfh-halo" cx="0.5" cy="0.5" r="0.5">
            <stop offset="0" stop-color="#22D3EE" stop-opacity="0.26" />
            <stop offset="0.55" stop-color="#8B5CF6" stop-opacity="0.13" />
            <stop offset="1" stop-color="#8B5CF6" stop-opacity="0" />
          </radialGradient>
          <radialGradient id="kgfh-floor" cx="0.5" cy="0.5" r="0.5">
            <stop offset="0" stop-color="#22D3EE" stop-opacity="0.5" />
            <stop offset="1" stop-color="#22D3EE" stop-opacity="0" />
          </radialGradient>
          <pattern id="kgfh-scan" width="6" height="6" patternUnits="userSpaceOnUse">
            <rect width="6" height="1" fill="#67E8F9" fill-opacity="0.12" />
          </pattern>
          <mask id="kgfh-fade" maskUnits="userSpaceOnUse" x="0" y="0" width="540" height="540">
            <rect width="540" height="540" fill="url(#kgfh-fade-grad)" />
          </mask>
          <ellipse id="kgfh-head" cx="210" cy="222" rx="40" ry="48" />
          <rect id="kgfh-neck" x="194" y="262" width="32" height="56" rx="12" />
          <path id="kgfh-torso" d="M84 480C84 396 118 352 172 336C182 333 188 330 192 324H228C232 330 238 333 248 336C302 352 336 396 336 480Z" />
          <clipPath id="kgfh-clip">
            <use href="#kgfh-head" />
            <use href="#kgfh-neck" />
            <use href="#kgfh-torso" />
          </clipPath>
        </defs>

        <!-- 背景光晕 -->
        <circle cx="210" cy="232" r="228" fill="url(#kgfh-halo)" />
        <circle cx="410" cy="252" r="120" fill="url(#kgfh-halo)" opacity="0.7" />

        <!-- 声波光环：向外扩散的脉冲圈 + 虚线轨道 + 上半圈跳动的声波条 -->
        <circle
          v-for="(delay, i) in RING_DELAYS"
          :key="`ring-${i}`"
          class="kgf-art__ring"
          cx="210"
          cy="222"
          r="168"
          fill="none"
          stroke="url(#kgfh-grad)"
          stroke-width="1.4"
          :style="{ animationDelay: delay }"
        />
        <circle cx="210" cy="222" r="140" fill="none" stroke="url(#kgfh-grad)" stroke-opacity="0.22" stroke-width="1" />
        <circle
          class="kgf-art__orbit"
          cx="210"
          cy="222"
          r="106"
          fill="none"
          stroke="url(#kgfh-grad)"
          stroke-opacity="0.45"
          stroke-width="1.2"
          stroke-dasharray="2 9"
          stroke-linecap="round"
        />
        <g v-for="bar in BARS" :key="`bar-${bar.i}`" :transform="`rotate(${bar.angle} 210 222)`">
          <rect
            class="kgf-art__bar"
            x="208"
            :y="222 - 118 - bar.len"
            width="4"
            :height="bar.len"
            rx="2"
            :fill="bar.color"
            :style="{ animationDuration: bar.dur, animationDelay: bar.delay }"
          />
        </g>

        <!-- 讲师剪影（底部渐隐入光晕） -->
        <g mask="url(#kgfh-fade)">
          <use href="#kgfh-neck" fill="#16204A" />
          <use href="#kgfh-torso" fill="url(#kgfh-body)" />
          <use href="#kgfh-head" fill="url(#kgfh-body)" />
          <ellipse cx="200" cy="208" rx="22" ry="30" fill="#fff" fill-opacity="0.05" />
          <path d="M192 326 210 372 228 326" fill="none" stroke="#fff" stroke-opacity="0.14" stroke-width="1.5" stroke-linejoin="round" />
          <!-- 轮廓光 -->
          <path d="M84 480C84 396 118 352 172 336" fill="none" stroke="#67E8F9" stroke-opacity="0.85" stroke-width="2" stroke-linecap="round" />
          <path d="M336 480C336 396 302 352 248 336" fill="none" stroke="#A78BFA" stroke-opacity="0.85" stroke-width="2" stroke-linecap="round" />
          <path d="M171 232C168 196 188 175 210 174" fill="none" stroke="#67E8F9" stroke-opacity="0.6" stroke-width="1.6" stroke-linecap="round" />
          <!-- 头戴麦克风 -->
          <path d="M166 226A44 54 0 0 1 254 226" fill="none" stroke="url(#kgfh-rim)" stroke-width="4" stroke-linecap="round" />
          <rect x="159" y="214" width="14" height="34" rx="7" fill="url(#kgfh-grad)" />
          <rect x="247" y="214" width="14" height="34" rx="7" fill="url(#kgfh-grad)" />
          <path d="M254 248C255 262 246 266 228 262" fill="none" stroke="url(#kgfh-rim)" stroke-width="3" stroke-linecap="round" />
          <circle cx="226" cy="262" r="5" fill="#A5F3FC" />
          <!-- 数字扫描纹理与扫描光 -->
          <g clip-path="url(#kgfh-clip)">
            <rect x="60" y="160" width="300" height="330" fill="url(#kgfh-scan)" />
            <rect class="kgf-art__beam" x="60" y="160" width="300" height="46" fill="url(#kgfh-beam)" />
          </g>
        </g>

        <!-- 星芒 -->
        <g transform="translate(286 166)">
          <path class="kgf-art__twinkle" d="M0-10 3-3 10 0 3 3 0 10-3 3-10 0-3-3Z" fill="#A5F3FC" />
        </g>
        <g transform="translate(128 192)">
          <path class="kgf-art__twinkle" style="animation-delay: -1.4s" d="M0-6 2-2 6 0 2 2 0 6-2 2-6 0-2-2Z" fill="#C4B5FD" />
        </g>

        <!-- 讲台光环 -->
        <ellipse cx="210" cy="488" rx="176" ry="26" fill="url(#kgfh-floor)" />
        <ellipse
          v-for="(delay, i) in FLOOR_DELAYS"
          :key="`floor-${i}`"
          class="kgf-art__floor-ring"
          cx="210"
          cy="488"
          rx="120"
          ry="15"
          fill="none"
          stroke="#67E8F9"
          stroke-opacity="0.55"
          stroke-width="1.5"
          :style="{ animationDelay: delay }"
        />

        <!-- 课程播放面板 -->
        <g transform="translate(336 148)">
          <g class="kgf-art__float">
            <rect x="-6" y="-6" width="192" height="226" rx="22" fill="url(#kgfh-grad)" opacity="0.12" />
            <rect width="180" height="214" rx="18" fill="#0F162B" fill-opacity="0.82" stroke="#94A3B8" stroke-opacity="0.3" />
            <rect x="1" y="1" width="178" height="30" rx="17" fill="#fff" fill-opacity="0.04" />
            <circle cx="18" cy="16" r="3.5" fill="#22D3EE" />
            <circle cx="30" cy="16" r="3.5" fill="#8B5CF6" />
            <circle cx="42" cy="16" r="3.5" fill="#64748B" />
            <rect x="16" y="46" width="100" height="9" rx="4.5" fill="url(#kgfh-grad)" />
            <rect x="16" y="64" width="140" height="5" rx="2.5" fill="#fff" fill-opacity="0.2" />
            <rect x="16" y="76" width="112" height="5" rx="2.5" fill="#fff" fill-opacity="0.14" />
            <rect x="16" y="94" width="148" height="66" rx="12" fill="url(#kgfh-soft)" stroke="#67E8F9" stroke-opacity="0.3" />
            <circle cx="90" cy="127" r="17" fill="#0B1020" fill-opacity="0.55" stroke="#A5F3FC" stroke-opacity="0.7" />
            <path d="M85 119.5 99 127 85 134.5Z" fill="#A5F3FC" />
            <rect x="16" y="176" width="148" height="4" rx="2" fill="#fff" fill-opacity="0.12" />
            <rect class="kgf-art__progress" x="16" y="176" width="148" height="4" rx="2" fill="url(#kgfh-grad)" />
            <circle cx="21" cy="196" r="3" fill="#67E8F9" />
            <rect x="30" y="193" width="64" height="5" rx="2.5" fill="#fff" fill-opacity="0.2" />
            <circle cx="108" cy="196" r="3" fill="#A78BFA" />
            <rect x="117" y="193" width="40" height="5" rx="2.5" fill="#fff" fill-opacity="0.14" />
          </g>
        </g>
      </svg>

      <span class="kgf-art__chip kgf-art__chip--a"><KgfIcon name="ai" :size="15" class="kgf-art__chip-icon" />AI 数字人讲师</span>
      <span class="kgf-art__chip kgf-art__chip--b"><KgfIcon name="evidence" :size="15" class="kgf-art__chip-icon" />版权存证</span>
    </div>

    <ul class="kgf-art__subs" aria-label="三语字幕示例">
      <li v-for="(sub, i) in SUBS" :key="sub.lang" class="kgf-art__sub" :style="{ '--d': i }">
        <span class="kgf-art__sub-tag">{{ sub.tag }}</span>
        <span class="kgf-art__sub-text" :lang="sub.lang">{{ sub.text }}</span>
      </li>
    </ul>
  </div>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';

// 数字人讲师示意图（纯 SVG + CSS，无外部素材）；后续替换为真实生成的讲师形象。
const RING_DELAYS = ['0s', '1.6s', '3.2s'];
const FLOOR_DELAYS = ['0s', '2s'];

const SUBS = [
  { tag: '中', lang: 'zh-CN', text: '今天，我们把专业资料做成一门标准化课程。' },
  { tag: 'EN', lang: 'en', text: 'Today, we turn your materials into a standard course.' },
  { tag: '日', lang: 'ja', text: '今回は、資料を標準化されたコースに仕上げます。' }
];

// 声波条：沿光环上半圈分布；长度与节奏由固定公式生成（不用随机数，刷新后形态一致）
const lerp = (a: number, b: number, t: number) => Math.round(a + (b - a) * t);
const BARS = Array.from({ length: 43 }, (_, i) => {
  const t = i / 42;
  const len = 8 + 26 * Math.abs(Math.sin(i * 0.93) * Math.cos(i * 0.41)) + 6 * Math.sin(t * Math.PI);
  return {
    i,
    angle: -118 + t * 236,
    len: Math.round(len),
    color: `rgb(${lerp(34, 139, t)}, ${lerp(211, 92, t)}, ${lerp(238, 246, t)})`,
    dur: `${(1.1 + ((i * 37) % 9) / 10).toFixed(2)}s`,
    delay: `${(-((i * 53) % 13) / 10).toFixed(2)}s`
  };
});
</script>

<style scoped>
.kgf-art {
  width: 100%;
  max-width: 540px;
  margin-inline: auto;
}

.kgf-art__stage {
  position: relative;
  aspect-ratio: 1 / 1;
}

.kgf-art__svg {
  position: absolute;
  inset: 0;
  display: block;
  width: 100%;
  height: 100%;
  overflow: visible;
}

/* 浮动标签 */
.kgf-art__chip {
  position: absolute;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 14px 7px 10px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(103, 232, 249, 0.28);
  background: rgba(15, 22, 43, 0.78);
  color: var(--kgf-text);
  font-size: var(--kgf-fs-sm);
  letter-spacing: 0.04em;
  white-space: nowrap;
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  box-shadow: var(--kgf-glow);
  animation: kgf-art-bob 5s ease-in-out infinite alternate;
}

.kgf-art__chip-icon {
  color: var(--kgf-cyan-soft);
}

.kgf-art__chip--a {
  top: 6%;
  left: 1%;
}

.kgf-art__chip--b {
  top: 71%;
  right: 3%;
  animation-delay: -2.2s;
}

/* 三语字幕气泡：依次高亮，模拟讲解时的实时字幕 */
.kgf-art__subs {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: -52px 0 0;
  padding: 0 4px;
  list-style: none;
}

.kgf-art__sub {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 14px 7px 8px;
  border-radius: 14px;
  border: 1px solid var(--kgf-border);
  background: rgba(15, 22, 43, 0.74);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  opacity: 0.62;
  animation: kgf-art-sub 9s linear infinite;
  animation-delay: calc(var(--d) * 3s);
}

.kgf-art__sub-tag {
  display: grid;
  place-items: center;
  flex: 0 0 30px;
  height: 24px;
  border-radius: 8px;
  background: var(--kgf-grad);
  color: var(--kgf-text-on-accent);
  font-size: var(--kgf-fs-xs);
  font-weight: 700;
  letter-spacing: 0.02em;
}

.kgf-art__sub-text {
  min-width: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.5;
  color: var(--kgf-text);
}

/* SVG 动效 */
.kgf-art__ring {
  transform-box: fill-box;
  transform-origin: center;
  opacity: 0;
  animation: kgf-art-ring 4.8s ease-out infinite;
}

.kgf-art__orbit {
  transform-box: fill-box;
  transform-origin: center;
  animation: kgf-art-spin 56s linear infinite;
}

.kgf-art__bar {
  transform-box: fill-box;
  transform-origin: 50% 100%;
  animation: kgf-art-bar 1.6s ease-in-out infinite alternate;
}

.kgf-art__beam {
  animation: kgf-art-beam 5.2s linear infinite;
}

.kgf-art__twinkle {
  transform-box: fill-box;
  transform-origin: center;
  animation: kgf-art-twinkle 3.2s ease-in-out infinite alternate;
}

.kgf-art__float {
  animation: kgf-art-float 6s ease-in-out infinite alternate;
}

.kgf-art__progress {
  transform-box: fill-box;
  transform-origin: 0 50%;
  animation: kgf-art-progress 9s linear infinite;
}

.kgf-art__floor-ring {
  transform-box: fill-box;
  transform-origin: center;
  opacity: 0;
  animation: kgf-art-floor 4s ease-out infinite;
}

@keyframes kgf-art-ring {
  0% {
    opacity: 0;
    transform: scale(0.8);
  }
  20% {
    opacity: 0.5;
  }
  100% {
    opacity: 0;
    transform: scale(1.18);
  }
}

@keyframes kgf-art-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-art-bar {
  from {
    transform: scaleY(0.38);
  }
  to {
    transform: scaleY(1);
  }
}

@keyframes kgf-art-beam {
  0% {
    opacity: 0;
    transform: translateY(-40px);
  }
  15%,
  85% {
    opacity: 1;
  }
  100% {
    opacity: 0;
    transform: translateY(320px);
  }
}

@keyframes kgf-art-twinkle {
  from {
    opacity: 0.3;
    transform: scale(0.7);
  }
  to {
    opacity: 1;
    transform: scale(1.1);
  }
}

@keyframes kgf-art-float {
  to {
    transform: translateY(-8px);
  }
}

@keyframes kgf-art-progress {
  from {
    transform: scaleX(0.08);
  }
  to {
    transform: scaleX(1);
  }
}

@keyframes kgf-art-floor {
  0% {
    opacity: 0.8;
    transform: scale(0.5);
  }
  100% {
    opacity: 0;
    transform: scale(1.35);
  }
}

@keyframes kgf-art-bob {
  to {
    transform: translateY(-6px);
  }
}

@keyframes kgf-art-sub {
  0%,
  30% {
    opacity: 1;
    border-color: rgba(34, 211, 238, 0.55);
    box-shadow:
      0 0 0 1px rgba(34, 211, 238, 0.16),
      0 10px 28px -12px rgba(34, 211, 238, 0.5);
  }
  36%,
  96% {
    opacity: 0.62;
    border-color: rgba(148, 163, 184, 0.14);
    box-shadow: none;
  }
  100% {
    opacity: 1;
    border-color: rgba(34, 211, 238, 0.55);
    box-shadow:
      0 0 0 1px rgba(34, 211, 238, 0.16),
      0 10px 28px -12px rgba(34, 211, 238, 0.5);
  }
}

@media (max-width: 600px) {
  .kgf-art__chip {
    padding: 5px 11px 5px 8px;
    font-size: var(--kgf-fs-xs);
  }

  .kgf-art__chip--a {
    top: 3%;
    left: 0;
  }

  .kgf-art__chip--b {
    right: 0;
  }

  .kgf-art__subs {
    margin-top: -36px;
  }

  .kgf-art__sub-text {
    font-size: var(--kgf-fs-xs);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-art__ring,
  .kgf-art__floor-ring,
  .kgf-art__beam {
    display: none;
  }

  .kgf-art__orbit,
  .kgf-art__bar,
  .kgf-art__twinkle,
  .kgf-art__float,
  .kgf-art__progress,
  .kgf-art__chip,
  .kgf-art__sub {
    animation: none;
  }

  .kgf-art__sub {
    opacity: 1;
  }
}
</style>
