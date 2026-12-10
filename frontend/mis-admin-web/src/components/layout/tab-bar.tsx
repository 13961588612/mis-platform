import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { ChevronLeft, ChevronRight, Pin, X } from 'lucide-react';
import { cn } from '@/lib/utils';
import { useTabStore } from '@/stores/tab-store';
import { useAuthStore } from '@/stores/auth-store';
import { resolveNavIcon } from '@/lib/nav/icons';
import { resolveActiveHostAppCode } from '@/lib/nav/host-apps';
import { isTabIsolationEnabled, DEFAULT_TAB_APP_CODE } from '@/lib/tabs-config';

const SCROLL_STEP = 200;

export function TabBar() {
  const navigate = useNavigate();
  const location = useLocation();
  const tabs = useTabStore((s) => s.tabs);
  const activeId = useTabStore((s) => s.activeId);
  const activateTab = useTabStore((s) => s.activateTab);
  const closeTab = useTabStore((s) => s.closeTab);
  const closeOthers = useTabStore((s) => s.closeOthers);
  const closeAll = useTabStore((s) => s.closeAll);
  const app = useAuthStore((s) => s.app);
  const [menu, setMenu] = useState<{ x: number; y: number; id: string } | null>(null);
  const scrollerRef = useRef<HTMLDivElement>(null);
  const [canLeft, setCanLeft] = useState(false);
  const [canRight, setCanRight] = useState(false);

  // 与 AppLayout 同口径解析当前 APP（路由前缀优先，回退登录 app）；隔离开启时按此过滤 Tab。
  const activeAppCode = useMemo(
    () => resolveActiveHostAppCode(location.pathname, app?.code),
    [location.pathname, app?.code],
  );

  // 按 APP 隔离（配置项，默认开启）：仅展示当前 APP 的 tab；关闭则回退旧行为（全部展示）。
  // 无 appCode 的 tab（历史遗留 / 初始 pinned 仪表盘）按 system 归属。
  const visibleTabs = useMemo(() => {
    if (!isTabIsolationEnabled()) return tabs;
    return tabs.filter((t) => (t.appCode ?? DEFAULT_TAB_APP_CODE) === activeAppCode);
  }, [tabs, activeAppCode]);

  const updateScrollState = useCallback(() => {
    const el = scrollerRef.current;
    if (!el) {
      setCanLeft(false);
      setCanRight(false);
      return;
    }
    const max = el.scrollWidth - el.clientWidth;
    setCanLeft(el.scrollLeft > 1);
    setCanRight(max > 1 && el.scrollLeft < max - 1);
  }, []);

  useEffect(() => {
    const el = scrollerRef.current;
    if (!el) return;
    updateScrollState();
    el.addEventListener('scroll', updateScrollState, { passive: true });
    const ro = new ResizeObserver(updateScrollState);
    ro.observe(el);
    return () => {
      el.removeEventListener('scroll', updateScrollState);
      ro.disconnect();
    };
  }, [visibleTabs, updateScrollState]);

  useEffect(() => {
    const el = scrollerRef.current;
    if (!el || !activeId) return;
    const activeBtn = Array.from(el.querySelectorAll<HTMLElement>('[data-tab-id]')).find(
      (n) => n.dataset.tabId === activeId,
    );
    if (!activeBtn) return;
    activeBtn.scrollIntoView({ inline: 'nearest', block: 'nearest', behavior: 'smooth' });
    requestAnimationFrame(updateScrollState);
  }, [activeId, visibleTabs, updateScrollState]);

  const scrollBy = (delta: number) => {
    scrollerRef.current?.scrollBy({ left: delta, behavior: 'smooth' });
  };

  if (visibleTabs.length === 0) return null;

  return (
    <div className="relative flex shrink-0 items-end bg-muted">
      {/* 底边分割线铺满栏宽；选中 tab 用自身底色盖住脚下 1px，与下方 bg-card 面板连上。 */}
      <div className="pointer-events-none absolute inset-x-0 bottom-0 z-0 h-px bg-border" />

      {canLeft ? (
        <button
          type="button"
          aria-label="向左滚动标签"
          onClick={() => scrollBy(-SCROLL_STEP)}
          className="relative z-10 mb-0 flex h-9 w-8 shrink-0 items-end justify-center pb-2 text-muted-foreground transition hover:text-foreground"
        >
          <ChevronLeft className="h-4 w-4" />
        </button>
      ) : null}

      <div
        ref={scrollerRef}
        className={cn(
          'relative z-10 flex min-w-0 flex-1 items-end gap-0.5 overflow-x-auto pt-2 pb-px pl-3 [scrollbar-width:none] [-ms-overflow-style:none] [&::-webkit-scrollbar]:hidden',
          canLeft && 'pl-0',
        )}
      >
        {visibleTabs.map((tab) => {
          const active = tab.id === activeId;
          const Icon = resolveNavIcon(tab.icon);
          return (
            <button
              key={tab.id}
              type="button"
              data-tab-id={tab.id}
              onClick={() => {
                activateTab(tab.id);
                navigate(tab.path);
              }}
              onContextMenu={(e) => {
                e.preventDefault();
                setMenu({ x: e.clientX, y: e.clientY, id: tab.id });
              }}
              className={cn(
                'group relative inline-flex h-9 shrink-0 items-center gap-1.5 rounded-t-md border border-b-0 px-2.5 text-[0.8125rem] transition',
                active
                  ? 'z-[1] border-border bg-card text-foreground'
                  : 'border-transparent bg-muted text-muted-foreground hover:bg-accent hover:text-foreground',
              )}
            >
              {tab.pinned ? (
                <Pin className="h-3 w-3 shrink-0 text-primary" />
              ) : (
                <Icon className="h-3.5 w-3.5 shrink-0 opacity-80" />
              )}
              <span className="max-w-[8rem] truncate">{tab.title}</span>
              {!tab.pinned ? (
                <span
                  role="button"
                  tabIndex={-1}
                  className="rounded-full p-0.5 text-muted-foreground hover:bg-muted hover:text-destructive"
                  onClick={(e) => {
                    e.stopPropagation();
                    const next = closeTab(tab.id);
                    if (next) navigate(next);
                    else navigate('/dashboard');
                  }}
                >
                  <X className="h-3 w-3" />
                </span>
              ) : null}
              {active ? (
                <span className="pointer-events-none absolute inset-x-[-1px] bottom-[-1px] z-[1] h-px bg-card" />
              ) : null}
            </button>
          );
        })}
      </div>

      {canRight ? (
        <button
          type="button"
          aria-label="向右滚动标签"
          onClick={() => scrollBy(SCROLL_STEP)}
          className="relative z-10 mb-0 flex h-9 w-8 shrink-0 items-end justify-center pb-2 text-muted-foreground transition hover:text-foreground"
        >
          <ChevronRight className="h-4 w-4" />
        </button>
      ) : null}

      {menu ? (
        <>
          <button
            type="button"
            className="fixed inset-0 z-40 cursor-default"
            aria-label="关闭菜单"
            onClick={() => setMenu(null)}
          />
          <div
            className="fixed z-50 min-w-[9rem] rounded-md border bg-popover p-1 text-sm shadow-card"
            style={{ left: menu.x, top: menu.y }}
          >
            <button
              type="button"
              className="flex w-full rounded-md px-2.5 py-1.5 text-left hover:bg-accent"
              onClick={() => {
                const next = closeTab(menu.id);
                setMenu(null);
                if (next) navigate(next);
              }}
            >
              关闭
            </button>
            <button
              type="button"
              className="flex w-full rounded-md px-2.5 py-1.5 text-left hover:bg-accent"
              onClick={() => {
                closeOthers(menu.id);
                setMenu(null);
                // id 可能因详情族合并 ≠ path，必须导航到保留 Tab 的 path
                const kept = useTabStore.getState().tabs.find((t) => t.id === menu.id);
                navigate(kept?.path ?? menu.id);
              }}
            >
              关闭其他
            </button>
            <button
              type="button"
              className="flex w-full rounded-md px-2.5 py-1.5 text-left hover:bg-accent"
              onClick={() => {
                const next = closeAll();
                setMenu(null);
                navigate(next ?? '/dashboard');
              }}
            >
              关闭全部
            </button>
          </div>
        </>
      ) : null}
    </div>
  );
}
