export interface LessonPlanStep {
  phase: string;
  minutes: number;
  activity: string;
}

export interface LessonPlan {
  seq: number;
  title: string;
  durationMin: number;
  objectives: string[];
  keyPoints: string[];
  steps: LessonPlanStep[];
}

export interface Exercise {
  lessonSeq: number;
  no: number;
  type: string;
  question?: string;
  options?: string[];
  answer?: string;
  task?: string;
}

export interface TeacherGuide {
  overview: string;
  teachingTips: string[];
  commonMistakes: string[];
  assessment: string;
}

export interface TrainingKitContent {
  courseTitle: string;
  courseVersion: number;
  generatedAt: string;
  aiLabel: string;
  lessonPlans: LessonPlan[];
  exercises: Exercise[];
  teacherGuide: TeacherGuide;
}

export interface TrainingKit {
  id: string;
  courseId: string;
  courseTitle: string;
  version: number;
  content: TrainingKitContent;
  claimCount: number;
  createTime: string;
}

export interface TrainingKitClaim {
  id: string;
  kitId: string;
  outletChannelId: string;
  outletName: string;
  claimedBy: string;
  createTime: string;
}

const str = (value: unknown, fallback = '') => (value === null || value === undefined ? fallback : String(value));
const num = (value: unknown, fallback = 0) => {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
};
const list = <T>(value: unknown): T[] => (Array.isArray(value) ? value : []);

const EMPTY_CONTENT: TrainingKitContent = {
  courseTitle: '', courseVersion: 0, generatedAt: '', aiLabel: 'AI 生成内容 · 请教师审核后使用',
  lessonPlans: [], exercises: [], teacherGuide: { overview: '', teachingTips: [], commonMistakes: [], assessment: '' }
};

export function normalizeKit(value: any): TrainingKit {
  const c = value?.content ?? {};
  const guide = c.teacherGuide ?? {};
  return {
    id: str(value?.id), courseId: str(value?.courseId), courseTitle: str(value?.courseTitle || c.courseTitle),
    version: num(value?.version || c.courseVersion), claimCount: num(value?.claimCount), createTime: str(value?.createTime),
    content: {
      ...EMPTY_CONTENT, ...c,
      courseTitle: str(c.courseTitle || value?.courseTitle), courseVersion: num(c.courseVersion || value?.version),
      generatedAt: str(c.generatedAt), aiLabel: str(c.aiLabel, EMPTY_CONTENT.aiLabel),
      lessonPlans: list<LessonPlan>(c.lessonPlans), exercises: list<Exercise>(c.exercises),
      teacherGuide: {
        overview: str(guide.overview), teachingTips: list<string>(guide.teachingTips),
        commonMistakes: list<string>(guide.commonMistakes), assessment: str(guide.assessment)
      }
    }
  };
}

export function normalizeClaim(value: any): TrainingKitClaim {
  return { id: str(value?.id), kitId: str(value?.kitId), outletChannelId: str(value?.outletChannelId), outletName: str(value?.outletName), claimedBy: str(value?.claimedBy), createTime: str(value?.createTime) };
}

const unwrap = (res: any) => res?.data;

export async function getTrainingKit(courseId: string): Promise<TrainingKit | null> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: `/kgf/course/${courseId}/training-kit`, method: 'get' });
  const data = unwrap(res);
  return data ? normalizeKit(data) : null;
}

export async function generateTrainingKit(courseId: string, regenerate = false): Promise<TrainingKit> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: `/kgf/course/${courseId}/training-kit`, method: 'post', params: { regenerate }, headers: { repeatSubmit: false }, timeout: 120000 });
  return normalizeKit(unwrap(res));
}

export async function getTrainingKitById(id: string): Promise<TrainingKit> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: `/kgf/training-kit/${id}`, method: 'get' });
  return normalizeKit(unwrap(res));
}

export async function claimTrainingKit(id: string, outletChannelId: string): Promise<TrainingKitClaim> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: `/kgf/training-kit/${id}/claim`, method: 'post', data: { outletChannelId }, headers: { repeatSubmit: false } });
  return normalizeClaim(unwrap(res));
}

export async function listTrainingKitClaims(id: string): Promise<TrainingKitClaim[]> {
  const { default: request } = await import('@/utils/request');
  const res: any = await request({ url: `/kgf/training-kit/${id}/claims`, method: 'get' });
  return list<any>(unwrap(res)).map(normalizeClaim);
}
