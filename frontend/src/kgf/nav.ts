import type { RouteRecordRaw } from 'vue-router';
import type { KgfIconName } from './icons';
import type { KgfReadyStatus } from './pipeline';

/** 课工坊顶部导航的模块（唯一配置处）。status 为 soon 的模块显示「即将上线」，点击只给轻提示，不跳转。 */
export interface KgfNavItem {
  key: string;
  label: string;
  path: string;
  icon: KgfIconName;
  status: KgfReadyStatus;
}

export const KGF_NAV: KgfNavItem[] = [
  { key: 'workbench', label: '工作台', path: '/index', icon: 'workbench', status: 'ready' },
  { key: 'course', label: '课程', path: '/course', icon: 'course', status: 'ready' },
  { key: 'avatar', label: '数字人', path: '/kgf/avatar', icon: 'avatar', status: 'soon' },
  { key: 'assets', label: '真人资产', path: '/kgf/assets', icon: 'avatar', status: 'ready' },
  { key: 'distribution', label: '分发', path: '/kgf/distribution', icon: 'distribution', status: 'ready' },
  { key: 'order', label: '订单与结算', path: '/kgf/orders', icon: 'order', status: 'ready' },
  { key: 'evidence', label: '存证', path: '/kgf/ledger', icon: 'evidence', status: 'ready' },
  { key: 'data', label: '数据', path: '/kgf/data', icon: 'data', status: 'soon' }
];

export const kgfSoonMessage = (label: string) => `「${label}」即将上线，敬请期待`;

/** 收进「平台设置」下拉的后端菜单根路径（账号、角色、租户、套餐等平台能力） */
export const KGF_PLATFORM_ROOTS = ['system', 'tenant'];

export interface KgfPlatformLink {
  key: string;
  title: string;
  icon?: string;
  path: string;
  query?: Record<string, any>;
  external: boolean;
}

export interface KgfPlatformGroup {
  key: string;
  title: string;
  links: KgfPlatformLink[];
}

const trimSlashes = (p: string) => (p || '').replace(/^\/+|\/+$/g, '');
const isExternal = (p: string) => /^(https?:|mailto:|tel:)/.test(p || '');
const joinPath = (base: string, p: string) => (isExternal(p) ? p : '/' + [trimSlashes(base), trimSlashes(p)].filter(Boolean).join('/'));
const isHidden = (r: RouteRecordRaw) => r.hidden === true || r.hidden === 'true' || r.hidden === 1;

const parseQuery = (q: unknown): Record<string, any> | undefined => {
  if (!q) return undefined;
  if (typeof q === 'object') return q as Record<string, any>;
  try {
    return JSON.parse(String(q));
  } catch (err) {
    console.warn('[kgf] 菜单 query 不是合法 JSON，已忽略：', q, err);
    return undefined;
  }
};

function collectLinks(routes: RouteRecordRaw[], base: string, out: KgfPlatformLink[]) {
  for (const r of routes) {
    if (isHidden(r)) continue;
    const full = joinPath(base, r.path);
    if (r.children && r.children.length) {
      collectLinks(r.children, full, out);
      continue;
    }
    // 带路径参数的页面（如分配角色）只能从列表页进入
    if (full.includes(':')) continue;
    out.push({
      key: String(r.name ?? full),
      title: String(r.meta?.title ?? ''),
      icon: r.meta?.icon && r.meta.icon !== '#' ? String(r.meta.icon) : undefined,
      path: full,
      query: parseQuery(r.query),
      external: isExternal(r.path)
    });
  }
}

/** 从权限 store 的后端菜单中取出 system、tenant 两组，跳过隐藏项；没有这些菜单的用户得到空数组 */
export function buildPlatformGroups(routes: RouteRecordRaw[]): KgfPlatformGroup[] {
  const groups: KgfPlatformGroup[] = [];
  for (const root of KGF_PLATFORM_ROOTS) {
    const route = routes.find((r) => trimSlashes(r.path) === root && !isHidden(r));
    if (!route) continue;
    const links: KgfPlatformLink[] = [];
    collectLinks(route.children ?? [], route.path, links);
    if (links.length) groups.push({ key: root, title: String(route.meta?.title ?? root), links });
  }
  return groups;
}

/** 当前路由是否属于「平台设置」 */
export const isPlatformPath = (path: string) => KGF_PLATFORM_ROOTS.some((root) => path === `/${root}` || path.startsWith(`/${root}/`));
