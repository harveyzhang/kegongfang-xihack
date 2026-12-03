interface MenuRoute {
  component?: unknown;
  children?: MenuRoute[];
}

// 只过滤已经删除的上游模块；其余组件继续由现有菜单与权限逻辑处理。
const retiredComponent = /^(?:demo(?:\/|$)|tool\/gen(?:\/|$)|workflow(?:\/|$)|monitor\/(?:admin|snailjob)(?:\/|$))/;

export function filterRetiredPlatformRoutes<T extends MenuRoute>(routes: T[]): T[] {
  return routes.flatMap((route) => {
    if (typeof route.component === 'string' && retiredComponent.test(route.component.replace(/^\/+/, ''))) {
      return [];
    }
    if (!route.children?.length) return [route];
    const children = filterRetiredPlatformRoutes(route.children);
    const isContainer = route.component == null || route.component === '' || route.component === 'Layout' || route.component === 'ParentView';
    // 空容器可以移除；真实父页面即使没有剩余子项也必须保留。
    return !children.length && isContainer ? [] : [{ ...route, children }];
  });
}
