<template>
  <div class="kgf-pub" :class="{ 'is-playing': playing, 'is-switching': loading && !!course }" :lang="t.htmlLang" data-testid="public-course">
    <KgfSpaceBackdrop fixed />

    <header class="kgf-pub__bar">
      <div class="kgf-pub__bar-in">
        <router-link to="/" class="kgf-pub__brand" aria-label="课工坊">
          <img :src="logoUrl" alt="" width="28" height="28" />
          <span>课工坊</span>
        </router-link>
        <div class="kgf-pub__langs" role="group" :aria-label="t.switchLang" data-testid="lang-switch">
          <button
            v-for="l in availableLangs"
            :key="l"
            type="button"
            class="kgf-pub__lang"
            :class="{ 'is-active': l === lang }"
            :aria-pressed="l === lang"
            :lang="PUB_TEXT[l].htmlLang"
            :data-testid="`lang-${l}`"
            @click="switchLang(l)"
          >
            {{ PUB_TEXT[l].langName[l] }}
          </button>
        </div>
      </div>
    </header>

    <!-- 固定角标：AI 生成内容标识，滚动与切换时始终可见 -->
    <div v-if="course" class="kgf-pub__ai" role="note" data-testid="ai-badge"><KgfIcon name="ai" :size="14" /><span>{{ aiLabel }}</span></div>

    <!-- 加载 -->
    <main v-if="loading && !course" class="kgf-pub__main" aria-busy="true" :aria-label="t.loading">
      <div class="kgf-pub__stage-col"><div class="kgf-pub__sk-stage" /></div>
      <div class="kgf-pub__content-col">
        <i class="kgf-pub__sk kgf-pub__sk--title" /><i class="kgf-pub__sk" /><i class="kgf-pub__sk kgf-pub__sk--short" />
        <div class="kgf-pub__sk-tabs"><i /><i /><i /></div>
      </div>
    </main>

    <!-- 不存在 / 未发布 -->
    <main v-else-if="failed || !course" class="kgf-pub__empty">
      <div class="kgf-pub__empty-card kgf-glass kgf-glow-border" role="alert">
        <span class="kgf-pub__empty-icon"><KgfIcon name="course" :size="26" /></span>
        <h1>{{ t.notFound }}</h1>
        <p>{{ t.notFoundHint }}</p>
        <div class="kgf-pub__empty-actions">
          <el-button @click="load()">{{ t.retry }}</el-button>
          <el-button type="primary" class="kgf-btn-grad" @click="router.push('/')">{{ t.backHome }}</el-button>
        </div>
      </div>
    </main>

    <main v-else class="kgf-pub__main">
      <section class="kgf-pub__stage-col" aria-label="数字人讲师">
        <div ref="stageEl" class="kgf-stage" :class="{ 'is-playing': playing }">
          <div class="kgf-stage__aura" aria-hidden="true" />
          <div class="kgf-stage__ring" aria-hidden="true" />
          <div class="kgf-stage__frame">
            <img v-if="course.avatarUrl && !avatarBroken" :src="course.avatarUrl" :alt="t.aiBadge" class="kgf-stage__img" @error="avatarBroken = true" />
            <div v-else class="kgf-stage__fallback" aria-hidden="true"><img :src="avatarFallback" alt="" /></div>
            <div class="kgf-stage__shade" aria-hidden="true" />
            <button v-if="!playing" type="button" class="kgf-stage__play" :aria-label="ended ? t.replay : t.play" data-testid="stage-play" @click="togglePlay()">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8.2 5.3v13.4c0 .5.5.8.9.5l10.4-6.7c.4-.3.4-.8 0-1.1L9.1 4.8c-.4-.3-.9 0-.9.5z" /></svg>
            </button>
            <p :key="overlayKey" class="kgf-stage__sub" :class="{ 'is-hint': !showingSubtitle }" data-testid="subtitle">{{ overlayText }}</p>
          </div>
        </div>

        <div class="kgf-player kgf-glass">
          <div class="kgf-player__time">
            <span class="kgf-player__t">{{ fmtTime(currentMs) }}</span>
            <input
              class="kgf-player__range"
              type="range"
              min="0"
              :max="Math.max(durationMs, 1)"
              step="100"
              :value="currentMs"
              :style="{ '--p': `${progressPct}%` }"
              :aria-label="t.seek"
              :disabled="!current?.audioUrl"
              @input="onSeek"
            />
            <span class="kgf-player__t">{{ fmtTime(durationMs) }}</span>
          </div>
          <div class="kgf-player__btns">
            <button type="button" class="kgf-player__skip" :aria-label="t.prev" :disabled="idx <= 0" @click="selectLesson(idx - 1, playing)"><KgfIcon name="skipPrev" :size="22" /></button>
            <button type="button" class="kgf-player__main" :aria-label="playing ? t.pause : ended ? t.replay : t.play" :disabled="!current?.audioUrl" data-testid="player-toggle" @click="togglePlay()">
              <svg v-if="playing" viewBox="0 0 24 24" aria-hidden="true"><rect x="6.5" y="5" width="4" height="14" rx="1.2" /><rect x="13.5" y="5" width="4" height="14" rx="1.2" /></svg>
              <svg v-else viewBox="0 0 24 24" aria-hidden="true"><path d="M8.2 5.3v13.4c0 .5.5.8.9.5l10.4-6.7c.4-.3.4-.8 0-1.1L9.1 4.8c-.4-.3-.9 0-.9.5z" /></svg>
            </button>
            <button type="button" class="kgf-player__skip" :aria-label="t.next" :disabled="idx >= course.lessons.length - 1" @click="selectLesson(idx + 1, playing)"><KgfIcon name="skipNext" :size="22" /></button>
          </div>
        </div>
      </section>

      <section class="kgf-pub__content-col">
        <h1 class="kgf-pub__title" data-testid="course-title">{{ tidy(course.title) }}</h1>
        <p v-if="course.summary" class="kgf-pub__summary">{{ tidy(course.summary) }}</p>
        <p class="kgf-pub__meta">
          <span>{{ t.lessonCount(course.lessons.length) }}</span>
          <i aria-hidden="true" />
          <span>{{ t.totalTime }} {{ fmtTime(totalMs) }}</span>
        </p>

        <div class="kgf-tabs" role="tablist" :aria-label="t.lessonCount(course.lessons.length)">
          <button
            v-for="(l, i) in course.lessons"
            :key="l.seq"
            type="button"
            role="tab"
            class="kgf-tab"
            :class="{ 'is-active': i === idx }"
            :aria-selected="i === idx"
            :data-testid="`lesson-tab-${i}`"
            @click="selectLesson(i, playing)"
          >
            <span class="kgf-tab__no">{{ t.lessonN(l.seq) }}<em>{{ fmtTime(l.durationMs) }}</em></span>
            <span class="kgf-tab__title">{{ tidy(l.title) }}</span>
          </button>
        </div>

        <section class="kgf-trans kgf-glass" :aria-label="t.transcript">
          <header class="kgf-trans__head">
            <span class="kgf-trans__label"><KgfIcon name="list" :size="16" />{{ t.transcript }}</span>
            <span class="kgf-trans__lesson">{{ tidy(current?.title ?? '') }}</span>
          </header>
          <ol v-if="subs.length" ref="transEl" class="kgf-trans__list">
            <li v-for="(s, i) in subs" :key="i" :data-i="i" class="kgf-trans__line" :class="{ 'is-active': i === activeSub, 'is-past': i < activeSub }" @click="seekTo(s.startMs)">
              <span class="kgf-trans__t">{{ fmtTime(s.startMs) }}</span>
              <span class="kgf-trans__x">{{ tidy(s.text) }}</span>
            </li>
          </ol>
          <p v-else-if="current?.script" class="kgf-trans__script">{{ tidy(current.script) }}</p>
          <p v-else class="kgf-trans__empty">{{ t.noSubtitle }}</p>
        </section>

        <footer class="kgf-pub__foot">
          <div v-if="course.ledgerEntryId" class="kgf-ledger kgf-glass">
            <span class="kgf-ledger__icon"><KgfIcon name="evidence" :size="20" /></span>
            <div class="kgf-ledger__txt">
              <strong>{{ t.ledgerTitle }} · {{ t.ledgerNo(course.ledgerEntryId) }}</strong>
              <span>{{ t.ledgerHint }}</span>
            </div>
            <router-link :to="`/p/verify/${course.ledgerEntryId}`" class="kgf-ledger__link" data-testid="ledger-link">{{ t.verify }}<KgfIcon name="arrowRight" :size="15" /></router-link>
          </div>
          <p class="kgf-pub__copy">© 2026 课工坊</p>
        </footer>
      </section>
    </main>

    <BackgroundMusicPlayer v-if="course?.backgroundMusicUrl" :src="course.backgroundMusicUrl" :volume="course.backgroundMusicVolume ?? 0.2" :playing="playing && !loading" :lang="lang" />
    <CourseQaPanel v-if="course" :course-id="courseId" :lang="lang" @interacting="audioEl?.pause()" />

    <!-- 常驻购买条 -->
    <div v-if="course" class="kgf-buy">
      <div class="kgf-buy__in">
        <div class="kgf-buy__price">
          <span>{{ t.price }}</span>
          <b>{{ fmtFen(course.priceFen) }}</b>
        </div>
        <el-button type="primary" size="large" class="kgf-btn-grad kgf-buy__btn" data-testid="buy-btn" @click="buyOpen = true"><KgfIcon name="cart" :size="18" />{{ t.buy }}</el-button>
      </div>
    </div>

    <audio
      ref="audioEl"
      :src="current?.audioUrl || undefined"
      preload="auto"
      @play="onPlay"
      @pause="onPause"
      @ended="onEnded"
      @timeupdate="onTime"
      @loadedmetadata="onMeta"
      @error="onAudioError"
    />

    <el-dialog v-model="buyOpen" :title="t.buyTitle" width="min(92vw, 460px)" align-center append-to-body class="kgf-pub-dialog">
      <p class="kgf-pub-dialog__lead">{{ t.buyLead }}</p>
      <ol class="kgf-pub-dialog__steps">
        <li v-for="(s, i) in t.buySteps" :key="i"><span>{{ i + 1 }}</span>{{ s }}</li>
      </ol>
      <p class="kgf-pub-dialog__note">{{ t.buyNote }}</p>
      <template #footer>
        <el-button type="primary" class="kgf-btn-grad" @click="buyOpen = false">{{ t.buyOk }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import logoUrl from '@/assets/logo/kgf-logo.svg';
import avatarFallback from '@/assets/images/kgf-avatar.svg';
import KgfIcon from '@/kgf/KgfIcon.vue';
import KgfSpaceBackdrop from '@/kgf/KgfSpaceBackdrop.vue';
import { getPublicCourse, trackPublicClick } from '@/api/kgf/course';
import { fmtDuration, fmtFen, tidyCjk } from '@/kgf/course';
import type { PublicCourse } from '@/api/kgf/types';
import { PUB_TEXT, parsePubLang, type PubLang } from './i18n';
import CourseQaPanel from './CourseQaPanel.vue';
import BackgroundMusicPlayer from './BackgroundMusicPlayer.vue';

const route = useRoute();
const router = useRouter();
const courseId = String(route.params.id);

const lang = ref<PubLang>(parsePubLang(route.query.lang));
const t = computed(() => PUB_TEXT[lang.value]);
const course = ref<PublicCourse | null>(null);
const loading = ref(true);
const failed = ref(false);
const avatarBroken = ref(false);
const buyOpen = ref(false);

const idx = ref(0);
const playing = ref(false);
const ended = ref(false);
const finishedAll = ref(false);
const hasStarted = ref(false);
const audioError = ref(false);
const currentMs = ref(0);
const durationMs = ref(0);

const audioEl = ref<HTMLAudioElement>();
const stageEl = ref<HTMLElement>();
const transEl = ref<HTMLElement>();

const availableLangs = computed<PubLang[]>(() => (course.value?.langs as PubLang[] | undefined) ?? ['zh', 'en', 'ja']);
const aiLabel = computed(() => (lang.value === 'zh' ? course.value?.aiLabel || t.value.aiBadge : t.value.aiBadge));
const current = computed(() => course.value?.lessons[idx.value]);
const subs = computed(() => current.value?.subtitles ?? []);
const totalMs = computed(() => (course.value?.lessons ?? []).reduce((sum, l) => sum + l.durationMs, 0));
const progressPct = computed(() => (durationMs.value > 0 ? Math.min(100, (currentMs.value / durationMs.value) * 100) : 0));

const fmtTime = (ms: number) => fmtDuration(ms);
/** 中日文显示时把半角标点规整为全角；英文原样 */
const tidy = (text: string) => (lang.value === 'en' ? text : tidyCjk(text));

/** 字幕同步：取已开始的最后一句，句间空隙保持上一句，避免闪烁 */
const activeSub = computed(() => {
  const list = subs.value;
  const now = currentMs.value;
  let found = -1;
  for (let i = 0; i < list.length; i++) {
    if (list[i].startMs <= now) found = i;
    else break;
  }
  return found;
});

const showingSubtitle = computed(() => !audioError.value && !!current.value?.audioUrl && activeSub.value >= 0 && (playing.value || currentMs.value > 0));
const overlayText = computed(() => {
  if (audioError.value) return t.value.audioError;
  if (!current.value?.audioUrl) return t.value.audioMissing;
  if (showingSubtitle.value) return tidy(subs.value[activeSub.value].text);
  if (finishedAll.value) return t.value.finished;
  return hasStarted.value ? '' : t.value.tapToPlay;
});
const overlayKey = computed(() => `${idx.value}-${showingSubtitle.value ? activeSub.value : 'hint'}`);

/* ------------------------------------------------------------------ 数据 */

async function load(resetLesson = true): Promise<boolean> {
  loading.value = true;
  failed.value = false;
  try {
    const data = await getPublicCourse(courseId, lang.value);
    course.value = data;
    if (resetLesson || idx.value >= data.lessons.length) idx.value = 0;
    durationMs.value = data.lessons[idx.value]?.durationMs ?? 0;
    document.title = `${tidyCjk(data.title)} · 课工坊`;
    if (!data.langs.includes(lang.value)) lang.value = data.langs[0] as PubLang;
    return true;
  } catch {
    failed.value = !course.value;
    return false;
  } finally {
    loading.value = false;
  }
}

async function switchLang(l: PubLang) {
  if (l === lang.value) return;
  const prev = lang.value;
  resetPlayback();
  lang.value = l;
  router.replace({ query: { ...route.query, lang: l } });
  // 新语言加载失败时退回原语言，避免界面文案与课程内容语言不一致
  if (!(await load(false)) && course.value) {
    lang.value = prev;
    router.replace({ query: { ...route.query, lang: prev } });
  }
}

/* ------------------------------------------------------------------ 音频与音量光环（Web Audio AnalyserNode） */

let ctx: AudioContext | null = null;
let analyser: AnalyserNode | null = null;
let buf: Uint8Array<ArrayBuffer> | null = null;
let graphFailed = false;
let raf = 0;
let vol = 0;

function ensureGraph() {
  const el = audioEl.value;
  if (ctx || graphFailed || !el) return;
  try {
    const Ctor = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    ctx = new Ctor();
    const source = ctx.createMediaElementSource(el);
    analyser = ctx.createAnalyser();
    analyser.fftSize = 512;
    analyser.smoothingTimeConstant = 0.8;
    source.connect(analyser);
    analyser.connect(ctx.destination);
    buf = new Uint8Array(new ArrayBuffer(analyser.fftSize));
  } catch {
    graphFailed = true;
    ctx = null;
    analyser = null;
  }
}

function frame(now: number) {
  let level = 0;
  if (playing.value) {
    if (analyser && buf) {
      analyser.getByteTimeDomainData(buf);
      let sum = 0;
      for (let i = 0; i < buf.length; i++) {
        const v = (buf[i] - 128) / 128;
        sum += v * v;
      }
      level = Math.min(1, Math.sqrt(sum / buf.length) * 3.6);
    } else {
      // 浏览器不支持 Web Audio 时的兜底：平滑起伏
      level = 0.3 + 0.2 * Math.sin(now / 210) * Math.sin(now / 530);
    }
  }
  vol += (level - vol) * (level > vol ? 0.55 : 0.1);
  stageEl.value?.style.setProperty('--vol', vol.toFixed(3));
  if (playing.value || vol > 0.012) {
    raf = requestAnimationFrame(frame);
  } else {
    vol = 0;
    stageEl.value?.style.setProperty('--vol', '0');
    raf = 0;
  }
}

const startLoop = () => {
  if (!raf) raf = requestAnimationFrame(frame);
};

async function togglePlay(forcePlay = false) {
  const a = audioEl.value;
  if (!a || !current.value?.audioUrl) return;
  if (!a.paused && !forcePlay) {
    a.pause();
    return;
  }
  if (ended.value && !forcePlay) {
    a.currentTime = 0;
    currentMs.value = 0;
  }
  ensureGraph();
  try {
    await ctx?.resume();
    audioError.value = false;
    await a.play();
  } catch (err) {
    // 自动切换下一节时被浏览器拦截不算错误；用户主动点击失败才提示
    if (!forcePlay) audioError.value = true;
    console.warn('[kgf] 播放失败', err);
  }
}

const onPlay = () => {
  playing.value = true;
  hasStarted.value = true;
  ended.value = false;
  finishedAll.value = false;
  startLoop();
};
const onPause = () => {
  playing.value = false;
};
const onTime = () => {
  const a = audioEl.value;
  if (a) currentMs.value = Math.round(a.currentTime * 1000);
};
const onMeta = () => {
  const a = audioEl.value;
  if (a && Number.isFinite(a.duration) && a.duration > 0) durationMs.value = Math.round(a.duration * 1000);
};
const onAudioError = () => {
  if (current.value?.audioUrl) {
    audioError.value = true;
  }
};
function onEnded() {
  playing.value = false;
  ended.value = true;
  if (course.value && idx.value < course.value.lessons.length - 1) {
    selectLesson(idx.value + 1, true);
  } else {
    finishedAll.value = true;
  }
}

function selectLesson(i: number, autoplay = false) {
  const lessons = course.value?.lessons;
  if (!lessons || i < 0 || i >= lessons.length) return;
  idx.value = i;
  currentMs.value = 0;
  durationMs.value = lessons[i].durationMs;
  ended.value = false;
  finishedAll.value = false;
  audioError.value = false;
  nextTick(() => {
    if (audioEl.value) audioEl.value.currentTime = 0;
    if (autoplay) void togglePlay(true);
  });
}

function seekTo(ms: number) {
  const a = audioEl.value;
  if (!a || !current.value?.audioUrl) return;
  a.currentTime = ms / 1000;
  currentMs.value = ms;
  if (a.paused) void togglePlay(true);
}

const onSeek = (e: Event) => {
  const a = audioEl.value;
  const ms = Number((e.target as HTMLInputElement).value);
  currentMs.value = ms;
  if (a) a.currentTime = ms / 1000;
};

function resetPlayback() {
  audioEl.value?.pause();
  playing.value = false;
  ended.value = false;
  finishedAll.value = false;
  hasStarted.value = false;
  audioError.value = false;
  currentMs.value = 0;
}

// 字幕行随播放滚动到面板中部（只滚动面板自身，不带动页面）
watch(activeSub, async (i) => {
  if (i < 0) return;
  await nextTick();
  const box = transEl.value;
  const el = box?.querySelector<HTMLElement>(`[data-i="${i}"]`);
  if (!box || !el) return;
  box.scrollTo({ top: Math.max(0, el.offsetTop - box.clientHeight / 2 + el.clientHeight / 2), behavior: 'smooth' });
});

/** 达人推广链接（?ref=追踪码）：同一浏览器会话只上报一次点击；失败不影响观看 */
function trackRef() {
  const code = typeof route.query.ref === 'string' ? route.query.ref.trim() : '';
  if (!code) return;
  const doneKey = `kgf_track_${code}`;
  if (sessionStorage.getItem(doneKey)) return;
  let sid = sessionStorage.getItem('kgf_session_id');
  if (!sid) {
    sid = (crypto.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`).slice(0, 64);
    sessionStorage.setItem('kgf_session_id', sid);
  }
  trackPublicClick(code, sid)
    .then(() => sessionStorage.setItem(doneKey, '1'))
    .catch((err) => console.warn('[kgf] 推广点击上报失败', err));
}

onMounted(() => {
  load();
  trackRef();
});

onBeforeUnmount(() => {
  if (raf) cancelAnimationFrame(raf);
  audioEl.value?.pause();
  ctx?.close().catch(() => undefined);
  document.title = import.meta.env.VITE_APP_TITLE;
});
</script>

<style scoped>
.kgf-pub {
  --vol: 0;
  position: relative;
  min-height: 100%;
  padding-bottom: calc(96px + env(safe-area-inset-bottom));
  color: var(--kgf-text);
  font-family: var(--kgf-font);
  background: var(--kgf-bg);
  overflow-x: clip;
}

.kgf-pub:lang(ja) {
  font-family: 'Hiragino Sans', 'Hiragino Kaku Gothic ProN', 'Yu Gothic', 'Meiryo', var(--kgf-font);
}

.kgf-pub:lang(en) {
  font-family: 'Inter', system-ui, -apple-system, 'Segoe UI', var(--kgf-font);
}

.kgf-pub__bar,
.kgf-pub__main,
.kgf-pub__empty,
.kgf-buy {
  position: relative;
  z-index: 1;
}

/* ---------- 顶栏 ---------- */
.kgf-pub__bar {
  position: sticky;
  top: 0;
  z-index: 25;
  height: 56px;
  background: rgba(9, 13, 27, 0.7);
  border-bottom: 1px solid var(--kgf-border);
  backdrop-filter: blur(18px) saturate(150%);
  -webkit-backdrop-filter: blur(18px) saturate(150%);
}

.kgf-pub__bar::after {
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

.kgf-pub__bar-in {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  max-width: 1120px;
  height: 100%;
  margin: 0 auto;
  padding: 0 16px;
}

.kgf-pub__brand {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: var(--kgf-text) !important;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.12em;
  border-radius: var(--kgf-radius-md);
}

.kgf-pub__brand img {
  filter: drop-shadow(0 3px 10px rgba(34, 211, 238, 0.35));
}

.kgf-pub__brand:focus-visible,
.kgf-pub__lang:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-pub__langs {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--kgf-border-strong);
  border-radius: var(--kgf-radius-pill);
  background: rgba(255, 255, 255, 0.04);
}

.kgf-pub__lang {
  height: 28px;
  padding: 0 12px;
  border: 0;
  border-radius: var(--kgf-radius-pill);
  background: transparent;
  color: var(--kgf-text-muted);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-pub__lang:hover {
  color: var(--kgf-text);
}

.kgf-pub__lang.is-active {
  color: var(--kgf-text-on-accent);
  font-weight: 600;
  background: var(--kgf-grad);
  box-shadow: 0 4px 14px -6px rgba(34, 211, 238, 0.7);
}

/* ---------- 固定角标 ---------- */
.kgf-pub__ai {
  position: fixed;
  z-index: 30;
  top: 66px;
  left: max(12px, calc((100vw - 1120px) / 2 + 12px));
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 12px 0 10px;
  border-radius: var(--kgf-radius-pill);
  border: 1px solid rgba(167, 139, 250, 0.55);
  background: rgba(9, 13, 27, 0.74);
  color: #ddd6fe;
  font-size: var(--kgf-fs-xs);
  font-weight: 500;
  letter-spacing: 0.02em;
  white-space: nowrap;
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  box-shadow: 0 6px 20px -8px rgba(139, 92, 246, 0.8);
  pointer-events: none;
}

/* ---------- 版面 ---------- */
.kgf-pub__main {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 22px;
  max-width: 1120px;
  margin: 0 auto;
  padding: 16px 16px 8px;
  transition: opacity var(--kgf-dur) var(--kgf-ease);
}

.is-switching .kgf-pub__main {
  opacity: 0.55;
}

.kgf-pub__stage-col {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}

.kgf-pub__content-col {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

/* ---------- 数字人舞台 ---------- */
.kgf-stage {
  --vol: 0;
  position: relative;
  /* 宽度同时受视口高度约束，保证舞台、播放器与购买条在一屏内放得下 */
  width: min(100%, 380px, max(220px, calc((100vh - 336px) * 0.75)));
  aspect-ratio: 3 / 4;
  margin: 8px auto 6px;
}

.kgf-stage__aura {
  position: absolute;
  inset: -14% -18%;
  border-radius: 50%;
  background: radial-gradient(closest-side, rgba(34, 211, 238, 0.46), rgba(139, 92, 246, 0.32) 52%, rgba(139, 92, 246, 0) 74%);
  opacity: calc(0.16 + var(--vol) * 0.8);
  transform: scale(calc(0.94 + var(--vol) * 0.16));
  will-change: transform, opacity;
  pointer-events: none;
  animation: kgf-aura-idle 5.6s var(--kgf-ease-in-out) infinite;
}

.kgf-stage.is-playing .kgf-stage__aura {
  animation: none;
}

.kgf-stage__ring {
  position: absolute;
  inset: -4px;
  border-radius: 34px;
  overflow: hidden;
  background: rgba(139, 92, 246, 0.2);
  transform: scale(calc(1 + var(--vol) * 0.032));
  will-change: transform;
}

.kgf-stage__ring::before {
  content: '';
  position: absolute;
  inset: -60%;
  background: conic-gradient(from 0deg, rgba(34, 211, 238, 0) 0deg, rgba(34, 211, 238, 0.95) 70deg, rgba(139, 92, 246, 0.95) 140deg, rgba(139, 92, 246, 0) 205deg, rgba(34, 211, 238, 0) 360deg);
  opacity: calc(0.5 + var(--vol) * 0.5);
  animation: kgf-ring-spin 12s linear infinite;
}

.kgf-stage.is-playing .kgf-stage__ring::before {
  animation-duration: 4.6s;
}

.kgf-stage__ring::after {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 31px;
  background: var(--kgf-bg);
}

.kgf-stage__frame {
  position: absolute;
  inset: 0;
  border-radius: 30px;
  overflow: hidden;
  background: linear-gradient(180deg, #172142, #0e1528);
  box-shadow: 0 24px 60px -24px rgba(0, 0, 0, 0.9);
}

.kgf-stage__img,
.kgf-stage__fallback img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 50% 16%;
  transform-origin: 50% 100%;
  animation: kgf-breathe 5.4s var(--kgf-ease-in-out) infinite;
}

.kgf-stage__fallback {
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
}

.kgf-stage__fallback img {
  width: 62%;
  height: auto;
  opacity: 0.85;
}

/* 三档口型提示：公开页没有逐帧数字人视频时，用轻量嘴型层随音量变化同步。 */
.kgf-stage__mouth {
  position: absolute;
  z-index: 2;
  left: 50%;
  top: 43%;
  width: 26px;
  height: 8px;
  border: 1px solid rgba(255, 225, 232, 0.72);
  border-radius: 50%;
  background: rgba(164, 46, 84, 0.78);
  box-shadow: 0 0 10px rgba(244, 114, 182, 0.34);
  opacity: 0;
  transform: translateX(-50%) scale(0.16, 0.4);
  transform-origin: 50% 50%;
  transition:
    opacity 90ms linear,
    transform 90ms ease-out;
  pointer-events: none;
}

.kgf-stage__mouth.is-half {
  opacity: 0.72;
  transform: translateX(-50%) scale(0.72, 0.86);
}

.kgf-stage__mouth.is-open {
  opacity: 0.9;
  transform: translateX(-50%) scale(1, 1.45);
}

.kgf-stage__shade {
  position: absolute;
  inset: 0;
  background: linear-gradient(to top, rgba(7, 11, 22, 0.92) 0%, rgba(7, 11, 22, 0.55) 26%, rgba(7, 11, 22, 0) 52%);
  pointer-events: none;
}

.kgf-stage__play {
  position: absolute;
  left: 50%;
  top: 46%;
  display: grid;
  place-items: center;
  width: 72px;
  height: 72px;
  margin: -36px 0 0 -36px;
  padding: 0 0 0 4px;
  border: 0;
  border-radius: 50%;
  background-image: var(--kgf-grad);
  color: var(--kgf-text-on-accent);
  cursor: pointer;
  box-shadow:
    0 0 0 8px rgba(34, 211, 238, 0.18),
    0 16px 36px -10px rgba(34, 211, 238, 0.85);
  transition: transform var(--kgf-dur) var(--kgf-ease);
  animation: kgf-play-pulse 2.4s var(--kgf-ease-in-out) infinite;
}

.kgf-stage__play svg {
  width: 30px;
  height: 30px;
  fill: currentColor;
  stroke: none;
}

.kgf-stage__play:hover {
  transform: scale(1.07);
}

.kgf-stage__play:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-stage__sub {
  position: absolute;
  left: 14px;
  right: 14px;
  bottom: 16px;
  margin: 0;
  text-align: center;
  font-size: 17px;
  font-weight: 500;
  line-height: 1.6;
  color: #fff;
  text-shadow:
    0 1px 2px rgba(0, 0, 0, 0.9),
    0 0 18px rgba(0, 0, 0, 0.7);
  display: -webkit-box;
  -webkit-line-clamp: 4;
  line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
  animation: kgf-sub-in var(--kgf-dur-slow) var(--kgf-ease) both;
}

.kgf-stage__sub.is-hint {
  font-size: var(--kgf-fs-sm);
  font-weight: 400;
  letter-spacing: 0.04em;
  color: rgba(230, 234, 245, 0.78);
}

/* ---------- 播放器 ---------- */
.kgf-player {
  width: min(100%, 420px);
  margin: 0 auto;
  padding: 14px 18px 16px;
  border-radius: var(--kgf-radius-xl);
}

.kgf-player__time {
  display: flex;
  align-items: center;
  gap: 12px;
}

.kgf-player__t {
  min-width: 36px;
  font-size: var(--kgf-fs-xs);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-player__t:last-child {
  text-align: right;
}

.kgf-player__range {
  --p: 0%;
  flex: 1;
  height: 20px;
  margin: 0;
  background: transparent;
  cursor: pointer;
  -webkit-appearance: none;
  appearance: none;
}

.kgf-player__range:disabled {
  cursor: default;
  opacity: 0.5;
}

.kgf-player__range::-webkit-slider-runnable-track {
  height: 5px;
  border-radius: 5px;
  background: linear-gradient(90deg, #22d3ee 0%, #8b5cf6 var(--p), rgba(148, 163, 184, 0.22) var(--p));
}

.kgf-player__range::-moz-range-track {
  height: 5px;
  border-radius: 5px;
  background: rgba(148, 163, 184, 0.22);
}

.kgf-player__range::-moz-range-progress {
  height: 5px;
  border-radius: 5px;
  background: linear-gradient(90deg, #22d3ee, #8b5cf6);
}

.kgf-player__range::-webkit-slider-thumb {
  width: 14px;
  height: 14px;
  margin-top: -4.5px;
  border: 0;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 0 0 4px rgba(34, 211, 238, 0.25);
  -webkit-appearance: none;
  appearance: none;
}

.kgf-player__range::-moz-range-thumb {
  width: 14px;
  height: 14px;
  border: 0;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 0 0 4px rgba(34, 211, 238, 0.25);
}

.kgf-player__range:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
  border-radius: 6px;
}

.kgf-player__btns {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 26px;
  margin-top: 8px;
}

.kgf-player__skip {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--kgf-text-secondary);
  cursor: pointer;
  transition:
    color var(--kgf-dur-fast) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-player__skip:hover:not(:disabled) {
  color: var(--kgf-text);
  background: var(--kgf-surface-strong);
}

.kgf-player__skip:disabled {
  opacity: 0.3;
  cursor: default;
}

.kgf-player__main {
  display: grid;
  place-items: center;
  width: 60px;
  height: 60px;
  border: 0;
  border-radius: 50%;
  background-image: var(--kgf-grad);
  color: var(--kgf-text-on-accent);
  cursor: pointer;
  box-shadow: 0 12px 28px -10px rgba(34, 211, 238, 0.75);
  transition:
    transform var(--kgf-dur-fast) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-player__main svg {
  width: 26px;
  height: 26px;
  fill: currentColor;
  stroke: none;
}

.kgf-player__main:hover:not(:disabled) {
  box-shadow: 0 14px 32px -8px rgba(139, 92, 246, 0.8);
}

.kgf-player__main:active:not(:disabled) {
  transform: scale(0.95);
}

.kgf-player__main:disabled {
  opacity: 0.45;
  cursor: default;
}

.kgf-player__skip:focus-visible,
.kgf-player__main:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

/* ---------- 内容栏 ---------- */
.kgf-pub__title {
  margin: 4px 0 0;
  font-size: var(--kgf-fs-2xl);
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.01em;
  color: var(--kgf-text);
}

.kgf-pub__summary {
  margin: 10px 0 0;
  font-size: var(--kgf-fs-md);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
}

.kgf-pub__meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 12px 0 0;
  font-size: var(--kgf-fs-xs);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-muted);
}

.kgf-pub__meta i {
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background: var(--kgf-text-faint);
}

.kgf-tabs {
  display: flex;
  gap: 10px;
  margin: 20px -16px 0;
  padding: 2px 16px 6px;
  overflow-x: auto;
  scroll-snap-type: x proximity;
  scroll-padding: 0 16px;
  scrollbar-width: none;
}

.kgf-tabs::-webkit-scrollbar {
  display: none;
}

.kgf-tab {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: 0 0 auto;
  width: 168px;
  padding: 11px 14px 12px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-lg);
  background: var(--kgf-surface);
  color: var(--kgf-text-secondary);
  font: inherit;
  text-align: left;
  cursor: pointer;
  scroll-snap-align: start;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-tab:hover {
  border-color: var(--kgf-border-strong);
}

.kgf-tab.is-active {
  color: var(--kgf-text);
  border-color: rgba(103, 232, 249, 0.5);
  background: linear-gradient(135deg, rgba(34, 211, 238, 0.14), rgba(139, 92, 246, 0.14));
  box-shadow: 0 8px 24px -12px rgba(34, 211, 238, 0.55);
}

.kgf-tab:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-tab__no {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--kgf-text-muted);
}

.kgf-tab.is-active .kgf-tab__no {
  color: var(--kgf-cyan-soft);
}

.kgf-tab__no em {
  font-style: normal;
  font-weight: 400;
  letter-spacing: 0;
  font-variant-numeric: tabular-nums;
}

.kgf-tab__title {
  font-size: var(--kgf-fs-md);
  font-weight: 500;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* ---------- 字幕面板 ---------- */
.kgf-trans {
  margin-top: 14px;
  padding: 14px 6px 8px 16px;
  border-radius: var(--kgf-radius-xl);
}

.kgf-trans__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 10px 10px 0;
  border-bottom: 1px solid var(--kgf-border);
}

.kgf-trans__label {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--kgf-text-secondary);
}

.kgf-trans__lesson {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-trans__list {
  position: relative;
  max-height: 300px;
  margin: 0;
  padding: 8px 10px 8px 0;
  overflow-y: auto;
  list-style: none;
  scrollbar-width: thin;
}

.kgf-trans__line {
  display: flex;
  gap: 12px;
  padding: 9px 12px;
  border-radius: var(--kgf-radius-md);
  border-left: 2px solid transparent;
  color: var(--kgf-text-muted);
  cursor: pointer;
  transition:
    color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-trans__line:hover {
  background: rgba(255, 255, 255, 0.04);
}

.kgf-trans__line.is-past {
  color: var(--kgf-text-secondary);
}

.kgf-trans__line.is-active {
  color: var(--kgf-text);
  border-left-color: var(--kgf-cyan);
  background: linear-gradient(90deg, rgba(34, 211, 238, 0.14), rgba(139, 92, 246, 0.05));
}

.kgf-trans__t {
  flex: 0 0 34px;
  padding-top: 2px;
  font-size: var(--kgf-fs-xs);
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text-faint);
}

.kgf-trans__line.is-active .kgf-trans__t {
  color: var(--kgf-cyan-soft);
}

.kgf-trans__x {
  font-size: 15px;
  line-height: 1.75;
}

.kgf-trans__script,
.kgf-trans__empty {
  margin: 0;
  padding: 12px 10px 8px 0;
  font-size: 15px;
  line-height: 1.85;
  color: var(--kgf-text-secondary);
  white-space: pre-wrap;
}

.kgf-trans__empty {
  color: var(--kgf-text-muted);
}

/* ---------- 页脚 ---------- */
.kgf-pub__foot {
  margin-top: 20px;
}

.kgf-ledger {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  border-radius: var(--kgf-radius-lg);
}

.kgf-ledger__icon {
  display: grid;
  place-items: center;
  flex: 0 0 40px;
  height: 40px;
  border-radius: 12px;
  color: #6ee7b7;
  background: rgba(52, 211, 153, 0.1);
  border: 1px solid rgba(52, 211, 153, 0.3);
}

.kgf-ledger__txt {
  display: flex;
  flex-direction: column;
  gap: 3px;
  flex: 1;
  min-width: 0;
}

.kgf-ledger__txt strong {
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-ledger__txt span {
  font-size: var(--kgf-fs-xs);
  line-height: 1.55;
  color: var(--kgf-text-muted);
}

.kgf-ledger__link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
  height: 34px;
  padding: 0 14px;
  border: 1px solid rgba(103, 232, 249, 0.35);
  border-radius: var(--kgf-radius-pill);
  color: var(--kgf-cyan-soft) !important;
  font-size: var(--kgf-fs-sm);
  font-weight: 500;
  white-space: nowrap;
  transition:
    background-color var(--kgf-dur) var(--kgf-ease),
    border-color var(--kgf-dur) var(--kgf-ease);
}

.kgf-ledger__link:hover {
  background: rgba(34, 211, 238, 0.12);
  border-color: rgba(103, 232, 249, 0.7);
}

.kgf-ledger__link:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-pub__copy {
  margin: 16px 0 0;
  text-align: center;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-faint);
}

/* ---------- 购买条 ---------- */
.kgf-buy {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 28;
  padding-bottom: env(safe-area-inset-bottom);
  background: rgba(9, 13, 27, 0.82);
  border-top: 1px solid var(--kgf-border-strong);
  backdrop-filter: blur(18px) saturate(150%);
  -webkit-backdrop-filter: blur(18px) saturate(150%);
}

.kgf-buy__in {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  max-width: 1120px;
  height: 72px;
  margin: 0 auto;
  padding: 0 16px;
}

.kgf-buy__price {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.kgf-buy__price span {
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-buy__price b {
  font-size: 24px;
  font-weight: 600;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
  color: var(--kgf-text);
}

.el-button.kgf-buy__btn {
  min-width: 168px;
  height: 48px;
  padding: 0 24px;
  border-radius: var(--kgf-radius-md);
  font-size: var(--kgf-fs-lg);
}

.kgf-buy__btn :deep(span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

/* ---------- 空态 / 骨架 ---------- */
.kgf-pub__empty {
  display: grid;
  place-items: center;
  min-height: calc(100vh - 56px);
  padding: 24px 16px;
}

.kgf-pub__empty-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  max-width: 440px;
  padding: 36px 28px;
  border-radius: var(--kgf-radius-xl);
  text-align: center;
}

.kgf-pub__empty-card h1 {
  margin: 8px 0 0;
  font-size: var(--kgf-fs-xl);
  font-weight: 600;
}

.kgf-pub__empty-card p {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-muted);
}

.kgf-pub__empty-icon {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  border-radius: 16px;
  color: var(--kgf-cyan-soft);
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.25);
}

.kgf-pub__empty-actions {
  display: flex;
  gap: 10px;
  margin-top: 14px;
}

.kgf-pub__sk-stage {
  width: min(100%, 380px, max(220px, calc((100vh - 336px) * 0.75)));
  aspect-ratio: 3 / 4;
  margin: 8px auto;
  border-radius: 30px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.04), rgba(255, 255, 255, 0.09), rgba(255, 255, 255, 0.04));
  background-size: 200% 100%;
  animation: kgf-pub-shimmer 1.6s linear infinite;
}

.kgf-pub__sk,
.kgf-pub__sk-tabs i {
  display: block;
  height: 16px;
  margin-top: 14px;
  border-radius: 6px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.04), rgba(255, 255, 255, 0.09), rgba(255, 255, 255, 0.04));
  background-size: 200% 100%;
  animation: kgf-pub-shimmer 1.6s linear infinite;
}

.kgf-pub__sk--title {
  width: 70%;
  height: 28px;
}

.kgf-pub__sk--short {
  width: 45%;
}

.kgf-pub__sk-tabs {
  display: flex;
  gap: 10px;
  margin-top: 22px;
}

.kgf-pub__sk-tabs i {
  flex: 1;
  height: 64px;
  margin: 0;
  border-radius: var(--kgf-radius-lg);
}

/* ---------- 对话框 ---------- */
.kgf-pub-dialog__lead {
  margin: 0 0 14px;
  font-size: var(--kgf-fs-md);
  line-height: 1.75;
  color: var(--kgf-text-secondary);
}

.kgf-pub-dialog__steps {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.kgf-pub-dialog__steps li {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: var(--kgf-fs-md);
  line-height: 1.55;
  color: var(--kgf-text);
}

.kgf-pub-dialog__steps li span {
  display: grid;
  place-items: center;
  flex: 0 0 24px;
  height: 24px;
  border-radius: 8px;
  background: var(--kgf-grad-soft);
  border: 1px solid rgba(103, 232, 249, 0.25);
  color: var(--kgf-cyan-soft);
  font-size: var(--kgf-fs-xs);
  font-weight: 700;
}

.kgf-pub-dialog__note {
  margin: 16px 0 0;
  padding-top: 14px;
  border-top: 1px solid var(--kgf-border);
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

/* ---------- 动画 ---------- */
@keyframes kgf-breathe {
  0%,
  100% {
    transform: scale(1);
  }
  50% {
    transform: scale(1.024) translateY(-2px);
  }
}

@keyframes kgf-ring-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes kgf-aura-idle {
  0%,
  100% {
    opacity: 0.16;
    transform: scale(0.95);
  }
  50% {
    opacity: 0.32;
    transform: scale(1.01);
  }
}

@keyframes kgf-play-pulse {
  0%,
  100% {
    box-shadow:
      0 0 0 8px rgba(34, 211, 238, 0.2),
      0 16px 36px -10px rgba(34, 211, 238, 0.85);
  }
  50% {
    box-shadow:
      0 0 0 18px rgba(34, 211, 238, 0.04),
      0 16px 36px -10px rgba(139, 92, 246, 0.85);
  }
}

@keyframes kgf-sub-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes kgf-pub-shimmer {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}

/* ---------- 桌面：左右两栏 ---------- */
@media (min-width: 900px) {
  .kgf-pub__main {
    grid-template-columns: 420px minmax(0, 1fr);
    gap: 48px;
    padding: 28px 16px 8px;
  }

  .kgf-pub__stage-col {
    position: sticky;
    top: 84px;
    align-self: start;
  }

  .kgf-pub__title {
    margin-top: 10px;
    font-size: 30px;
  }

  .kgf-tabs {
    margin: 22px 0 0;
    padding: 2px 0 6px;
    flex-wrap: wrap;
    overflow: visible;
  }

  .kgf-tab {
    width: calc((100% - 20px) / 3);
    min-width: 150px;
    flex: 1 1 0;
  }

  .kgf-trans__list {
    max-height: 340px;
  }
}

@media (max-width: 420px) {
  .kgf-pub__lang {
    padding: 0 10px;
  }

  .kgf-ledger {
    flex-wrap: wrap;
  }

  .kgf-ledger__txt {
    flex: 1 1 200px;
    min-width: 200px;
  }

  .kgf-ledger__link {
    margin-left: 54px;
  }
}

@media (max-width: 359px) {
  .kgf-pub__brand span {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-stage__aura,
  .kgf-stage__ring::before,
  .kgf-stage__img,
  .kgf-stage__fallback img,
  .kgf-stage__play,
  .kgf-stage__sub,
  .kgf-pub__sk-stage,
  .kgf-pub__sk,
  .kgf-pub__sk-tabs i {
    animation: none;
  }

  .kgf-stage__ring {
    transform: none;
  }
}
</style>
