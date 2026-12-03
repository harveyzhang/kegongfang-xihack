/** 课工坊课程域的前后端契约类型（对应主流程精简规格 §4）。ID 一律为字符串。 */

export type CourseStatus = 'generating' | 'review' | 'publishing' | 'published' | 'offline' | 'failed';
export type CourseLang = 'zh' | 'en' | 'ja';

export const COURSE_LANGS: CourseLang[] = ['zh', 'en', 'ja'];

export interface PageResult<T> {
  rows: T[];
  total: number;
}

export interface CourseListQuery {
  pageNum: number;
  pageSize: number;
  status?: CourseStatus | '';
}

export interface CourseListItem {
  id: string;
  title: string;
  summary: string;
  status: CourseStatus;
  step: string;
  flagged: boolean;
  version: number;
  publishedAt: string;
  createTime: string;
}

export interface CourseProgress {
  status: CourseStatus;
  step: string;
  errorMsg: string;
}

export interface KeyPoint {
  text: string;
  anchors: string[];
}

export interface QuizItem {
  question: string;
  options: string[];
  answer: string;
  anchors: string[];
}

export interface Lesson {
  /** 课节记录编号（各语言各一条），用于把语音对应回课节；提交编辑时不带 */
  id?: string;
  seq: number;
  title: string;
  script: string;
  keyPoints: KeyPoint[];
  quiz: QuizItem[];
}

export interface KnowledgeCard {
  title: string;
  body: string;
  anchors: string[];
}

export interface SourceParagraph {
  no: string;
  text: string;
}

/** 语音自检：字节核对 + 识别回测（相似度为百分制） */
export interface MediaCheck {
  bytesOk: boolean;
  similarity: number | null;
  passed: boolean;
  asrText: string;
  /** 未通过后是否已自动重新合成过一次 */
  resynthesized: boolean;
  /** 字节核对的依据说明（后端给出） */
  bytesBasis: string;
  /** 自检过程本身出错时的原因（如识别服务不可用） */
  error: string;
}

export interface MediaItem {
  id: string;
  lessonId: string;
  lang: CourseLang;
  kind: 'audio' | 'avatar';
  durationMs: number;
  /** 还没自检时为 null */
  check: MediaCheck | null;
}

export interface AvatarPreset {
  id: string;
  label: string;
  gender: string;
}

export interface VoicePreset {
  id: string;
  label: string;
  gender: string;
}

export interface VoiceCatalogItem extends VoicePreset {
  source: string;
  type: string;
}

export interface AvatarCatalog {
  avatars: AvatarPreset[];
  voices: VoicePreset[];
}

export interface CourseInfo {
  id: string;
  title: string;
  summary: string;
  status: CourseStatus;
  step: string;
  errorMsg: string;
  priceFen: number;
  avatarMediaId: string;
  voiceProfileId: string;
  voicePreviewConfirmed: boolean;
  flagged: boolean;
  version: number;
  reviewedBy: string;
  reviewedAt: string;
  publishedAt: string;
  ledgerEntryId: string;
  createTime: string;
}

/** 评测：出处覆盖率与测验自检，百分制；null 表示后端未给出 */
export interface EvalReport {
  coverage: number | null;
  quiz: number | null;
  /** 评测未覆盖的知识点或未通过的题目说明（如有） */
  notes: string[];
}

export type IssueLevel = 'block' | 'warn';

export interface ComplianceIssue {
  level: IssueLevel;
  /** 来源：keyword 关键词关；ai 模型关 */
  source: 'keyword' | 'ai';
  excerpt: string;
  reason: string;
  category: string;
}

export interface ComplianceReport {
  issues: ComplianceIssue[];
  /** 后端是否已出具合规结果（无结果时显示「待接入」而不是「无问题」） */
  available: boolean;
  /** 模型审查没有完成时的原因（只有关键词关的结果） */
  judgeError: string;
}

export interface CourseDetail {
  course: CourseInfo;
  cards: KnowledgeCard[];
  evalReport: EvalReport;
  compliance: ComplianceReport;
  source: { title: string; paragraphs: SourceParagraph[] };
  lessons: Record<CourseLang, Lesson[]>;
  media: MediaItem[];
  avatars: AvatarPreset[];
  voices: VoicePreset[];
  publishBlocked: boolean;
}

export interface UpdateLessonsPayload {
  lessons: Lesson[];
  avatarMediaId?: string;
  voiceId?: string;
}

export interface StatOverview {
  courseCount: number | null;
  publishedCount: number | null;
  aiRunCount: number | null;
  aiCostYuan: number | null;
  langCount: number | null;
}

export interface VoicePreview {
  lang: CourseLang;
  voiceId: string;
  text: string;
  audioUrl: string;
  durationMs: number;
  fingerprint: string;
  confirmed: boolean;
}

/** 公开页 */
export interface PublicSubtitle {
  text: string;
  startMs: number;
  endMs: number;
}

export interface PublicLesson {
  seq: number;
  title: string;
  script: string;
  audioUrl: string;
  durationMs: number;
  subtitles: PublicSubtitle[];
}

export interface PublicCourse {
  id: string;
  title: string;
  summary: string;
  priceFen: number;
  avatarUrl: string;
  backgroundMusicUrl?: string;
  backgroundMusicVolume?: number;
  langs: CourseLang[];
  lessons: PublicLesson[];
  ledgerEntryId: string;
  aiLabel: string;
}

export interface FeaturedCourse {
  id: string;
  title: string;
}

export interface LedgerEntry {
  seq: number;
  objectType: string;
  objectId: string;
  contentHash: string;
  prevHash: string;
  entryHash: string;
  signature: string;
  createdAt: string;
}

export interface VerifyResult {
  entry: LedgerEntry;
  checks: { contentHash: boolean; chain: boolean; signature: boolean };
  passed: boolean;
  courseTitle: string;
  publicKey: string;
}
