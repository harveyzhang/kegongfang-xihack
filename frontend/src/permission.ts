import { to as tos } from 'await-to-js';
import router from './router';
import NProgress from 'nprogress';
import 'nprogress/nprogress.css';
import { getToken } from '@/utils/auth';
import { isHttp, isPathMatch } from '@/utils/validate';
import { isRelogin } from '@/utils/request';
import { useUserStore } from '@/store/modules/user';
import { useSettingsStore } from '@/store/modules/settings';
import { usePermissionStore } from '@/store/modules/permission';
import { ElMessage } from 'element-plus/es';
import { isAxiosError } from 'axios';

NProgress.configure({ showSpinner: false });
// 免登录白名单：/ 为课工坊产品首页（精确匹配）；/p/** 为 M3 公开课程页预留；401、404 错误页不含敏感内容
const whiteList = ['/', '/login', '/register', '/social-callback', '/register*', '/register/*', '/p/**', '/401', '/404'];

const isWhiteList = (path: string) => {
  return whiteList.some((pattern) => isPathMatch(pattern, path));
};

router.beforeEach(async (to, from, next) => {
  NProgress.start();
  if (getToken()) {
    to.meta.title && useSettingsStore().setTitle(to.meta.title as string);
    /* has token*/
    if (to.path === '/login') {
      next({ path: '/index' });
      NProgress.done();
    } else if (isWhiteList(to.path)) {
      next();
    } else {
      if (useUserStore().roles.length === 0) {
        isRelogin.show = true;
        // 判断当前用户是否已拉取完user_info信息
        const [err] = await tos(useUserStore().getInfo());
        if (err) {
          const status = isAxiosError(err) ? err.response?.status : undefined;
          const temporarilyUnavailable = isAxiosError(err) && (status === undefined || status >= 500 || status === 429);
          // 服务重启/网络异常不代表登录失效；退出接口失败也必须完成本次导航。
          if (!temporarilyUnavailable) {
            const [logoutError] = await tos(useUserStore().logout());
            if (logoutError) useUserStore().clearSession();
          }
          isRelogin.show = false;
          ElMessage.error(temporarilyUnavailable ? '服务暂时不可用，登录状态已保留，请稍后重试。' : err.message || '登录信息读取失败');
          NProgress.done();
          next({ path: '/' });
        } else {
          isRelogin.show = false;
          const accessRoutes = await usePermissionStore().generateRoutes();
          // 根据roles权限生成可访问的路由表
          accessRoutes.forEach((route) => {
            if (!isHttp(route.path)) {
              router.addRoute(route); // 动态添加可访问路由表
            }
          });
          // @ts-expect-error hack方法 确保addRoutes已完成
          next({ path: to.path, replace: true, params: to.params, query: to.query, hash: to.hash, name: to.name as string }); // hack方法 确保addRoutes已完成
        }
      } else {
        next();
      }
    }
  } else {
    // 没有token
    if (isWhiteList(to.path)) {
      // 在免登录白名单，直接进入
      next();
    } else {
      const redirect = encodeURIComponent(to.fullPath || '/');
      next(`/login?redirect=${redirect}`); // 否则全部重定向到登录页
      NProgress.done();
    }
  }
});

router.afterEach(() => {
  NProgress.done();
});
