import type { RouterNode } from '@/types/api';
import type { SystemNavLeaf, SystemNavNode } from '@/lib/nav/system-nav';

function flattenLeaves(nodes: SystemNavNode[]): SystemNavLeaf[] {
  const out: SystemNavLeaf[] = [];
  for (const n of nodes) {
    if (n.kind === 'leaf') out.push(n);
    else out.push(...n.children);
  }
  return out;
}

function joinPath(parent: string, segment: string | null | undefined): string {
  if (!segment || !segment.trim()) return parent || '/';
  const seg = segment.trim();
  if (seg.startsWith('/')) return seg;
  const base = (parent || '/').replace(/\/$/, '');
  if (!base || base === '/') return `/${seg}`;
  return `${base}/${seg}`.replace(/\/+/g, '/');
}

function collectLeaves(node: RouterNode, parentPath: string): SystemNavLeaf[] {
  const full = joinPath(parentPath, node.path);
  const children = (node.children ?? []).filter(Boolean);
  if (children.length === 0) {
    return [
      {
        path: full.startsWith('/') ? full : `/${full}`,
        title: node.meta?.title || node.name,
        icon: node.meta?.icon || 'Circle',
      },
    ];
  }
  return children.flatMap((c) => collectLeaves(c, full));
}

/** 将 /menus/router 转为侧栏多级结构；无数据时返回 null（调用方按无权限处理）。 */
export function routerMenusToSystemNav(menus: RouterNode[] | null | undefined): SystemNavNode[] | null {
  if (!menus || menus.length === 0) return null;

  return menus.map((node) => {
    const children = node.children ?? [];
    const title = node.meta?.title || node.name;
    const icon = node.meta?.icon || 'Folder';
    const full = joinPath('/', node.path);

    if (children.length === 0) {
      return {
        kind: 'leaf' as const,
        path: full.startsWith('/') ? full : `/${full}`,
        title,
        icon,
      };
    }

    return {
      kind: 'branch' as const,
      title,
      icon,
      children: children.flatMap((c) => collectLeaves(c, full)),
    };
  });
}

/**
 * 以 fallback（静态权威清单）为骨架，**仅保留**动态菜单(dyn)中同路径的叶节点；
 * 无授权叶则整枝丢弃。dyn 为空 → 空侧栏（无权限不显示）。
 *
 * <p>标题/图标优先用 dyn；dyn 中有而 fallback 没有的叶，追加为顶级 leaf（种子超前于静态清单时仍可见）。
 */
export function filterNavByGranted(
  fallback: SystemNavNode[],
  dyn: SystemNavNode[] | null | undefined,
): SystemNavNode[] {
  if (!dyn || dyn.length === 0) return [];

  const dynLeaves = new Map<string, SystemNavLeaf>();
  for (const leaf of flattenLeaves(dyn)) dynLeaves.set(leaf.path, leaf);

  const keptPaths = new Set<string>();
  const result: SystemNavNode[] = [];

  for (const node of fallback) {
    if (node.kind === 'leaf') {
      const d = dynLeaves.get(node.path);
      if (!d) continue;
      keptPaths.add(node.path);
      result.push({
        ...node,
        title: d.title ?? node.title,
        icon: d.icon ?? node.icon,
      });
      continue;
    }
    const children = node.children
      .filter((c) => dynLeaves.has(c.path))
      .map((c) => {
        const d = dynLeaves.get(c.path)!;
        keptPaths.add(c.path);
        return { ...c, title: d.title ?? c.title, icon: d.icon ?? c.icon };
      });
    if (children.length === 0) continue;
    result.push({ ...node, children });
  }

  for (const leaf of flattenLeaves(dyn)) {
    if (keptPaths.has(leaf.path)) continue;
    result.push({ kind: 'leaf', ...leaf });
  }

  return result;
}

/**
 * @deprecated 旧行为会保留全部 fallback 叶（无权限也显示）。请用 {@link filterNavByGranted}。
 */
export function mergeNavWithFallback(
  fallback: SystemNavNode[],
  dyn: SystemNavNode[] | null | undefined,
): SystemNavNode[] {
  return filterNavByGranted(fallback, dyn);
}
