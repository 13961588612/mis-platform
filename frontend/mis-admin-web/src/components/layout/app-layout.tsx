import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useTheme } from 'next-themes';
import microApp from '@micro-zoe/micro-app';
import {
  ArrowLeft,
  ChevronDown,
  LogOut,
  Menu,
  Moon,
  Sun,
  UserRound,
} from 'lucide-react';
import { getAppBase } from '@/lib/app-base';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/stores/auth-store';
import { useAiStore } from '@/stores/ai-store';
import { logout } from '@/lib/api/auth';
import { destroyRemoteMicroApps } from '@/lib/nav/destroy-remote-apps';
import { consumeSsoCopilotPending, writeCopilotExpandedFlag } from '@/lib/copilot-launch';
import { fetchAccess, fetchApps } from '@/lib/api/platform';
import type { AppItem } from '@/types/api';
import { Button } from '@/components/ui/button';
import { TabBar } from '@/components/layout/tab-bar';
import { SideNav } from '@/components/layout/side-nav';
import { HeaderToolkit } from '@/components/layout/header-toolkit';
import { CopilotPanel } from '@/components/layout/copilot-panel';
import { PortalTabSwitcher } from '@/components/layout/portal-tab-switcher';
import {
  KeepAliveOutlet,
  KEEP_ALIVE_META,
  registerIframeApps,
  resolveDynamicPageMeta,
} from '@/components/layout/keep-alive-outlet';
import { getIframeApp } from '@/lib/nav/iframe-apps';
import {
  CommandPalette,
  useCommandPaletteHotkey,
} from '@/components/layout/command-palette';
import { resolveNavIcon } from '@/lib/nav/icons';
import {
  SYSTEM_NAV,
  branchContainsPath,
  findSystemNavItem,
  flattenNavLeaves,
  pickBestNavLeaf,
  type SystemNavNode,
} from '@/lib/nav/system-nav';
import { TASK_NAV } from '@/lib/nav/task-nav';
import { KB_NAV } from '@/lib/nav/kb-nav';
import { AGENT_NAV } from '@/lib/nav/agent-nav';
import { IQD_NAV } from '@/lib/nav/iqd-nav';
import { FINANCE_NAV } from '@/lib/nav/finance-nav';
import { resolveActiveHostAppCode } from '@/lib/nav/host-apps';
import { APP_GROUP_LABEL } from '@/lib/nav/app-groups';
import { filterNavByGranted, routerMenusToSystemNav } from '@/lib/nav/menus-to-nav';
import {
  getRemoteApp,
  registerRemoteApps,
  remoteCodeFromPath,
} from '@/lib/nav/remote-apps';
import { useTabStore } from '@/stores/tab-store';
import {
  guardIntranetLocation,
  navigateIntoApp,
  setAccessPolicy,
  setAppCatalog,
  tryEnterApp,
} from '@/lib/nav/intranet-app';
import { IntranetOnlyBadge } from '@/components/common/intranet-only-badge';
import { fetchRouterMenus } from '@/lib/auth/bootstrap';
import type { RouterNode } from '@/types/api';

/** 原型 .btn.btn-ghost：text-sm / font-medium / gap-2 / 无描边 */
const shellBtn =
  'inline-flex h-9 shrink-0 items-center justify-center gap-2 rounded-md px-2.5 py-[0.4rem] text-sm font-medium leading-none text-foreground transition hover:bg-accent';

export function AppLayout() {
  const { setTheme, resolvedTheme } = useTheme();
  const [collapsed, setCollapsed] = useState(false);
  const [navExpanded, setNavExpanded] = useState<Record<string, boolean>>({});
  const [cmdOpen, setCmdOpen] = useState(false);
  const copilotOpen = useAiStore((s) => s.copilotOpen);
  const setCopilotOpen = useAiStore((s) => s.setCopilotOpen);
  const [mounted, setMounted] = useState(false);
  const [apps, setApps] = useState<AppItem[]>([]);
  const [switcherOpen, setSwitcherOpen] = useState(false);
  const [userMenuOpen, setUserMenuOpen] = useState(false);
  /** 当前子系统侧栏菜单（按 activeApp 拉取 /menus/router?appId=）。 */
  const [sideMenus, setSideMenus] = useState<RouterNode[]>([]);
  const switcherRef = useRef<HTMLDivElement>(null);
  const userMenuRef = useRef<HTMLDivElement>(null);
  const app = useAuthStore((s) => s.app);
  const user = useAuthStore((s) => s.user);
  const menus = useAuthStore((s) => s.menus);
  const clearSession = useAuthStore((s) => s.clearSession);
  const navigate = useNavigate();
  const location = useLocation();
  const openTab = useTabStore((s) => s.openTab);

  // 本轮三项顶栏改造共用：是否身处门户页。
  const isOnPortal = location.pathname === '/portal';

  // 仅 /portal 隐藏左栏（PRD §9.2 / 设计 §1.3）：门户是三 Tab 全宽工作台，不需要子系统侧栏；
  // 其余路径（/task/*、/kb/*、/system/* …）左栏原样恢复。只影响 <aside> 的条件渲染，
  // navNodes / activeAppCode / TASK_NAV 等逻辑一行不动。
  //
  // micro-app 远程子应用（如对账平台）另需整体隐藏侧栏与 Tab 栏：它自带 AppLayout
  // （侧栏 + 页内多 Tab，按壳子下发的 permissions 过滤菜单），壳子再渲染一份会变成
  // 「两套菜单 + 两套 Tab」。壳子在此模式下只保留顶栏（返回门户 / 切换APP / 主题 / 用户）。
  const isRemoteApp = Boolean(remoteCodeFromPath(location.pathname));
  const hideSidebar = isOnPortal || isRemoteApp;

  // iframe 模式 remote 子应用内部跳转（如对账汇总下钻差异处理）经 microApp.router.push
  // 用原生 pushState 改壳子 URL，React Router 不感知 → 侧栏选中态不切、返回失效。
  // micro-app 在 push 流程（handleNavigate → updateMicroLocation）会触发 router.afterEach
  // 守卫，这里把子应用目标路径同步回 React Router。
  useEffect(() => {
    const unlisten = microApp.router?.afterEach?.((to, _from, appName) => {
      if (!appName || !getRemoteApp(String(appName))) return;
      // micro-app 可能回传带站点前缀的浏览器路径；React Router（basename=/mis）要相对路径
      let path = String(to?.pathname ?? '');
      const base = getAppBase();
      if (base && (path === base || path.startsWith(`${base}/`))) {
        path = path.slice(base.length) || '/';
      }
      const target = `${path}${String(to?.search ?? '')}`;
      if (target && target !== `${location.pathname}${location.search}`) {
        navigate(target);
      }
    });
    return () => {
      unlisten?.();
    };
    // location 变化会重注册守卫；navigate 为稳定引用
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location.pathname, location.search, navigate]);

  const activeAppCode = useMemo(
    () => resolveActiveHostAppCode(location.pathname, app?.code),
    [location.pathname, app?.code],
  );

  const navNodes: SystemNavNode[] = useMemo(() => {
    // 静态清单定结构；动态 router（已按角色过滤）定可见性——无授权叶不显示。
    // activeAppCode 已按路由前缀优先（kb / agent / iframe），再回退登录 app。
    const fallback =
      activeAppCode === 'task'
        ? TASK_NAV
        : activeAppCode === 'kb'
        ? KB_NAV
        : activeAppCode === 'agent'
          ? AGENT_NAV
          : activeAppCode === 'iqd'
            ? IQD_NAV
            : activeAppCode === 'finance'
              ? FINANCE_NAV
              : activeAppCode === 'system'
                ? SYSTEM_NAV
                : null;
    // micro-app 远程子应用：菜单过滤在子应用内完成（它自带侧栏），壳子不再提供清单。
    if (remoteCodeFromPath(location.pathname)) return [];
    const dyn = routerMenusToSystemNav(sideMenus);
    if (!fallback) return dyn ?? [];
    return filterNavByGranted(fallback, dyn);
  }, [sideMenus, activeAppCode, location.pathname]);

  const navItem = useMemo(() => {
    // 最长命中优先：避免短路径是长路径前缀时侧栏同时高亮
    return (
      pickBestNavLeaf(location.pathname, flattenNavLeaves(navNodes)) ??
      findSystemNavItem(location.pathname) ??
      null
    );
  }, [navNodes, location.pathname]);
  const iframeCode = location.pathname.startsWith('/iframe/') ? location.pathname.slice('/iframe/'.length) : null;
  const iframeApp = iframeCode ? apps.find((a) => a.code === iframeCode) : null;
  const iframeReg = iframeCode ? getIframeApp(iframeCode) : null;
  const remoteCode = remoteCodeFromPath(location.pathname);
  const remoteMeta = remoteCode ? getRemoteApp(remoteCode) : null;
  // 明细页（如 /kb/libraries/12）不在侧栏清单里，navItem 会前缀命中列表页导致标题重名，
  // 因此动态元信息必须排在 navItem 之前。
  const dynamicMeta = useMemo(() => resolveDynamicPageMeta(location.pathname), [location.pathname]);
  const pageTitle =
    iframeApp?.name ??
    iframeReg?.title ??
    dynamicMeta?.title ??
    // remote 子路径优先取侧栏页名（navItem），根路径回退应用名
    navItem?.title ??
    remoteMeta?.title ??
    KEEP_ALIVE_META[location.pathname]?.title ??
    '概览';
  const pageIcon =
    iframeApp?.icon ??
    iframeReg?.icon ??
    dynamicMeta?.icon ??
    navItem?.icon ??
    remoteMeta?.icon ??
    KEEP_ALIVE_META[location.pathname]?.icon ??
    'LayoutDashboard';
  const isIframeApp = Boolean(iframeCode);

  const openCommand = useCallback(() => setCmdOpen(true), []);
  useCommandPaletteHotkey(openCommand);

  // OA SSO 可能先落到改密页（无 Copilot 宿主）；「稍后再改」进门户时在此补开。
  useEffect(() => {
    if (!consumeSsoCopilotPending()) return;
    writeCopilotExpandedFlag(true);
    setCopilotOpen(true);
  }, [setCopilotOpen]);

  // Copilot 热键：Cmd/Ctrl+J（Cmd+K 已被导航命令面板占用）
  useEffect(() => {
    const handler = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'j') {
        e.preventDefault();
        setCopilotOpen(!useAiStore.getState().copilotOpen);
      }
    };
    window.addEventListener('keydown', handler);
    return () => window.removeEventListener('keydown', handler);
  }, [setCopilotOpen]);

  useEffect(() => {
    const path = location.pathname;
    if (path === '/portal' || path === '/login' || path === '/change-password' || path === '/403') return;
    // remote 子应用：页内 Tab 由子应用自己管理（壳子 TabBar 在此模式隐藏），壳子侧不开 Tab，
    // 否则子应用每切一页都会往壳子 tab store 塞一条，切回其它应用时冒出一堆残留 Tab。
    if (remoteCodeFromPath(path)) return;
    openTab({
      path,
      title: path === '/dashboard' ? '仪表盘' : pageTitle,
      icon: path === '/dashboard' ? 'LayoutDashboard' : pageIcon,
      pinned: path === '/dashboard',
      appCode: activeAppCode,
    });
  }, [location.pathname, pageTitle, pageIcon, openTab, activeAppCode]);

  const appsByGroup = useMemo(() => {
    const map = new Map<string, AppItem[]>();
    for (const item of apps) {
      const key = item.portalGroup || 'governance';
      if (!map.has(key)) map.set(key, []);
      map.get(key)!.push(item);
    }
    return [...map.entries()];
  }, [apps]);

  const currentAppMeta = useMemo(
    () => apps.find((a) => a.code === activeAppCode) ?? null,
    [apps, activeAppCode],
  );
  const activeAppName =
    currentAppMeta?.name ??
    (activeAppCode === 'system' ? '系统管理' : activeAppCode === 'task' ? '工作台' : activeAppCode);
  const AppIcon = resolveNavIcon(
    currentAppMeta?.icon ??
      (activeAppCode === 'task'
        ? 'ClipboardList'
        : activeAppCode === 'agent'
        ? 'Bot'
        : activeAppCode === 'kb'
          ? 'BookOpen'
          : activeAppCode === 'iqd'
            ? 'Database'
            : 'Settings'),
  );

  useEffect(() => setMounted(true), []);

  useEffect(() => {
    void Promise.all([fetchApps(), fetchAccess().catch(() => null)])
      .then(([data, access]) => {
        setApps(data);
        setAppCatalog(data);
        setAccessPolicy(access);
        registerIframeApps(data);
        registerRemoteApps(data);
      })
      .catch(() => setApps([]));
  }, []);

  // 引导阶段写入的登录 APP 菜单作初值；切子系统时再按 appId 重拉。
  useEffect(() => {
    setSideMenus(menus);
  }, [menus]);

  useEffect(() => {
    if (remoteCodeFromPath(location.pathname)) return;
    // 工作台菜单挂在 system（V123/V127）；其余按当前宿主 code 取 appId
    const menuAppCode = activeAppCode === 'task' ? 'system' : activeAppCode;
    const targetId =
      apps.find((a) => a.code === menuAppCode)?.id ??
      (menuAppCode === app?.code || (menuAppCode === 'system' && app?.id) ? app?.id : undefined);
    if (!targetId) return;
    let cancelled = false;
    void fetchRouterMenus(targetId)
      .then((data) => {
        if (!cancelled) setSideMenus(data);
      })
      .catch(() => {
        if (!cancelled) setSideMenus([]);
      });
    return () => {
      cancelled = true;
    };
  }, [activeAppCode, apps, app?.id, app?.code, location.pathname]);

  useEffect(() => {
    if (apps.length === 0) return;
    guardIntranetLocation(location.pathname, navigate);
  }, [apps, location.pathname, navigate]);

  useEffect(() => {
    const onDocClick = (e: MouseEvent) => {
      const t = e.target as Node;
      if (switcherRef.current && !switcherRef.current.contains(t)) setSwitcherOpen(false);
      if (userMenuRef.current && !userMenuRef.current.contains(t)) setUserMenuOpen(false);
    };
    document.addEventListener('mousedown', onDocClick);
    return () => document.removeEventListener('mousedown', onDocClick);
  }, []);

  const handleToggleBranch = useCallback(
    (title: string) => {
      setNavExpanded((prev) => {
        const branch = navNodes.find((n) => n.kind === 'branch' && n.title === title);
        const defaultOpen =
          branch?.kind === 'branch' && branchContainsPath(branch, location.pathname);
        const currently = prev[title] ?? defaultOpen;
        return { ...prev, [title]: !currently };
      });
    },
    [location.pathname, navNodes],
  );

  // 折叠态点击分支：展开侧栏并自动打开该分支
  const handleExpandBranch = useCallback((title: string) => {
    setCollapsed(false);
    setNavExpanded((prev) => ({ ...prev, [title]: true }));
  }, []);

  const handleLogout = async () => {
    await logout();
    destroyRemoteMicroApps();
    clearSession();
    navigate('/login', { replace: true });
  };

  const toggleTheme = () => {
    if (!mounted) return;
    setTheme(resolvedTheme === 'dark' ? 'light' : 'dark');
  };

  return (
    <div className="flex h-screen w-full flex-col overflow-hidden bg-background text-foreground">
      <header className="flex h-14 w-full shrink-0 items-center gap-3 border-b border-border bg-card px-4 shadow-[0_1px_3px_-1px_rgb(15_23_42_/_0.06)]">
        {/*
          ① 已在门户页时「返回门户」灰化禁用。

          为什么渲染成真正 `disabled` 的 <button>，而不是「保留 <Link> + pointer-events-none
          opacity-50」：后者只是**看起来**灰了——`pointer-events: none` 只挡鼠标，
          键盘 Tab 仍能聚焦、回车仍会跳转，读屏也仍把它念成「链接」，属「偷偷没反应
          的可点元素」，是典型的可访问性反模式；而且 `<a disabled>` 不是合法语义。
          `<button disabled>` 才是唯一语义正确的禁用态：不可聚焦、不可激活、AT 朗读为
          dimmed/disabled。灰化沿用下拉项里已有的禁用视觉（cursor-not-allowed opacity-50）。
        */}
        {isOnPortal ? (
          <button
            type="button"
            disabled
            aria-disabled
            className={cn(shellBtn, 'cursor-not-allowed opacity-50 hover:bg-transparent')}
          >
            <ArrowLeft className="h-4 w-4 shrink-0" strokeWidth={2} />
            返回门户
          </button>
        ) : (
          <Link to="/portal" className={shellBtn}>
            <ArrowLeft className="h-4 w-4 shrink-0" strokeWidth={2} />
            返回门户
          </Link>
        )}

        <div className="relative shrink-0" ref={switcherRef}>
          {/*
            ② APP 切换按钮文案固定为「切换APP」（不再显示当前 APP 名）。
            代价是按钮上看不到当前处于哪个 APP，故做两处低成本补救：
            (a) 保留当前 APP 的图标（AppIcon）——图形线索还在；
            (b) 用 title 提供「当前应用：X」的悬浮提示，读屏也能取到；
            (c) 下拉里当前项已有 `bg-accent` 高亮，打开即可确认。
          */}
          <button
            type="button"
            className={shellBtn}
            onClick={() => setSwitcherOpen((v) => !v)}
            title={`当前应用：${activeAppName}`}
            aria-expanded={switcherOpen}
          >
            <AppIcon className="h-4 w-4 shrink-0" strokeWidth={2} />
            切换APP
            <ChevronDown className="h-4 w-4 shrink-0 text-muted-foreground" strokeWidth={2} />
          </button>
          {switcherOpen ? (
            // 两列；标题与标签紧挨（不用 flex-1/ml-auto 拉开间距）；面板随内容增高，不出现滚动条。
            <div className="absolute left-0 top-full z-50 mt-1 w-[28rem] overflow-visible rounded-md border bg-popover p-1 shadow-card">
              {appsByGroup.map(([group, list]) => (
                <div key={group} className="mb-1 last:mb-0">
                  <div className="px-2 py-1.5 text-[10px] font-medium uppercase tracking-wide text-muted-foreground">
                    {APP_GROUP_LABEL[group] ?? group}
                  </div>
                  <div className="grid grid-cols-2 gap-1">
                    {list.map((item) => {
                      const Icon = resolveNavIcon(item.icon);
                      const blockedUpcoming = !item.enterable && !item.intranetOnly;
                      return (
                        <button
                          key={item.id}
                          type="button"
                          disabled={blockedUpcoming}
                          title={item.name}
                          className={cn(
                            'flex w-full min-w-0 items-center gap-1.5 rounded-md px-2 py-2 text-left text-sm',
                            item.code === activeAppCode ? 'bg-accent' : 'hover:bg-accent',
                            blockedUpcoming && 'cursor-not-allowed opacity-50',
                          )}
                          onClick={() => {
                            setSwitcherOpen(false);
                            tryEnterApp(item, (ok) => navigateIntoApp(navigate, ok));
                          }}
                        >
                          <Icon className="h-4 w-4 shrink-0 text-muted-foreground" />
                          <span className="min-w-0 truncate text-left leading-5">{item.name}</span>
                          {item.intranetOnly ? <IntranetOnlyBadge compact /> : null}
                          {!item.enterable && !item.intranetOnly ? (
                            <span className="shrink-0 text-[10px] text-muted-foreground">即将上线</span>
                          ) : null}
                        </button>
                      );
                    })}
                  </div>
                </div>
              ))}
            </div>
          ) : null}
        </div>

        {/* ③ 门户三 Tab 搬进顶栏，紧挨「切换APP」右侧；组件内部自门限：非 /portal 返回 null。 */}
        <PortalTabSwitcher />

        <HeaderToolkit onOpenCommand={openCommand} className="ml-auto shrink-0" />

        <Button type="button" variant="ghost" size="icon" className="h-9 w-9 shrink-0" onClick={toggleTheme} aria-label="切换主题">
          {mounted && resolvedTheme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
        </Button>

        <div className="relative shrink-0" ref={userMenuRef}>
          <button
            type="button"
            className="flex h-8 w-8 items-center justify-center rounded-full bg-primary text-xs font-semibold text-primary-foreground"
            onClick={() => setUserMenuOpen((v) => !v)}
            aria-label="用户菜单"
          >
            {(user?.realName ?? user?.username ?? '?').slice(0, 1)}
          </button>
          {userMenuOpen ? (
            <div className="absolute right-0 top-full z-50 mt-1 w-48 rounded-md border bg-popover p-1 shadow-card">
              <div className="flex items-center gap-2 border-b px-2.5 py-2">
                <UserRound className="h-4 w-4 text-muted-foreground" />
                <div className="min-w-0">
                  <div className="truncate text-sm font-medium">
                    {user?.realName ?? user?.username}
                  </div>
                  <div className="truncate text-xs text-muted-foreground">{user?.username}</div>
                </div>
              </div>
              <Link
                to="/change-password"
                className="mt-1 flex w-full items-center gap-2 rounded-md px-2.5 py-2 text-sm hover:bg-accent"
                onClick={() => setUserMenuOpen(false)}
              >
                修改密码
              </Link>
              <button
                type="button"
                className="flex w-full items-center gap-2 rounded-md px-2.5 py-2 text-sm text-destructive hover:bg-accent"
                onClick={() => void handleLogout()}
              >
                <LogOut className="h-4 w-4" />
                退出登录
              </button>
            </div>
          ) : null}
        </div>
      </header>

      {/* 设计稿：侧栏常驻（非抽屉），与主区并排；min-h-0 + 侧栏 h-0/flex-1 保证菜单可滚 */}
      <div className="flex min-h-0 flex-1 overflow-hidden">
        {!hideSidebar ? (
        <aside
          className={cn(
            'flex h-full min-h-0 shrink-0 flex-col overflow-hidden border-r border-sidebar-border bg-sidebar text-sidebar-foreground',
            collapsed ? 'w-16' : 'w-56',
          )}
        >
          <div className={cn('flex items-center gap-2.5 border-b border-sidebar-border px-3 py-3', collapsed && 'justify-center')}>
            <span
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md text-white shadow-sm"
              style={{
                backgroundImage: 'linear-gradient(135deg, hsl(243 75% 64%), hsl(262 70% 58%))',
              }}
            >
              <AppIcon className="h-4 w-4" strokeWidth={2} />
            </span>
            {!collapsed ? (
              <div className="min-w-0">
                <div className="truncate text-[0.9rem] font-semibold leading-tight">
                  {activeAppName}
                </div>
                <div className="truncate text-[0.68rem] uppercase tracking-[0.04em] text-sidebar-muted">
                  {activeAppCode}
                </div>
              </div>
            ) : null}
          </div>

          {isIframeApp ? (
            <div className="flex flex-1 items-center justify-center px-3 text-center text-xs text-sidebar-muted">
              {collapsed ? null : '远程页面，无本地菜单'}
            </div>
          ) : (
            <SideNav
              nodes={navNodes}
              pathname={location.pathname}
              collapsed={collapsed}
              expanded={navExpanded}
              onToggleBranch={handleToggleBranch}
              onExpandBranch={handleExpandBranch}
              sectionLabel={
                activeAppCode === 'task'
                  ? '工作台'
                  : activeAppCode === 'system'
                  ? '管理与治理'
                  : activeAppCode === 'kb'
                    ? '知识管理'
                    : activeAppCode === 'agent'
                      ? '智能体运营'
                      : activeAppCode === 'iqd'
                        ? '问数'
                        : activeAppCode === 'finance'
                          ? '财务辅助 · 银行账目'
                          : undefined
              }
            />
          )}

          <div className="border-t border-sidebar-border p-2">
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className={cn('w-full justify-start text-sidebar-muted', collapsed && 'justify-center px-0')}
              onClick={() => setCollapsed((v) => !v)}
            >
              <Menu className="h-4 w-4" />
              {!collapsed ? <span>折叠侧栏</span> : null}
            </Button>
          </div>
        </aside>
        ) : null}

        <div className="flex h-full min-h-0 min-w-0 flex-1 flex-col overflow-hidden">
          {isRemoteApp ? null : <TabBar />}
          <main className="flex min-h-0 flex-1 flex-col overflow-hidden bg-background">
            {/* remote 子应用自带侧栏与页内边距，壳子不再叠加 p-4/p-6，否则左栏与内容间出现双份留白 */}
            <div
              className={cn(
                'relative flex min-h-0 flex-1 flex-col overflow-hidden',
                !isRemoteApp && 'p-4 md:p-6',
              )}
            >
              <KeepAliveOutlet />
            </div>
          </main>
        </div>
      </div>

      <CommandPalette open={cmdOpen} onOpenChange={setCmdOpen} />
      <CopilotPanel open={copilotOpen} onOpenChange={setCopilotOpen} />
    </div>
  );
}
