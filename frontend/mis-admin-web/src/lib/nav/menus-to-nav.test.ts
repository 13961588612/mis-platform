import { describe, expect, it } from 'vitest';
import { filterNavByGranted, routerMenusToSystemNav } from '@/lib/nav/menus-to-nav';
import type { SystemNavNode } from '@/lib/nav/system-nav';
import type { RouterNode } from '@/types/api';

const FALLBACK: SystemNavNode[] = [
  { kind: 'leaf', path: '/dashboard', title: '概览', icon: 'LayoutDashboard' },
  {
    kind: 'branch',
    title: '权限中心',
    icon: 'KeyRound',
    children: [
      { path: '/system/user', title: '用户管理', icon: 'Users' },
      { path: '/system/role', title: '角色权限', icon: 'KeyRound' },
    ],
  },
];

describe('filterNavByGranted', () => {
  it('dyn 为空时不展示任何菜单', () => {
    expect(filterNavByGranted(FALLBACK, null)).toEqual([]);
    expect(filterNavByGranted(FALLBACK, [])).toEqual([]);
  });

  it('仅保留 dyn 中同路径的叶，并丢弃空分支', () => {
    const dyn: SystemNavNode[] = [
      { kind: 'leaf', path: '/system/user', title: '用户', icon: 'Users' },
    ];
    expect(filterNavByGranted(FALLBACK, dyn)).toEqual([
      {
        kind: 'branch',
        title: '权限中心',
        icon: 'KeyRound',
        children: [{ path: '/system/user', title: '用户', icon: 'Users' }],
      },
    ]);
  });

  it('dyn 独有叶追加为顶级 leaf', () => {
    const dyn: SystemNavNode[] = [
      { kind: 'leaf', path: '/system/extra', title: '额外', icon: 'Circle' },
    ];
    expect(filterNavByGranted(FALLBACK, dyn)).toEqual([
      { kind: 'leaf', path: '/system/extra', title: '额外', icon: 'Circle' },
    ]);
  });
});

describe('routerMenusToSystemNav', () => {
  it('空数组返回 null', () => {
    expect(routerMenusToSystemNav([])).toBeNull();
  });

  it('扁平化带子节点的路由', () => {
    const menus: RouterNode[] = [
      {
        id: '1',
        name: 'perm',
        path: '/system',
        component: null,
        meta: { title: '权限中心', icon: 'KeyRound' },
        children: [
          {
            id: '2',
            name: 'user',
            path: 'user',
            component: null,
            meta: { title: '用户管理', icon: 'Users' },
            children: null,
          },
        ],
      },
    ];
    expect(routerMenusToSystemNav(menus)).toEqual([
      {
        kind: 'branch',
        title: '权限中心',
        icon: 'KeyRound',
        children: [{ path: '/system/user', title: '用户管理', icon: 'Users' }],
      },
    ]);
  });
});
