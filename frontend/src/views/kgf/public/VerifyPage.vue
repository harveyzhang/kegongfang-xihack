<template>
  <div class="kgf-vf" data-testid="verify-page">
    <KgfSpaceBackdrop fixed />

    <header class="kgf-vf__bar">
      <div class="kgf-vf__bar-in">
        <router-link to="/" class="kgf-vf__brand" aria-label="课工坊">
          <img :src="logoUrl" alt="" width="28" height="28" />
          <span>课工坊</span>
        </router-link>
        <span class="kgf-vf__tag">存证核验</span>
      </div>
    </header>

    <main class="kgf-vf__main">
      <!-- 查询失败 -->
      <section v-if="loadError" class="kgf-vf__hero kgf-glass kgf-glow-border" role="alert">
        <span class="kgf-vf__seal is-fail"><KgfIcon name="shieldX" :size="44" :stroke-width="1.6" /></span>
        <h1 class="kgf-vf__verdict">未找到该存证</h1>
        <p class="kgf-vf__sub">存证编号可能有误，或该存证不对外公开。</p>
        <div class="kgf-vf__actions">
          <el-button @click="load">重新查询</el-button>
          <el-button type="primary" class="kgf-btn-grad" @click="router.push('/')">回到首页</el-button>
        </div>
      </section>

      <template v-else>
        <section class="kgf-vf__hero kgf-glass kgf-glow-border" :class="{ 'is-scanning': !done }" aria-live="polite">
          <div class="kgf-vf__seal" :class="[done ? (data?.passed ? 'is-pass' : 'is-fail') : 'is-scan']" data-testid="verify-seal">
            <svg viewBox="0 0 96 96" aria-hidden="true" focusable="false">
              <path class="kgf-vf__shield" d="M48 8L80 20V46C80 66 66 80 48 88C30 80 16 66 16 46V20Z" />
              <path v-if="done && data?.passed" class="kgf-vf__mark" d="M32 49L43 60L65 36" />
              <path v-else-if="done" class="kgf-vf__mark" d="M36 36L60 60M60 36L36 60" />
            </svg>
            <i v-if="!done" class="kgf-vf__scan" aria-hidden="true" />
          </div>
          <template v-if="done && data">
            <h1 class="kgf-vf__verdict" :class="data.passed ? 'is-pass' : 'is-fail'" data-testid="verify-verdict">{{ data.passed ? '核验通过' : '核验未通过' }}</h1>
            <p class="kgf-vf__sub">
              {{ data.passed ? '内容与存证一致，自存证以来没有被改动。' : '内容与存证不一致。' }}
            </p>
            <p v-if="data.courseTitle" class="kgf-vf__course"><KgfIcon name="course" :size="15" />{{ data.courseTitle }}</p>
          </template>
          <template v-else>
            <h1 class="kgf-vf__verdict">正在核验…</h1>
            <p class="kgf-vf__sub">重算内容哈希，逐条校验存证链与数字签名</p>
          </template>
        </section>

        <section v-if="done && data && !data.passed" class="kgf-vf__alert" role="alert" data-testid="verify-fail-note">
          <KgfIcon name="alert" :size="20" />
          <div>
            <strong>内容与存证不一致</strong>
            <p>该课程的内容在存证之后发生了变化，或存证链已被改动，请以原始发布版本为准。下方标红的检查项即为不一致之处。</p>
          </div>
        </section>

        <section class="kgf-vf__card kgf-glass" aria-label="三项核验">
          <h2 class="kgf-vf__h2">三项核验<span>三项全部通过才算通过</span></h2>
          <ol class="kgf-vf__checks">
            <li
              v-for="(c, i) in checkRows"
              :key="c.key"
              class="kgf-vf__check"
              :class="{ 'is-shown': revealed > i, 'is-pass': revealed > i && c.ok, 'is-fail': revealed > i && !c.ok }"
              :data-testid="`check-${c.key}`"
            >
              <span class="kgf-vf__check-icon">
                <KgfIcon v-if="revealed > i" :name="c.ok ? 'check' : 'close'" :size="16" :stroke-width="2.4" />
                <i v-else class="kgf-vf__spinner" aria-hidden="true" />
              </span>
              <div class="kgf-vf__check-text">
                <strong>{{ c.title }}</strong>
                <span>{{ c.desc }}</span>
              </div>
              <span class="kgf-vf__check-state">{{ revealed > i ? (c.ok ? '通过' : '不一致') : '核验中' }}</span>
            </li>
          </ol>
        </section>

        <section v-if="data" class="kgf-vf__card kgf-glass" :class="{ 'is-pending': !done }" aria-label="存证详情">
          <h2 class="kgf-vf__h2">存证详情</h2>
          <dl class="kgf-vf__meta">
            <div>
              <dt>存证编号</dt>
              <dd>#{{ entryId }}</dd>
            </div>
            <div>
              <dt>存证链序号</dt>
              <dd>第 {{ data.entry.seq }} 条</dd>
            </div>
            <div>
              <dt>存证对象</dt>
              <dd>{{ objectLabel }} · {{ data.entry.objectId }}</dd>
            </div>
            <div>
              <dt>存证时间</dt>
              <dd>{{ fmtFullTime(data.entry.createdAt) }}</dd>
            </div>
            <div v-if="data.courseTitle">
              <dt>课程名</dt>
              <dd>{{ data.courseTitle }}</dd>
            </div>
          </dl>

          <ul class="kgf-vf__hashes">
            <li v-for="f in hashRows" :key="f.key" class="kgf-vf__hash">
              <div class="kgf-vf__hash-head">
                <span>{{ f.label }}</span>
                <button type="button" class="kgf-vf__copy" :aria-label="`复制${f.label}`" @click="copy(f.key, f.value)">
                  <KgfIcon :name="copied === f.key ? 'check' : 'copy'" :size="14" />{{ copied === f.key ? '已复制' : '复制' }}
                </button>
              </div>
              <code>{{ f.value || '—' }}</code>
              <small v-if="f.note">{{ f.note }}</small>
            </li>
          </ul>

          <router-link v-if="data.entry.objectType === 'course' && data.entry.objectId" :to="`/p/course/${data.entry.objectId}`" class="kgf-vf__link">
            查看对应的数字人课程<KgfIcon name="arrowRight" :size="16" />
          </router-link>
        </section>
      </template>
    </main>

    <footer class="kgf-vf__foot">
      <p>存证由课工坊签名，只证明内容在存证时刻的状态；任何改动都会让核验失败。</p>
      <p>© 2026 课工坊</p>
    </footer>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import KgfIcon from '@/kgf/KgfIcon.vue';
import KgfSpaceBackdrop from '@/kgf/KgfSpaceBackdrop.vue';
import { getVerify } from '@/api/kgf/course';
import { fmtFullTime } from '@/kgf/course';
import type { VerifyResult } from '@/api/kgf/types';

const route = useRoute();
const router = useRouter();
const entryId = String(route.params.entryId);

const data = ref<VerifyResult | null>(null);
const loadError = ref(false);
const revealed = ref(0);
const copied = ref('');
let timers: ReturnType<typeof setTimeout>[] = [];
let copiedTimer: ReturnType<typeof setTimeout> | undefined;

const done = computed(() => !!data.value && revealed.value >= 4);

const checkRows = computed(() => [
  { key: 'contentHash', title: '内容哈希', desc: '重新计算当前课程内容的 SHA-256，与存证中的内容哈希比对', ok: !!data.value?.checks.contentHash },
  { key: 'chain', title: '存证链', desc: '从第一条存证起重算整条链，逐条核对上下条哈希的衔接', ok: !!data.value?.checks.chain },
  { key: 'signature', title: '数字签名', desc: '用公钥验证存证上的 Ed25519 签名', ok: !!data.value?.checks.signature }
]);

const isGenesis = computed(() => /^0+$/.test(data.value?.entry.prevHash ?? ''));
const hashRows = computed(() => {
  const d = data.value;
  if (!d) return [];
  return [
    { key: 'contentHash', label: '内容哈希（SHA-256）', value: d.entry.contentHash, note: '' },
    { key: 'prevHash', label: '上一条存证哈希', value: d.entry.prevHash, note: isGenesis.value ? '全零表示这是存证链的第一条' : '' },
    { key: 'entryHash', label: '本条存证哈希', value: d.entry.entryHash, note: '' },
    { key: 'signature', label: '数字签名（Base64）', value: d.entry.signature, note: '' },
    { key: 'publicKey', label: '验签公钥（Ed25519，Base64）', value: d.publicKey, note: '' }
  ];
});
const objectLabel = computed(() => ({ course: '课程' })[data.value?.entry.objectType ?? ''] ?? data.value?.entry.objectType ?? '—');

function clearTimers() {
  timers.forEach(clearTimeout);
  timers = [];
}

/** 数据到达后逐项揭示：三项核验依次出结果，最后给出总结论 */
function reveal() {
  clearTimers();
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    revealed.value = 4;
    return;
  }
  [600, 1100, 1600, 2100].forEach((ms, i) => timers.push(setTimeout(() => (revealed.value = i + 1), ms)));
}

async function load() {
  loadError.value = false;
  revealed.value = 0;
  data.value = null;
  try {
    data.value = await getVerify(entryId);
    reveal();
  } catch {
    loadError.value = true;
  }
}

async function copy(key: string, value: string) {
  if (!value) return;
  try {
    await navigator.clipboard.writeText(value);
    copied.value = key;
    clearTimeout(copiedTimer);
    copiedTimer = setTimeout(() => (copied.value = ''), 1600);
  } catch {
    ElMessage.warning('浏览器不允许自动复制，请手动选中复制');
  }
}

onMounted(() => {
  document.title = '存证核验 · 课工坊';
  load();
});

onBeforeUnmount(() => {
  clearTimers();
  clearTimeout(copiedTimer);
  document.title = import.meta.env.VITE_APP_TITLE;
});
</script>

<style scoped>
.kgf-vf {
  position: relative;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  color: var(--kgf-text);
  font-family: var(--kgf-font);
  background: var(--kgf-bg);
  overflow-x: clip;
}

.kgf-vf__bar,
.kgf-vf__main,
.kgf-vf__foot {
  position: relative;
  z-index: 1;
}

.kgf-vf__bar {
  position: sticky;
  top: 0;
  z-index: 20;
  height: 56px;
  background: rgba(9, 13, 27, 0.7);
  border-bottom: 1px solid var(--kgf-border);
  backdrop-filter: blur(18px) saturate(150%);
  -webkit-backdrop-filter: blur(18px) saturate(150%);
}

.kgf-vf__bar::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 1px;
  background: var(--kgf-grad-line);
  opacity: 0.55;
}

.kgf-vf__bar-in {
  display: flex;
  align-items: center;
  justify-content: space-between;
  max-width: 800px;
  height: 100%;
  margin: 0 auto;
  padding: 0 16px;
}

.kgf-vf__brand {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: var(--kgf-text) !important;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.12em;
  border-radius: var(--kgf-radius-md);
}

.kgf-vf__brand img {
  filter: drop-shadow(0 3px 10px rgba(34, 211, 238, 0.35));
}

.kgf-vf__brand:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-vf__tag {
  padding: 4px 12px;
  border: 1px solid rgba(103, 232, 249, 0.3);
  border-radius: var(--kgf-radius-pill);
  background: rgba(34, 211, 238, 0.08);
  color: var(--kgf-cyan-soft);
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  letter-spacing: 0.1em;
}

.kgf-vf__main {
  flex: 1;
  width: 100%;
  max-width: 800px;
  margin: 0 auto;
  padding: 28px 16px 24px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* ---------- 结论区 ---------- */
.kgf-vf__hero {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 36px 24px 30px;
  border-radius: var(--kgf-radius-xl);
  text-align: center;
  overflow: hidden;
}

.kgf-vf__seal {
  --seal-rgb: 34, 211, 238;
  position: relative;
  display: grid;
  place-items: center;
  width: 112px;
  height: 112px;
  margin-bottom: 18px;
  border-radius: 50%;
  color: rgb(var(--seal-rgb));
  background: radial-gradient(closest-side, rgba(var(--seal-rgb), 0.18), rgba(var(--seal-rgb), 0) 100%);
  transition: color var(--kgf-dur-slow) var(--kgf-ease);
}

.kgf-vf__seal::before {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1px solid rgba(var(--seal-rgb), 0.35);
  box-shadow:
    0 0 0 8px rgba(var(--seal-rgb), 0.06),
    0 0 48px -8px rgba(var(--seal-rgb), 0.6);
}

.kgf-vf__seal.is-pass {
  --seal-rgb: 52, 211, 153;
  animation: kgf-vf-pop 600ms var(--kgf-ease) both;
}

.kgf-vf__seal.is-fail {
  --seal-rgb: 251, 113, 133;
  animation: kgf-vf-shake 520ms var(--kgf-ease) both;
}

.kgf-vf__seal svg {
  position: relative;
  width: 70px;
  height: 70px;
  fill: none;
  stroke: currentColor;
  stroke-width: 3.5;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.kgf-vf__shield {
  fill: rgba(var(--seal-rgb), 0.12);
}

.kgf-vf__mark {
  stroke-width: 5;
  stroke-dasharray: 64;
  stroke-dashoffset: 64;
  animation: kgf-vf-draw 520ms 180ms var(--kgf-ease) forwards;
}

.kgf-vf__scan {
  position: absolute;
  inset: -2px;
  border-radius: 50%;
  border: 2px solid transparent;
  border-top-color: var(--kgf-cyan);
  border-right-color: rgba(139, 92, 246, 0.8);
  animation: kgf-vf-spin 1.1s linear infinite;
}

.kgf-vf__verdict {
  margin: 0;
  font-size: 28px;
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--kgf-text);
}

.kgf-vf__verdict.is-pass {
  color: #6ee7b7;
}

.kgf-vf__verdict.is-fail {
  color: #fda4af;
}

.kgf-vf__sub {
  margin: 8px 0 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.7;
  color: var(--kgf-text-secondary);
}

.kgf-vf__course {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  margin: 16px 0 0;
  padding: 7px 14px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid var(--kgf-border-strong);
  background: rgba(255, 255, 255, 0.04);
  color: var(--kgf-text);
  font-size: var(--kgf-fs-sm);
  font-weight: 500;
}

.kgf-vf__actions {
  display: flex;
  gap: 10px;
  margin-top: 20px;
}

.kgf-vf__alert {
  display: flex;
  gap: 14px;
  padding: 16px 18px;
  border-radius: var(--kgf-radius-lg);
  border: 1px solid rgba(251, 113, 133, 0.42);
  background: rgba(251, 113, 133, 0.08);
  color: #fda4af;
  animation: kgf-vf-rise var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-vf__alert strong {
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
}

.kgf-vf__alert p {
  margin: 6px 0 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-secondary);
}

/* ---------- 卡片 ---------- */
.kgf-vf__card {
  padding: 22px 24px 24px;
  border-radius: var(--kgf-radius-xl);
}

.kgf-vf__card.is-pending {
  opacity: 0.55;
}

.kgf-vf__h2 {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0 0 16px;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.04em;
}

.kgf-vf__h2 span {
  font-size: var(--kgf-fs-xs);
  font-weight: 400;
  letter-spacing: 0;
  color: var(--kgf-text-muted);
}

.kgf-vf__checks {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-vf__check {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(255, 255, 255, 0.02);
  transition:
    border-color var(--kgf-dur-slow) var(--kgf-ease),
    background-color var(--kgf-dur-slow) var(--kgf-ease);
}

.kgf-vf__check.is-pass {
  border-color: rgba(52, 211, 153, 0.4);
  background: rgba(52, 211, 153, 0.07);
}

.kgf-vf__check.is-fail {
  border-color: rgba(251, 113, 133, 0.5);
  background: rgba(251, 113, 133, 0.09);
}

.kgf-vf__check-icon {
  display: grid;
  place-items: center;
  flex: 0 0 30px;
  height: 30px;
  border-radius: 50%;
  background: rgba(148, 163, 184, 0.14);
  color: var(--kgf-text-muted);
}

.kgf-vf__check.is-pass .kgf-vf__check-icon {
  background: rgba(52, 211, 153, 0.2);
  color: #6ee7b7;
}

.kgf-vf__check.is-fail .kgf-vf__check-icon {
  background: rgba(251, 113, 133, 0.22);
  color: #fda4af;
}

.kgf-vf__spinner {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 2px solid rgba(148, 163, 184, 0.3);
  border-top-color: var(--kgf-cyan);
  animation: kgf-vf-spin 0.9s linear infinite;
}

.kgf-vf__check-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  flex: 1;
  min-width: 0;
}

.kgf-vf__check-text strong {
  font-size: var(--kgf-fs-md);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-vf__check-text span {
  font-size: var(--kgf-fs-xs);
  line-height: 1.6;
  color: var(--kgf-text-muted);
}

.kgf-vf__check-state {
  flex-shrink: 0;
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  color: var(--kgf-text-muted);
}

.kgf-vf__check.is-pass .kgf-vf__check-state {
  color: #6ee7b7;
}

.kgf-vf__check.is-fail .kgf-vf__check-state {
  color: #fda4af;
}

/* ---------- 详情 ---------- */
.kgf-vf__meta {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 24px;
  margin: 0 0 20px;
}

.kgf-vf__meta dt {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-vf__meta dd {
  margin: 4px 0 0;
  font-size: var(--kgf-fs-md);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text);
  word-break: break-all;
}

.kgf-vf__hashes {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-vf__hash {
  padding: 12px 14px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(7, 11, 22, 0.5);
}

.kgf-vf__hash-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text-secondary);
}

.kgf-vf__copy {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 24px;
  padding: 0 9px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  color: var(--kgf-text-muted);
  font: inherit;
  font-size: var(--kgf-fs-xs);
  font-weight: 400;
  letter-spacing: 0;
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-vf__copy:hover {
  color: var(--kgf-cyan-soft);
  border-color: var(--kgf-border-glow);
}

.kgf-vf__copy:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-vf__hash code {
  display: block;
  font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.7;
  color: var(--kgf-text);
  word-break: break-all;
}

.kgf-vf__hash small {
  display: block;
  margin-top: 6px;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-vf__link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 20px;
  color: var(--kgf-cyan-soft) !important;
  font-size: var(--kgf-fs-sm);
  font-weight: 500;
}

.kgf-vf__link:hover {
  color: #a5f3fc !important;
}

.kgf-vf__foot {
  padding: 8px 16px 28px;
  text-align: center;
  font-size: var(--kgf-fs-xs);
  line-height: 1.8;
  color: var(--kgf-text-faint);
}

.kgf-vf__foot p {
  margin: 0;
}

/* ---------- 动画 ---------- */
@keyframes kgf-vf-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-vf-draw {
  to {
    stroke-dashoffset: 0;
  }
}

@keyframes kgf-vf-pop {
  0% {
    transform: scale(0.82);
    opacity: 0.4;
  }
  60% {
    transform: scale(1.06);
    opacity: 1;
  }
  100% {
    transform: scale(1);
  }
}

@keyframes kgf-vf-shake {
  0%,
  100% {
    transform: translateX(0);
  }
  20% {
    transform: translateX(-7px);
  }
  40% {
    transform: translateX(6px);
  }
  60% {
    transform: translateX(-4px);
  }
  80% {
    transform: translateX(3px);
  }
}

@keyframes kgf-vf-rise {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@media (max-width: 560px) {
  .kgf-vf__main {
    padding-top: 20px;
  }

  .kgf-vf__hero {
    padding: 28px 16px 24px;
  }

  .kgf-vf__verdict {
    font-size: 24px;
  }

  .kgf-vf__card {
    padding: 18px 16px 20px;
  }

  .kgf-vf__meta {
    grid-template-columns: minmax(0, 1fr);
  }

  .kgf-vf__check {
    flex-wrap: wrap;
  }

  .kgf-vf__check-state {
    margin-left: 44px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-vf__seal.is-pass,
  .kgf-vf__seal.is-fail,
  .kgf-vf__alert,
  .kgf-vf__scan,
  .kgf-vf__spinner {
    animation: none;
  }

  .kgf-vf__mark {
    animation: none;
    stroke-dashoffset: 0;
  }
}
</style>
