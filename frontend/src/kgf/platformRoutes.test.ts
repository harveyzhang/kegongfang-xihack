import { describe, expect, it } from 'vitest';
import { filterRetiredPlatformRoutes } from './platformRoutes';

interface MenuRoute {
  path: string;
  component?: unknown;
  permissions?: string[];
  meta?: { title: string };
  children?: MenuRoute[];
}

describe('旧菜单与精简后的页面兼容', () => {
  it('过滤旧数据库返回的退休示例、生成器、流程和独立监控入口', () => {
    const components = [
      'demo/demo/index',
      'demo/tree/index',
      'tool/gen/index',
      'tool/gen/editTable',
      'workflow/leave/index',
      'monitor/admin/index',
      'monitor/snailjob/index'
    ];
    expect(filterRetiredPlatformRoutes(components.map((component) => ({ path: component, component })))).toEqual([]);
  });

  it('移除全部子项都退休的嵌套容器，不留下无组件路由', () => {
    const routes: MenuRoute[] = [
      {
        path: '/workflow',
        component: 'Layout',
        children: [{ path: 'tasks', component: 'ParentView', children: [{ path: 'pending', component: 'workflow/task/taskWaiting' }] }]
      }
    ];
    expect(filterRetiredPlatformRoutes(routes)).toEqual([]);
  });

  it.each(['kgf/course/index', 'system/user/index', 'future/module/index'])('退休子项不影响真实父页面 %s', (component) => {
    const routes: MenuRoute[] = [
      { path: '/workspace', component, permissions: ['kgf:course:list'], children: [{ path: 'demo', component: 'demo/demo/index' }] }
    ];
    expect(filterRetiredPlatformRoutes(routes)).toEqual([{ path: '/workspace', component, permissions: ['kgf:course:list'], children: [] }]);
    expect(routes[0].children).toHaveLength(1);
  });

  it.each([undefined, null, ''])('移除没有页面组件的退休空容器（%s）', (component) => {
    const routes: MenuRoute[] = [{ path: '/group', component, children: [{ path: 'demo', component: 'demo/demo/index' }] }];
    expect(filterRetiredPlatformRoutes(routes)).toEqual([]);
  });

  it('混合容器保留业务子项、权限和标题，并且不修改后端原始菜单', () => {
    const routes: MenuRoute[] = [
      {
        path: '/workspace',
        component: 'Layout',
        permissions: ['kgf:course:list'],
        meta: { title: '工作区' },
        children: [
          { path: 'demo', component: 'demo/demo/index' },
          { path: 'course', component: 'kgf/course/index', permissions: ['kgf:course:list'] },
          { path: 'users', component: 'system/user/index', permissions: ['system:user:list'] }
        ]
      }
    ];
    const result = filterRetiredPlatformRoutes(routes);
    expect(result[0]).toMatchObject({ permissions: ['kgf:course:list'], meta: { title: '工作区' } });
    expect(result[0].children?.map((route) => route.component)).toEqual(['kgf/course/index', 'system/user/index']);
    expect(routes[0].children).toHaveLength(3);
  });

  it('保留正常监控、未知工具、近似前缀和原本为空的容器', () => {
    const routes: MenuRoute[] = [
      ...[
        'monitor/online/index',
        'monitor/operlog/index',
        'monitor/cache/index',
        'monitor/logininfor/index',
        'tool/custom/index',
        'tool/generation/index',
        'workflow-report/index',
        'future/module/index'
      ].map((component) => ({ path: component, component })),
      { path: '/empty', component: 'Layout', children: [] }
    ];
    expect(filterRetiredPlatformRoutes(routes)).toEqual(routes);
  });

  it('根据已退休组件过滤，不误删同名路径指向的现有业务组件', () => {
    const routes: MenuRoute[] = [
      { path: '/workflow', component: 'kgf/course/index' },
      { path: '/demo', component: () => Promise.resolve({}) }
    ];
    expect(filterRetiredPlatformRoutes(routes)).toEqual(routes);
    expect(filterRetiredPlatformRoutes([{ path: '/old', component: '/workflow/task/taskWaiting' }])).toEqual([]);
  });
});
