import { defineStore } from 'pinia';
import { computed, ref } from 'vue';
import { useUserStore } from '@/store/modules/user';

export type ScjPortal = 'student' | 'teacher' | 'admin';

/**
 * 侧栏与首页共用的「当前端」。
 *
 * <p>端归属由服务端 /scj/portal/my 给出；这里只负责记住多端用户在本次浏览器里选了哪端，
 * 按账号分键，换账号不会串端。
 */
export const useScjPortalStore = defineStore('scjPortal', () => {
  const userStore = useUserStore();
  const chosen = ref('');
  let restoredKey = '';

  const storageKey = computed(() => 'scj-portal-' + (userStore.userId || 'anon'));

  const current = computed<ScjPortal>(() => {
    if (chosen.value && userStore.portals.includes(chosen.value)) {
      return chosen.value as ScjPortal;
    }
    return ((userStore.defaultPortal || userStore.portals[0] || 'student') as ScjPortal);
  });

  const selectable = computed(() => userStore.portals);

  /** 幂等：每次账号变化后重新从 localStorage 取一次。 */
  function restore(): void {
    // 端列表还没回来就先不记账，否则会记住「无端可恢复」，登录信息到达后不再重试
    if (!userStore.portals.length) {
      return;
    }
    const key = storageKey.value;
    if (restoredKey === key) {
      return;
    }
    restoredKey = key;
    const saved = localStorage.getItem(key) || '';
    chosen.value = userStore.portals.includes(saved) ? saved : '';
  }

  function switchTo(portal: string): boolean {
    if (!userStore.portals.includes(portal)) {
      return false;
    }
    chosen.value = portal;
    localStorage.setItem(storageKey.value, portal);
    return true;
  }

  // 按服务端给的顺序轮转：三端用户从管理端切到教学端后，必须还能走到学生端
  const next = computed<ScjPortal | null>(() => {
    const list = userStore.portals;
    if (list.length < 2) {
      return null;
    }
    const index = list.indexOf(current.value);
    return list[(index + 1) % list.length] as ScjPortal;
  });

  function cycle(): ScjPortal | null {
    if (!next.value) {
      return null;
    }
    switchTo(next.value);
    return next.value;
  }

  return { chosen, current, next, selectable, storageKey, restore, switchTo, cycle };
});
