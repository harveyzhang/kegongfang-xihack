import type { KgfIconName } from './icons';
import type {
  AvatarPreset,
  ComplianceIssue,
  ComplianceReport,
  CourseDetail,
  CourseInfo,
  CourseLang,
  CourseListItem,
  CourseStatus,
  EvalReport,
  IssueLevel,
  KeyPoint,
  KnowledgeCard,
  Lesson,
  MediaCheck,
  MediaItem,
  PublicCourse,
  PublicLesson,
  QuizItem,
  VerifyResult
} from '@/api/kgf/types';
import { COURSE_LANGS } from '@/api/kgf/types';

/* ------------------------------------------------------------------ 状态 */

export interface StatusMeta {
  label: string;
  tone: 'cyan' | 'violet' | 'green' | 'red';
  busy: boolean;
}

export const COURSE_STATUS: Record<CourseStatus, StatusMeta> = {
  generating: { label: '生成中', tone: 'cyan', busy: true },
  review: { label: '待审核', tone: 'violet', busy: false },
  publishing: { label: '发布中', tone: 'cyan', busy: true },
  published: { label: '已发布', tone: 'green', busy: false },
  offline: { label: '已下架', tone: 'violet', busy: false },
  failed: { label: '失败', tone: 'red', busy: false }
};

export const COURSE_STATUS_FILTERS: { value: CourseStatus | ''; label: string }[] = [
  { value: '', label: '全部' },
  { value: 'generating', label: '生成中' },
  { value: 'review', label: '待审核' },
  { value: 'publishing', label: '发布中' },
  { value: 'published', label: '已发布' },
  { value: 'offline', label: '已下架' },
  { value: 'failed', label: '失败' }
];

export const statusMeta = (status: string): StatusMeta => COURSE_STATUS[status as CourseStatus] ?? { label: '未知', tone: 'violet', busy: false };
export const isBusyStatus = (status: string) => status === 'generating' || status === 'publishing';

export const LANG_LABEL: Record<CourseLang, string> = { zh: '中文', en: 'English', ja: '日本語' };

/* ------------------------------------------------------------------ 进度步骤 */

export interface StepDef {
  key: string;
  label: string;
  hint: string;
  /** 进行中的说明句 */
  doing: string;
  icon: KgfIconName;
  /** 用于把后端 step 字符串（名称未在契约中固定）归到某一步 */
  match: RegExp;
}

export const GENERATE_STEPS: StepDef[] = [
  { key: 'parse', label: '解析资料', hint: '切分段落并编号', doing: '正在解析资料，切分并编号段落', icon: 'upload', match: /pars|split|解析|切段/i },
  { key: 'generate', label: '生成课程', hint: '设计 3 节微课', doing: '正在设计 3 节微课、知识点与测验', icon: 'ai', match: /gener|draft|lesson|repair|生成|成课/i },
  { key: 'eval', label: '自动评测', hint: '核对出处与测验', doing: '正在核对出处覆盖率，并让模型自检测验', icon: 'activity', match: /eval|quiz|score|评测|测评/i },
  { key: 'compliance', label: '合规检查', hint: '关键词与模型两道关', doing: '正在进行两道合规检查', icon: 'evidence', match: /compl|judge|audit|合规/i },
  { key: 'review', label: '待审核', hint: '等你确认后发布', doing: '即将完成，准备进入审核', icon: 'check', match: /review|ready|待审核/i }
];

export const PUBLISH_STEPS: StepDef[] = [
  { key: 'translate', label: '英日翻译', hint: '生成英文、日文版本', doing: '正在翻译为英文与日文', icon: 'globe', match: /transl|翻译/i },
  {
    key: 'speech',
    label: '语音与字幕',
    hint: '中英日三语配音',
    doing: '正在合成中英日三语语音与字幕',
    icon: 'presenter',
    // 「语音自检」步骤名也可能带 speech / audio，先排除含 check / verify / asr / 自检 的
    match: /^(?!.*(check|verify|asr|自检|回测)).*(speech|tts|audio|voice|media|subtitle|语音|配音|字幕)/i
  },
  { key: 'check', label: '语音自检', hint: '字节核对与识别回测', doing: '正在自检语音：核对字节，并用语音识别回测讲稿', icon: 'volume', match: /check|verify|asr|自检|回测/i },
  { key: 'ledger', label: '存证上链', hint: '写入版权存证', doing: '正在写入版权存证', icon: 'evidence', match: /ledger|chain|evid|存证|上链/i },
  { key: 'done', label: '已发布', hint: '数字人课程页上线', doing: '即将完成，课程页即将上线', icon: 'check', match: /publish|done|finish|完成|已发布/i }
];

export const matchStepIndex = (defs: StepDef[], step: string): number => (step ? defs.findIndex((d) => d.match.test(step)) : -1);

/** 失败状态下判断是发布阶段还是生成阶段失败 */
export const isPublishPhase = (status: string, step: string) => {
  if (status === 'publishing' || status === 'published') return true;
  if (status === 'failed') return matchStepIndex(PUBLISH_STEPS, step) >= 0 && matchStepIndex(GENERATE_STEPS, step) < 0;
  return false;
};

/** 步骤文本里形如 3/9 的子进度 */
export const parseStepFraction = (step: string): { done: number; total: number } | null => {
  const m = String(step || '').match(/(\d+)\s*[/／]\s*(\d+)/);
  return m && Number(m[2]) > 0 ? { done: Number(m[1]), total: Number(m[2]) } : null;
};

/* ------------------------------------------------------------------ 通用解析（后端字段形态宽容处理） */

export const toStr = (v: unknown, fallback = ''): string => (v === null || v === undefined ? fallback : String(v));

export const toNum = (v: unknown): number | null => {
  const n = typeof v === 'number' ? v : typeof v === 'string' && v.trim() !== '' ? Number(v) : NaN;
  return Number.isFinite(n) ? n : null;
};

export const isFlag = (v: unknown) => v === true || v === 1 || v === '1' || v === 'true';

/** JSON 列可能以字符串或已解析对象返回 */
export function parseMaybeJson(v: unknown): any {
  if (typeof v === 'string') {
    const s = v.trim();
    if (!s) return null;
    try {
      return JSON.parse(s);
    } catch {
      return null;
    }
  }
  return v ?? null;
}

const asArray = (v: unknown): any[] => {
  const p = parseMaybeJson(v);
  return Array.isArray(p) ? p : [];
};

const normAnchors = (v: unknown): string[] => {
  if (typeof v === 'string') return v.split(/[,，、\s]+/).filter(Boolean);
  return asArray(v)
    .map((a) => toStr(a).trim())
    .filter(Boolean);
};

const stripOptionPrefix = (s: string) => s.replace(/^\s*[A-Da-d][.．、:：)）]\s*/, '');

const normKeyPoint = (x: any): KeyPoint =>
  typeof x === 'string' ? { text: x, anchors: [] } : { text: toStr(x?.text ?? x?.content ?? x?.point), anchors: normAnchors(x?.anchors ?? x?.anchor) };

const normQuiz = (x: any): QuizItem => ({
  question: toStr(x?.question ?? x?.title ?? x?.text),
  options: asArray(x?.options).map((o) => stripOptionPrefix(toStr(o))),
  answer: toStr(x?.answer).trim().toUpperCase().slice(0, 1),
  anchors: normAnchors(x?.anchors ?? x?.anchor)
});

export const normLesson = (x: any): Lesson => ({
  id: toStr(x?.id),
  seq: toNum(x?.seq) ?? 0,
  title: toStr(x?.title),
  script: toStr(x?.script),
  keyPoints: asArray(x?.keyPoints ?? x?.keyPointsJson ?? x?.key_points_json).map(normKeyPoint),
  quiz: asArray(x?.quiz ?? x?.quizJson ?? x?.quiz_json).map(normQuiz)
});

const normCard = (x: any): KnowledgeCard => ({
  title: toStr(x?.title),
  body: toStr(x?.body ?? x?.content ?? x?.text),
  anchors: normAnchors(x?.anchors ?? x?.anchor)
});

const bySeq = (a: { seq: number }, b: { seq: number }) => a.seq - b.seq;

function normLessonsByLang(raw: any): Record<CourseLang, Lesson[]> {
  const out: Record<CourseLang, Lesson[]> = { zh: [], en: [], ja: [] };
  if (Array.isArray(raw)) {
    raw.forEach((x) => {
      const lang = toStr(x?.lang) as CourseLang;
      if (COURSE_LANGS.includes(lang)) out[lang].push(normLesson(x));
    });
  } else if (raw && typeof raw === 'object') {
    COURSE_LANGS.forEach((lang) => {
      out[lang] = asArray(raw[lang]).map(normLesson);
    });
  }
  COURSE_LANGS.forEach((lang) => out[lang].sort(bySeq));
  return out;
}

export function normCourseInfo(c: any): CourseInfo {
  return {
    id: toStr(c?.id),
    title: toStr(c?.title),
    summary: toStr(c?.summary),
    status: toStr(c?.status, 'generating') as CourseStatus,
    step: toStr(c?.step),
    errorMsg: toStr(c?.errorMsg),
    priceFen: toNum(c?.priceFen) ?? 0,
    avatarMediaId: toStr(c?.avatarMediaId),
    voiceProfileId: toStr(c?.voiceProfileId),
    voicePreviewConfirmed: isFlag(c?.voicePreviewConfirmed),
    flagged: isFlag(c?.flagged),
    version: toNum(c?.version) ?? 0,
    reviewedBy: toStr(c?.reviewedBy),
    reviewedAt: toStr(c?.reviewedAt),
    publishedAt: toStr(c?.publishedAt),
    ledgerEntryId: toStr(c?.ledgerEntryId),
    createTime: toStr(c?.createTime)
  };
}

export const normListItem = (c: any): CourseListItem => ({
  id: toStr(c?.id),
  title: toStr(c?.title),
  summary: toStr(c?.summary),
  status: toStr(c?.status, 'generating') as CourseStatus,
  step: toStr(c?.step),
  flagged: isFlag(c?.flagged),
  version: toNum(c?.version) ?? 0,
  publishedAt: toStr(c?.publishedAt),
  createTime: toStr(c?.createTime)
});

/* ------------------------------------------------------------------ 评测与合规 */

/** 后端评测分数为百分制（0–100），无结果时为 null */
const toPercent = (v: unknown): number | null => toNum(v);

const pickPercent = (o: any, keys: string[]): number | null => {
  for (const k of keys) {
    if (!(k in o)) continue;
    const direct = toPercent(o[k]);
    if (direct !== null) return direct;
    const nested = o[k];
    if (nested && typeof nested === 'object') {
      const inner = toPercent(nested.rate ?? nested.score ?? nested.value ?? nested.ratio ?? nested.percent ?? nested.accuracy);
      if (inner !== null) return inner;
    }
  }
  return null;
};

export function normEval(raw: unknown): EvalReport {
  const o = parseMaybeJson(raw);
  if (!o || typeof o !== 'object') return { coverage: null, quiz: null, notes: [] };
  const notes: string[] = [];
  ['notes', 'uncovered', 'missing', 'mismatches'].forEach((k) => {
    asArray((o as any)[k]).forEach((n) => {
      const text = typeof n === 'string' ? n : toStr(n?.text ?? n?.reason ?? n?.question);
      if (text) notes.push(text);
    });
  });
  return {
    coverage: pickPercent(o, ['coverage', 'sourceCoverage', 'anchorCoverage', 'provenanceCoverage', 'coverageRate', 'sourceCoverageRate', 'provenance', 'source']),
    quiz: pickPercent(o, ['quizAccuracy', 'quizConsistency', 'quizScore', 'quizSelfCheck', 'selfCheck', 'selfcheck', 'quizAgreement', 'quizRate', 'quiz', 'accuracy']),
    notes
  };
}

const normLevel = (v: unknown): IssueLevel | null => {
  const s = toStr(v).toLowerCase();
  if (/block|阻断|error|forbid|high|严重/.test(s)) return 'block';
  if (/warn|警告|notice|low|medium|提示/.test(s)) return 'warn';
  return null;
};

export function normCompliance(raw: unknown): ComplianceReport {
  const o = parseMaybeJson(raw);
  if (o === null || o === undefined || typeof o !== 'object' || (o as any).available === false) return { issues: [], available: false, judgeError: '' };
  const issues: ComplianceIssue[] = [];
  const seen = new Set<string>();
  const push = (it: any, level: IssueLevel, source: 'keyword' | 'ai') => {
    const excerpt = typeof it === 'string' ? it : toStr(it?.excerpt ?? it?.word ?? it?.keyword ?? it?.match ?? it?.hit ?? it?.text);
    const reason = typeof it === 'string' ? '' : toStr(it?.reason ?? it?.message ?? it?.desc);
    const category = typeof it === 'string' ? '' : toStr(it?.category ?? it?.type);
    if (!excerpt && !reason) return;
    const key = `${level}|${excerpt}|${reason}`;
    if (seen.has(key)) return;
    seen.add(key);
    issues.push({ level, source, excerpt, reason, category });
  };
  const walk = (node: any, hintLevel: IssueLevel | null, hintSource: 'keyword' | 'ai' | null, depth: number) => {
    if (node === null || node === undefined || depth > 5) return;
    if (Array.isArray(node)) {
      node.forEach((it) => {
        if (typeof it === 'string') {
          push(it, hintLevel ?? 'warn', hintSource ?? 'keyword');
        } else if (it && typeof it === 'object') {
          const level = normLevel(it.level ?? it.severity) ?? hintLevel;
          const hasContent = ['excerpt', 'word', 'keyword', 'match', 'hit', 'text', 'reason'].some((k) => k in it);
          if (level && hasContent) push(it, level, hintSource ?? ('category' in it ? 'ai' : 'keyword'));
          else walk(it, hintLevel, hintSource, depth + 1);
        }
      });
      return;
    }
    if (typeof node === 'object') {
      Object.entries(node).forEach(([k, v]) => {
        const lk = k.toLowerCase();
        let level = hintLevel;
        let source = hintSource;
        if (/block|阻断|forbid/.test(lk)) level = 'block';
        else if (/warn|警告|caution/.test(lk)) level = 'warn';
        if (/keyword|关键词|stage1|first|rule/.test(lk)) source = 'keyword';
        else if (/judge|llm|model|stage2|second|^ai/.test(lk)) source = 'ai';
        if (v && typeof v === 'object') walk(v, level, source, depth + 1);
      });
    }
  };
  walk(o, null, null, 0);
  return { issues, available: true, judgeError: toStr((o as any).judgeError) };
}

/* ------------------------------------------------------------------ 语音自检 */

const normMediaCheck = (raw: unknown): MediaCheck | null => {
  const c = parseMaybeJson(raw);
  if (!c || typeof c !== 'object' || !Object.keys(c).length) return null;
  const sim = toNum((c as any).similarity);
  return {
    bytesOk: isFlag((c as any).bytesOk),
    // 后端给 0–1 的相似度；界面统一用百分制
    similarity: sim === null ? null : sim <= 1 ? sim * 100 : sim,
    passed: isFlag((c as any).passed),
    asrText: toStr((c as any).asrText),
    resynthesized: isFlag((c as any).resynthesized),
    bytesBasis: toStr((c as any).bytesBasis),
    error: toStr((c as any).error)
  };
};

/** 语音自检是否通过：相似度达标且字节一致 */
export const checkOk = (c: MediaCheck | null) => !!c && c.passed && c.bytesOk;

/** 相似度通过线（百分制） */
export const SIMILARITY_PASS = 85;

/** 自检未通过的语音数量 */
export const ttsFailedCount = (media: MediaItem[]) => media.filter((m) => m.kind === 'audio' && m.check && !checkOk(m.check)).length;

/* ------------------------------------------------------------------ 详情聚合 */

export function normCourseDetail(raw: any): CourseDetail {
  const course = normCourseInfo(raw?.course);
  const c = raw?.course ?? {};
  const paragraphs = asArray(raw?.source?.paragraphs).map((p) => ({ no: toStr(p?.no), text: toStr(p?.text) }));
  return {
    course,
    cards: asArray(raw?.cards ?? c.cardsJson).map(normCard),
    evalReport: normEval(raw?.evalReport ?? c.evalJson),
    compliance: normCompliance(raw?.compliance ?? c.complianceJson),
    source: { title: toStr(raw?.source?.title), paragraphs },
    lessons: normLessonsByLang(raw?.lessons),
    media: asArray(raw?.media).map(
      (m): MediaItem => ({
        id: toStr(m?.id),
        lessonId: toStr(m?.lessonId),
        lang: toStr(m?.lang) as CourseLang,
        kind: toStr(m?.kind) === 'avatar' ? 'avatar' : 'audio',
        durationMs: toNum(m?.durationMs) ?? 0,
        check: normMediaCheck(m?.check)
      })
    ),
    avatars: asArray(raw?.avatars).map((a): AvatarPreset => ({ id: toStr(a?.id), label: toStr(a?.label), gender: toStr(a?.gender) })),
    voices: asArray(raw?.voices).map((v) => ({ id: toStr(v?.id), label: toStr(v?.label), gender: toStr(v?.gender) })),
    publishBlocked: isFlag(raw?.publishBlocked)
  };
}

/* ------------------------------------------------------------------ 公开页 */

const apiBase = String(import.meta.env.VITE_APP_BASE_API || '').replace(/\/$/, '');

/** 媒体地址统一走同源接口前缀（开发代理 / 生产反代），保证 Web Audio 可读取音量 */
export function mediaUrl(u: unknown): string {
  const url = toStr(u);
  if (!url) return '';
  if (/^(data|blob):/i.test(url)) return url;
  const abs = url.match(/^(?:https?:)?\/\/[^/]+(\/kgf\/public\/media\/[^?#]*)/i);
  if (abs) return apiBase + abs[1];
  if (/^(https?:)?\/\//i.test(url)) return url;
  if (apiBase && (url === apiBase || url.startsWith(apiBase + '/'))) return url;
  return apiBase + (url.startsWith('/') ? url : '/' + url);
}

/** 预设形象 / 课程媒体的公开地址 */
export const publicMediaUrl = (mediaId: string) => (mediaId ? `${apiBase}/kgf/public/media/${mediaId}` : '');

export function normPublicCourse(raw: any): PublicCourse {
  const langs = asArray(raw?.langs)
    .map((l) => toStr(l) as CourseLang)
    .filter((l) => COURSE_LANGS.includes(l));
  return {
    id: toStr(raw?.id),
    title: toStr(raw?.title),
    summary: toStr(raw?.summary),
    priceFen: toNum(raw?.priceFen) ?? 0,
    avatarUrl: mediaUrl(raw?.avatarUrl),
    backgroundMusicUrl: mediaUrl(raw?.backgroundMusicUrl),
    backgroundMusicVolume: Math.max(0, Math.min(0.5, toNum(raw?.backgroundMusicVolume) ?? 0.2)),
    langs: langs.length ? langs : [...COURSE_LANGS],
    lessons: asArray(raw?.lessons)
      .map(
        (l, i): PublicLesson => ({
          seq: toNum(l?.seq) ?? i + 1,
          title: toStr(l?.title),
          script: toStr(l?.script),
          audioUrl: mediaUrl(l?.audioUrl),
          durationMs: toNum(l?.durationMs) ?? 0,
          subtitles: asArray(l?.subtitles)
            .map((s) => ({ text: toStr(s?.text), startMs: toNum(s?.startMs) ?? 0, endMs: toNum(s?.endMs) ?? 0 }))
            .filter((s) => s.text)
            .sort((a, b) => a.startMs - b.startMs)
        })
      )
      .sort(bySeq),
    ledgerEntryId: toStr(raw?.ledgerEntryId),
    aiLabel: toStr(raw?.aiLabel, 'AI 生成内容 · 虚拟形象')
  };
}

export function normVerify(raw: any): VerifyResult {
  const e = raw?.entry ?? {};
  const checks = raw?.checks ?? {};
  return {
    entry: {
      seq: toNum(e.seq) ?? 0,
      objectType: toStr(e.objectType),
      objectId: toStr(e.objectId),
      contentHash: toStr(e.contentHash),
      prevHash: toStr(e.prevHash),
      entryHash: toStr(e.entryHash),
      signature: toStr(e.signature),
      createdAt: toStr(e.createdAt)
    },
    checks: { contentHash: isFlag(checks.contentHash), chain: isFlag(checks.chain), signature: isFlag(checks.signature) },
    passed: isFlag(raw?.passed),
    courseTitle: toStr(raw?.courseTitle),
    publicKey: toStr(raw?.publicKey)
  };
}

/* ------------------------------------------------------------------ 格式化 */

const CJK_CHAR = '[\\u3000-\\u303f\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uff00-\\uffef]';
const HALF_TO_FULL: Record<string, string> = { ',': '，', ':': '：', ';': '；', '!': '！', '?': '？' };
const CJK_PUNCT = new RegExp(`(${CJK_CHAR})([,:;!?])[ \\t]*`, 'g');

/** 中日文里紧跟汉字或假名的半角标点改成全角，只改显示、不改数据（如「8:30」不受影响） */
export const tidyCjk = (text: string) => text.replace(CJK_PUNCT, (_, ch: string, p: string) => ch + HALF_TO_FULL[p]);


export const fmtFen = (fen: number | null | undefined) => (fen === null || fen === undefined ? '—' : `¥${(fen / 100).toFixed(2)}`);

/** 列表用短时间：MM-DD HH:mm */
export const fmtShortTime = (s: string) => {
  const m = toStr(s).match(/(\d{4})-(\d{2})-(\d{2})[T\s](\d{2}):(\d{2})/);
  return m ? `${m[2]}-${m[3]} ${m[4]}:${m[5]}` : toStr(s, '—') || '—';
};

/** 完整时间：YYYY-MM-DD HH:mm:ss */
export const fmtFullTime = (s: string) => {
  const m = toStr(s).match(/(\d{4})-(\d{2})-(\d{2})[T\s](\d{2}):(\d{2})(?::(\d{2}))?/);
  return m ? `${m[1]}-${m[2]}-${m[3]} ${m[4]}:${m[5]}:${m[6] ?? '00'}` : toStr(s, '—') || '—';
};

export const fmtDuration = (ms: number) => {
  const total = Math.max(0, Math.round((ms || 0) / 1000));
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`;
};
