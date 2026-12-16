import { RouteRecordRaw } from 'vue-router';
import { ScjPortal } from '@/store/modules/scjPortal';

/**
 * 侧栏菜单的端归属。
 *
 * <p>服务端按权限下发菜单（同一份菜单给所有有权限的人），前端再按"当前端"收窄：
 * 超级管理员能切三端，若不分端，教师端会看到注册审核、学生端会看到课程管理。
 *
 * <p>新增 SCJ 页面必须在此登记，否则开发模式下会打印未归类告警、并按所有端可见处理。
 */
const PORTAL_BY_MENU: Record<string, ScjPortal[]> = {
  // 学生端
  'my-course': ['student'],
  'my-activity': ['student'],
  'my-grade': ['student'],
  'my-submission': ['student'],
  // 教师端
  course: ['teacher'],
  problem: ['teacher'],
  activity: ['teacher'],
  grade: ['teacher'],
  'activity-overview': ['teacher'],
  ranking: ['teacher'],
  submission: ['teacher'],
  'paper-analysis': ['teacher'],
  review: ['teacher'],
  exam: ['teacher'],
  proctor: ['teacher'],
  // 个人用量与自带 KEY：教师、学生都有权限（菜单种子同时授了 scj_student）
  'llm-credential': ['student', 'teacher', 'admin'],
  // 管理端
  application: ['admin'],
  invite: ['admin'],
  'llm-model': ['admin']
};

const SCJ_ROOT = 'scj';
const ADMIN_ROOTS = ['system', 'monitor', 'tool'];

const trimPath = (path?: string): string => String(path || '').replace(/^\/+|\/+$/g, '');

/** 把 '/scj/course'、'scj'、'/index' 之类统一成归类键。 */
export function menuKey(path?: string): string {
  const path0 = trimPath(path);
  if (path0 === SCJ_ROOT) {
    return SCJ_ROOT;
  }
  if (path0.startsWith(SCJ_ROOT + '/')) {
    return path0.slice(SCJ_ROOT.length + 1).split('/')[0];
  }
  return path0;
}

export function isMenuVisibleForPortal(path: string | undefined, portal: ScjPortal): boolean {
  const key = menuKey(path);
  if (!key || key === 'index' || key === SCJ_ROOT) {
    return true;
  }
  const portals = PORTAL_BY_MENU[key];
  if (!portals) {
    if (ADMIN_ROOTS.includes(key)) {
      return portal === 'admin';
    }
    if (import.meta.env.DEV) {
      console.warn('[scj] 侧栏菜单未登记端归属，按所有端可见处理：', path);
    }
    return true;
  }
  return portals.includes(portal);
}

/**
 * 收窄侧栏：SCJ 根容器按其子项过滤，空了整根隐藏；
 * 顶栏模式（TopNav）会把子项直接塞进 sidebarRouters，因此同样按路径识别。
 */
export function filterSidebarForPortal(routes: RouteRecordRaw[], portal: ScjPortal): RouteRecordRaw[] {
  const visible: RouteRecordRaw[] = [];
  for (const route of routes) {
    const key = menuKey(route.path);
    if (key === SCJ_ROOT && Array.isArray(route.children) && route.children.length) {
      const children = route.children.filter((child) => isMenuVisibleForPortal(child.path, portal));
      if (children.length) {
        visible.push({ ...route, children });
      }
      continue;
    }
    if (isMenuVisibleForPortal(route.path, portal)) {
      visible.push(route);
    }
  }
  return visible;
}
