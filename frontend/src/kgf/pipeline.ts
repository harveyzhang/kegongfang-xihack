import type { KgfIconName } from './icons';

/** 模块就绪状态：ready 可进入；soon 显示「即将上线」 */
export type KgfReadyStatus = 'ready' | 'soon';

export interface KgfPipelineStep {
  key: string;
  index: string;
  title: string;
  desc: string;
  icon: KgfIconName;
  status: KgfReadyStatus;
}

/** 课工坊现有流程：上传资料 → AI 成课 → 多语配音 → 链接分发 → 存证授权 → 模拟结算 */
export const KGF_PIPELINE: KgfPipelineStep[] = [
  { key: 'upload', index: '01', title: '上传资料', desc: '讲义、课件、文档直接导入', icon: 'upload', status: 'ready' },
  { key: 'generate', index: '02', title: 'AI 成课', desc: '自动梳理大纲、生成讲稿', icon: 'ai', status: 'ready' },
  { key: 'present', index: '03', title: '多语配音', desc: '静态讲师形象、语音与字幕', icon: 'presenter', status: 'ready' },
  { key: 'distribute', index: '04', title: '链接分发', desc: '生成推广链接与二维码', icon: 'distribution', status: 'ready' },
  { key: 'evidence', index: '05', title: '存证授权', desc: '内容存证，授权可追溯', icon: 'evidence', status: 'ready' },
  { key: 'settle', index: '06', title: '模拟结算', desc: '演示下单与四方分账计算', icon: 'pie', status: 'ready' }
];

/**
 * 产品主张文案（唯一来源，登录页与产品首页共用；设计规格 §17.6）。
 * 说清「是什么、给谁用、产出什么」，不用拟人化口号，不作夸大承诺。
 */
export const KGF_EYEBROW = '知小课 · AI 教育普惠生态 ｜ AI 工具 SaaS';
export const KGF_HEADLINE = { lead: 'AI 课程', accent: '标准化生产与分发', tail: '平台' } as const;
export const KGF_SLOGAN = `${KGF_HEADLINE.lead}${KGF_HEADLINE.accent}${KGF_HEADLINE.tail}`;
export const KGF_SUBTITLE = '帮助教师达人、创作者与培训机构，把专业资料一站做成合规、可落地、可商业化的标准化 AI 课程。';

export interface KgfStandard {
  key: string;
  title: string;
  icon: KgfIconName;
}

/** 标语下方的「六大通用标准」（登录页与首页）；产品流程六步 KGF_PIPELINE 只保留在工作台 */
export const KGF_STANDARDS: KgfStandard[] = [
  { key: 'sell', title: '数字人讲解售卖', icon: 'presenter' },
  { key: 'campus', title: '网点实训落地', icon: 'building' },
  { key: 'matrix', title: '达人矩阵分销', icon: 'distribution' },
  { key: 'chain', title: '版权上链确权', icon: 'evidence' },
  { key: 'settle', title: '生态权益结算', icon: 'pie' },
  { key: 'global', title: '多语言出海', icon: 'globe' }
];
