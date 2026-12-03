import { createWebHistory, createRouter, RouteRecordRaw } from 'vue-router';
/* Layout：课工坊工作区外壳 */
import KgfLayout from '@/layout/KgfLayout.vue';

/**
 * Note: 路由配置项
 *
 * hidden: true                     // 当设置 true 的时候该路由不会再侧边栏出现 如401，login等页面，或者如一些编辑页面/edit/1
 * alwaysShow: true                 // 当你一个路由下面的 children 声明的路由大于1个时，自动会变成嵌套的模式--如组件页面
 *                                  // 只有一个时，会将那个子路由当做根路由显示在侧边栏--如引导页面
 *                                  // 若你想不管路由下面的 children 声明的个数都显示你的根路由
 *                                  // 你可以设置 alwaysShow: true，这样它就会忽略之前定义的规则，一直显示根路由
 * redirect: noRedirect             // 当设置 noRedirect 的时候该路由在面包屑导航中不可被点击
 * name:'router-name'               // 设定路由的名字，一定要填写不然使用<keep-alive>时会出现各种问题
 * query: '{"id": 1, "name": "ry"}' // 访问路由的默认传递参数
 * roles: ['admin', 'common']       // 访问路由的角色权限
 * permissions: ['a:a:a', 'b:b:b']  // 访问路由的菜单权限
 * meta : {
    noCache: true                   // 如果设置为true，则不会被 <keep-alive> 缓存(默认 false)
    title: 'title'                  // 设置该路由在侧边栏和面包屑中展示的名字
    icon: 'svg-name'                // 设置该路由的图标，对应路径src/assets/icons/svg
    breadcrumb: false               // 如果设置为false，则不会在breadcrumb面包屑中显示
    activeMenu: '/system/user'      // 当路由设置了该属性，则会高亮相对应的侧边栏。
  }
 */

// 公共路由
export const constantRoutes: RouteRecordRaw[] = [
  {
    path: '/redirect',
    component: KgfLayout,
    hidden: true,
    children: [
      {
        path: '/redirect/:path(.*)',
        component: () => import('@/views/redirect/index.vue')
      }
    ]
  },
  {
    path: '/social-callback',
    hidden: true,
    component: () => import('@/layout/components/SocialCallback/index.vue')
  },
  {
    path: '/login',
    component: () => import('@/views/login.vue'),
    hidden: true
  },
  {
    path: '/register',
    component: () => import('@/views/register.vue'),
    hidden: true
  },
  {
    path: '/:pathMatch(.*)*',
    component: () => import('@/views/error/404.vue'),
    hidden: true
  },
  {
    path: '/401',
    component: () => import('@/views/error/401.vue'),
    hidden: true
  },
  // 公开页（免登录，/p/** 在 permission.ts 白名单内）：数字人课程页与存证核验页，独立布局
  {
    path: '/p/course/:id',
    component: () => import('@/views/kgf/public/CoursePage.vue'),
    name: 'KgfPublicCourse',
    hidden: true,
    meta: { title: '数字人课程' }
  },
  {
    path: '/p/verify/:entryId',
    component: () => import('@/views/kgf/public/VerifyPage.vue'),
    name: 'KgfPublicVerify',
    hidden: true,
    meta: { title: '存证核验' }
  },
  // 课工坊产品首页：免登录公开页，独立布局（不套工作区外壳）
  {
    path: '/',
    component: () => import('@/views/kgf/home/index.vue'),
    name: 'KgfHome',
    hidden: true
  },
  // 工作台：登录后的默认落点
  {
    path: '/index',
    component: KgfLayout,
    children: [
      {
        path: '',
        component: () => import('@/views/index.vue'),
        name: 'Index',
        meta: { title: '工作台', icon: 'dashboard', affix: true }
      }
    ]
  },
  // 课程：新建与详情为隐藏路由；列表 /course 由后端菜单「课程」提供（组件 kgf/course/index）
  {
    path: '/course/create',
    component: KgfLayout,
    hidden: true,
    meta: { title: '课程' },
    children: [
      {
        path: '',
        component: () => import('@/views/kgf/course/create.vue'),
        name: 'KgfCourseCreate',
        meta: { title: '新建课程', activeMenu: '/course' }
      }
    ]
  },
  {
    path: '/course/:id(\\d+)',
    component: KgfLayout,
    hidden: true,
    meta: { title: '课程' },
    children: [
      {
        path: '',
        component: () => import('@/views/kgf/course/detail.vue'),
        name: 'KgfCourseDetail',
        meta: { title: '课程详情', activeMenu: '/course' }
      }
    ]
  },
  {
    path: '/kgf/assets',
    component: KgfLayout,
    children: [
      {
        path: '',
        component: () => import('@/views/kgf/assets/index.vue'),
        name: 'KgfMediaAssets',
        meta: { title: '真人资产', activeMenu: '/kgf/assets' }
      }
    ]
  },
  {
    path: '/kgf/distribution',
    component: KgfLayout,
    children: [{ path: '', component: () => import('@/views/kgf/distribution/index.vue'), name: 'KgfDistribution', meta: { title: '分发', activeMenu: '/kgf/distribution' } }]
  },
  {
    path: '/kgf/orders',
    component: KgfLayout,
    children: [{ path: '', component: () => import('@/views/kgf/orders/index.vue'), name: 'KgfOrders', meta: { title: '订单与结算', activeMenu: '/kgf/orders' } }]
  },
  {
    path: '/kgf/ledger',
    component: KgfLayout,
    children: [{ path: '', component: () => import('@/views/kgf/ledger/index.vue'), name: 'KgfLedger', meta: { title: '存证', activeMenu: '/kgf/ledger' } }]
  },
  {
    path: '/kgf/training-kit/:courseId(\\d+)',
    component: KgfLayout,
    hidden: true,
    children: [{ path: '', component: () => import('@/views/kgf/training-kit/index.vue'), name: 'KgfTrainingKit', meta: { title: '实训包', activeMenu: '/course' } }]
  },
  {
    path: '/user',
    component: KgfLayout,
    hidden: true,
    redirect: 'noredirect',
    children: [
      {
        path: 'profile',
        component: () => import('@/views/system/user/profile/index.vue'),
        name: 'Profile',
        meta: { title: '个人中心', icon: 'user' }
      }
    ]
  }
];

// 动态路由，基于用户权限动态去加载
export const dynamicRoutes: RouteRecordRaw[] = [

];

/**
 * 创建路由
 */
const router = createRouter({
  history: createWebHistory(import.meta.env.VITE_APP_CONTEXT_PATH),
  routes: constantRoutes,
  // 刷新时，滚动条位置还原
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition;
    }
    return { top: 0 };
  }
});

export default router;
