<template>
  <section class="kgf-sc kgf-glass" aria-label="语音自检" data-testid="speech-check-panel">
    <header class="kgf-sc__head">
      <h3 class="kgf-sc__title">
        <KgfIcon name="volume" :size="18" />语音自检
        <span class="kgf-sc__sum">
          <b v-if="count.pass" class="is-pass">通过 {{ count.pass }}</b>
          <b v-if="count.fail" class="is-fail">未通过 {{ count.fail }}</b>
          <b v-if="count.pending" class="is-none">待检 {{ count.pending }}</b>
        </span>
      </h3>
      <el-button v-if="status === 'published'" size="small" :loading="rechecking" data-testid="recheck-btn" @click="recheck">
        <KgfIcon name="refresh" :size="14" />{{ rechecking ? '自检中…' : '重新自检' }}
      </el-button>
    </header>
    <p class="kgf-sc__desc">每段语音合成后自动核对：先比对存储字节，再用语音识别回测讲稿，相似度 ≥ {{ SIMILARITY_PASS }}% 为通过。未通过会自动重新合成一次。</p>

    <div class="kgf-sc__table" aria-label="课节与语言的自检结果">
      <div class="kgf-sc__row kgf-sc__row--head">
        <span />
        <span v-for="lang in COURSE_LANGS" :key="lang" class="kgf-sc__lang">{{ LANG_LABEL[lang] }}</span>
      </div>
      <div v-for="row in rows" :key="row.seq" class="kgf-sc__row">
        <span class="kgf-sc__lesson"><em>第 {{ row.seq }} 课</em><small>{{ row.title }}</small></span>
        <button
          v-for="cell in row.cells"
          :key="cell.lang"
          type="button"
          class="kgf-sc__cell"
          :class="[`is-${cell.state}`, { 'is-active': sel?.seq === row.seq && sel?.lang === cell.lang }]"
          :disabled="cell.state === 'none'"
          :aria-label="`第 ${row.seq} 课 ${LANG_LABEL[cell.lang]}：${STATE_TEXT[cell.state]}`"
          :data-testid="`check-cell-${row.seq}-${cell.lang}`"
          @click="select(row.seq, cell.lang)"
        >
          <KgfIcon v-if="cell.state === 'pass'" name="check" :size="15" :stroke-width="2.4" />
          <KgfIcon v-else-if="cell.state === 'fail'" name="close" :size="15" :stroke-width="2.4" />
          <i v-else-if="cell.state === 'pending'" class="kgf-sc__dots" aria-hidden="true" />
          <span class="kgf-sc__pct">{{ cell.state === 'none' ? '—' : cell.state === 'pending' ? '待检' : cell.sim }}</span>
          <small v-if="cell.state === 'fail' && cell.bytesBad">字节不符</small>
        </button>
      </div>
    </div>

    <div v-if="detailCell" class="kgf-sc__detail" data-testid="check-detail">
      <div class="kgf-sc__detail-head">
        <strong>第 {{ detailCell.seq }} 课 · {{ LANG_LABEL[detailCell.lang] }}</strong>
        <span class="kgf-sc__tag" :class="detailCell.ok ? 'is-pass' : 'is-fail'">{{ detailCell.ok ? '通过' : '未通过' }}</span>
        <span class="kgf-sc__tag" :class="detailCell.check.bytesOk ? 'is-pass' : 'is-fail'" :title="detailCell.check.bytesBasis || undefined">
          字节核对 {{ detailCell.check.bytesOk ? '一致' : '不一致' }}
        </span>
        <span class="kgf-sc__tag">相似度 {{ detailCell.sim }}（通过线 {{ SIMILARITY_PASS }}%）</span>
        <span v-if="detailCell.check.resynthesized" class="kgf-sc__tag">已自动重新合成一次</span>
      </div>
      <p v-if="detailCell.check.error" class="kgf-sc__error"><KgfIcon name="alert" :size="14" />自检出错：{{ detailCell.check.error }}</p>
      <div class="kgf-sc__compare" :class="{ 'is-open': asrOpen }">
        <div>
          <h4>讲稿</h4>
          <p>{{ detailCell.script || '—' }}</p>
        </div>
        <div>
          <h4>语音识别文本</h4>
          <p>{{ detailCell.check.asrText || '没有识别结果' }}</p>
        </div>
      </div>
      <button type="button" class="kgf-sc__more" :aria-expanded="asrOpen" @click="asrOpen = !asrOpen">{{ asrOpen ? '收起' : '展开全文' }}</button>
    </div>
  </section>
</template>

<script setup lang="ts">
import KgfIcon from '@/kgf/KgfIcon.vue';
import { recheckMedia } from '@/api/kgf/course';
import { LANG_LABEL, SIMILARITY_PASS, checkOk } from '@/kgf/course';
import { COURSE_LANGS } from '@/api/kgf/types';
import type { CourseDetail, CourseLang, MediaCheck, MediaItem } from '@/api/kgf/types';

const props = defineProps<{ detail: CourseDetail; status: string; reload: () => Promise<void> }>();

type CellState = 'none' | 'pending' | 'pass' | 'fail';
const STATE_TEXT: Record<CellState, string> = { none: '没有语音', pending: '待自检', pass: '通过', fail: '未通过' };

const sel = ref<{ seq: number; lang: CourseLang } | null>(null);
const asrOpen = ref(false);
const rechecking = ref(false);

const audio = computed(() => props.detail.media.filter((m) => m.kind === 'audio'));

/** 语音对应的课节：按课节记录编号匹配，缺编号时按顺序兜底 */
function mediaFor(seq: number, lang: CourseLang): MediaItem | undefined {
  const list = audio.value.filter((m) => m.lang === lang);
  const byId = list.find((m) => props.detail.lessons[lang]?.find((l) => l.id && l.id === m.lessonId)?.seq === seq);
  if (byId) return byId;
  return [...list].sort((a, b) => Number(a.lessonId) - Number(b.lessonId))[seq - 1];
}

const fmtSim = (c: MediaCheck | null) => (c && c.similarity !== null ? `${Math.round(c.similarity)}%` : '—');

const rows = computed(() => {
  const seqs = props.detail.lessons.zh.length
    ? props.detail.lessons.zh.map((l) => ({ seq: l.seq, title: l.title }))
    : [1, 2, 3].map((seq) => ({ seq, title: '' }));
  return seqs.map(({ seq, title }) => ({
    seq,
    title,
    cells: COURSE_LANGS.map((lang) => {
      const media = mediaFor(seq, lang);
      const check = media?.check ?? null;
      const state: CellState = !media ? 'none' : !check ? 'pending' : checkOk(check) ? 'pass' : 'fail';
      return { lang, state, media, check, sim: fmtSim(check), bytesBad: !!check && !check.bytesOk };
    })
  }));
});

const count = computed(() => {
  const all = rows.value.flatMap((r) => r.cells).filter((c) => c.state !== 'none');
  return { pass: all.filter((c) => c.state === 'pass').length, fail: all.filter((c) => c.state === 'fail').length, pending: all.filter((c) => c.state === 'pending').length };
});

const detailCell = computed(() => {
  if (!sel.value) return null;
  const row = rows.value.find((r) => r.seq === sel.value?.seq);
  const cell = row?.cells.find((c) => c.lang === sel.value?.lang);
  if (!row || !cell?.check) return null;
  const lesson = props.detail.lessons[cell.lang]?.find((l) => (cell.media?.lessonId ? l.id === cell.media.lessonId : l.seq === row.seq));
  return { seq: row.seq, lang: cell.lang, check: cell.check, ok: checkOk(cell.check), sim: cell.sim, script: lesson?.script ?? '' };
});

function select(seq: number, lang: CourseLang) {
  sel.value = { seq, lang };
  asrOpen.value = false;
}

// 默认展开第一个未通过的格子，其次第一个已自检的格子
watch(
  rows,
  (list) => {
    if (sel.value) return;
    const cells = list.flatMap((r) => r.cells.map((c) => ({ seq: r.seq, ...c })));
    const pick = cells.find((c) => c.state === 'fail') ?? cells.find((c) => c.state === 'pass');
    if (pick) sel.value = { seq: pick.seq, lang: pick.lang };
  },
  { immediate: true }
);

async function recheck() {
  rechecking.value = true;
  try {
    await recheckMedia(props.detail.course.id);
    ElMessage.success('语音自检已完成');
    await props.reload();
  } catch {
    /* 请求层已提示 */
  } finally {
    rechecking.value = false;
  }
}
</script>

<style scoped>
.kgf-sc {
  padding: 20px 22px 22px;
}

.kgf-sc__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.kgf-sc__title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0;
  font-size: var(--kgf-fs-lg);
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--kgf-text);
}

.kgf-sc__title :deep(.kgf-icon) {
  color: var(--kgf-cyan-soft);
}

.kgf-sc__sum {
  display: inline-flex;
  gap: 6px;
}

.kgf-sc__sum b {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 8px;
  border-radius: var(--kgf-radius-pill);
  background: rgba(148, 163, 184, 0.12);
  color: var(--kgf-text-muted);
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0;
  line-height: 1;
}

.kgf-sc__sum b.is-pass {
  background: rgba(52, 211, 153, 0.14);
  color: #6ee7b7;
}

.kgf-sc__sum b.is-fail {
  background: rgba(251, 113, 133, 0.16);
  color: #fda4af;
}

.kgf-sc__head :deep(.el-button span) {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.kgf-sc__desc {
  margin: 10px 0 16px;
  font-size: var(--kgf-fs-sm);
  line-height: 1.7;
  color: var(--kgf-text-muted);
}

.kgf-sc__table {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kgf-sc__row {
  display: grid;
  grid-template-columns: minmax(120px, 1.1fr) repeat(3, minmax(0, 1fr));
  gap: 8px;
  align-items: stretch;
}

.kgf-sc__row--head {
  align-items: center;
}

.kgf-sc__lang {
  text-align: center;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--kgf-text-secondary);
}

.kgf-sc__lesson {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 2px;
  min-width: 0;
}

.kgf-sc__lesson em {
  font-style: normal;
  font-size: var(--kgf-fs-sm);
  font-weight: 600;
  color: var(--kgf-text);
}

.kgf-sc__lesson small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--kgf-fs-xs);
  color: var(--kgf-text-muted);
}

.kgf-sc__cell {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px;
  min-height: 46px;
  padding: 6px 8px;
  border: 1px solid var(--kgf-border);
  border-radius: var(--kgf-radius-md);
  background: rgba(255, 255, 255, 0.025);
  color: var(--kgf-text-muted);
  font: inherit;
  font-size: var(--kgf-fs-sm);
  cursor: pointer;
  transition:
    border-color var(--kgf-dur) var(--kgf-ease),
    background-color var(--kgf-dur) var(--kgf-ease),
    box-shadow var(--kgf-dur) var(--kgf-ease);
}

.kgf-sc__cell:disabled {
  cursor: default;
  opacity: 0.5;
}

.kgf-sc__cell.is-pass {
  border-color: rgba(52, 211, 153, 0.38);
  background: rgba(52, 211, 153, 0.07);
  color: #6ee7b7;
}

.kgf-sc__cell.is-fail {
  border-color: rgba(251, 113, 133, 0.5);
  background: rgba(251, 113, 133, 0.09);
  color: #fda4af;
}

.kgf-sc__cell:not(:disabled):hover {
  border-color: var(--kgf-border-glow);
}

.kgf-sc__cell.is-active {
  box-shadow: 0 0 0 2px rgba(34, 211, 238, 0.35);
}

.kgf-sc__cell:focus-visible {
  outline: none;
  box-shadow: var(--kgf-focus-ring);
}

.kgf-sc__pct {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.kgf-sc__cell small {
  flex-basis: 100%;
  text-align: center;
  font-size: var(--kgf-fs-xs);
  line-height: 1;
}

.kgf-sc__dots {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  border: 2px solid rgba(148, 163, 184, 0.3);
  border-top-color: var(--kgf-cyan);
  animation: kgf-sc-spin 0.9s linear infinite;
}

.kgf-sc__detail {
  margin-top: 16px;
  padding: 14px 16px;
  border-radius: var(--kgf-radius-md);
  border: 1px solid var(--kgf-border);
  background: rgba(7, 11, 22, 0.45);
}

.kgf-sc__detail-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.kgf-sc__detail-head strong {
  margin-right: 4px;
  font-size: var(--kgf-fs-md);
  color: var(--kgf-text);
}

.kgf-sc__tag {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 9px;
  border-radius: var(--kgf-radius-pill);
  background: rgba(148, 163, 184, 0.12);
  color: var(--kgf-text-secondary);
  font-size: var(--kgf-fs-xs);
  line-height: 1;
}

.kgf-sc__tag.is-pass {
  background: rgba(52, 211, 153, 0.14);
  color: #6ee7b7;
}

.kgf-sc__tag.is-fail {
  background: rgba(251, 113, 133, 0.16);
  color: #fda4af;
}

.kgf-sc__error {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 10px 0 0;
  font-size: var(--kgf-fs-sm);
  color: #fda4af;
}

.kgf-sc__compare {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-top: 12px;
}

.kgf-sc__compare h4 {
  margin: 0 0 6px;
  font-size: var(--kgf-fs-xs);
  font-weight: 600;
  letter-spacing: 0.1em;
  color: var(--kgf-text-muted);
}

.kgf-sc__compare p {
  margin: 0;
  font-size: var(--kgf-fs-sm);
  line-height: 1.8;
  color: var(--kgf-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 4;
  line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.kgf-sc__compare.is-open p {
  display: block;
  -webkit-line-clamp: unset;
  line-clamp: unset;
}

.kgf-sc__more {
  margin-top: 10px;
  padding: 0;
  border: 0;
  background: none;
  color: var(--kgf-cyan-soft);
  font: inherit;
  font-size: var(--kgf-fs-xs);
  cursor: pointer;
}

.kgf-sc__more:hover {
  text-decoration: underline;
}

@keyframes kgf-sc-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 640px) {
  .kgf-sc {
    padding: 16px 14px 18px;
  }

  .kgf-sc__row {
    grid-template-columns: 78px repeat(3, minmax(0, 1fr));
    gap: 6px;
  }

  .kgf-sc__compare {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .kgf-sc__dots {
    animation: none;
  }
}
</style>
