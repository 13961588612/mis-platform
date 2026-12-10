/**
 * ADR-023：ProcessShell 表单区嵌挂远程 micro-app 只读页。
 *
 * name 使用 `form-embed-{ownerApp}-{formCode}`，避免与整页 `/remote/{app}` 的 name 冲突。
 */
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import microApp from '@micro-zoe/micro-app';
import { useAuthStore } from '@/stores/auth-store';
import { getRemoteApp } from '@/lib/nav/remote-apps';
import { MicroAppLoadCurtain } from '@/components/layout/micro-app-load-curtain';
import { Button } from '@/components/ui/button';
import { resolveRemoteViewPath } from './lib/resolve-remote-view-path';

export interface RemoteFormEmbedProps {
  formCode: string;
  ownerApp: string;
  remoteViewPath: string;
  recordId?: string | null;
  instanceId?: string | null;
  /** 嵌挂失败时展示的 form_data 原文（快照兜底）。 */
  formDataFallback?: string | null;
  onRetry?: () => void;
}

export function RemoteFormEmbed({
  formCode,
  ownerApp,
  remoteViewPath,
  recordId,
  instanceId,
  formDataFallback,
  onRetry,
}: RemoteFormEmbedProps) {
  const meta = getRemoteApp(ownerApp);
  const token = useAuthStore((s) => s.accessToken);
  const user = useAuthStore((s) => s.user);
  const permissions = useAuthStore((s) => s.permissions);
  const wrapRef = useRef<HTMLDivElement>(null);
  const [bootKey, setBootKey] = useState(0);
  const [phase, setPhase] = useState<'loading' | 'ready' | 'error'>('loading');
  const [progress, setProgress] = useState(8);
  const [hint, setHint] = useState('正在加载远程表单…');
  const [showRaw, setShowRaw] = useState(false);

  const appName = useMemo(
    () => `form-embed-${ownerApp}-${formCode}`.replace(/[^a-zA-Z0-9_-]/g, '_'),
    [ownerApp, formCode],
  );

  const defaultPage = useMemo(
    () =>
      resolveRemoteViewPath(remoteViewPath, {
        formCode,
        recordId,
        instanceId,
      }),
    [remoteViewPath, formCode, recordId, instanceId],
  );

  const pushSession = useCallback(() => {
    if (!token) return;
    microApp.forceSetData(appName, {
      type: 'AUTH_TOKEN',
      token,
      user,
      permissions,
      formEmbed: {
        formCode,
        recordId,
        instanceId,
        mode: 'readonly',
        path: defaultPage,
      },
    });
  }, [appName, token, user, permissions, formCode, recordId, instanceId, defaultPage]);

  useEffect(() => {
    pushSession();
  }, [pushSession]);

  /** pure 模式下再推一次虚拟路由，确保落到只读页（避免停在子应用首页）。 */
  useEffect(() => {
    if (phase !== 'ready' || !defaultPage) return;
    try {
      void microApp.router.push({ name: appName, path: defaultPage });
    } catch {
      // 旧版 micro-app 无 router 时忽略
    }
  }, [phase, appName, defaultPage]);

  useEffect(() => {
    setPhase('loading');
    setProgress(8);
    setHint('正在加载远程表单…');
  }, [appName, bootKey, defaultPage]);

  useEffect(() => {
    if (phase !== 'loading') return;
    const id = window.setInterval(() => {
      setProgress((p) => (p >= 90 ? p : Math.min(90, p + 2 + Math.random() * 4)));
    }, 400);
    return () => window.clearInterval(id);
  }, [phase, bootKey]);

  useLayoutEffect(() => {
    const el = wrapRef.current?.querySelector('micro-app');
    if (!el) return;
    let hideTimer: number | undefined;
    let settled = false;
    const bump = (n: number, text: string) => {
      setProgress((p) => Math.max(p, n));
      setHint(text);
    };
    const finish = () => {
      pushSession();
      if (settled) return;
      settled = true;
      setProgress(100);
      setHint('即将展示…');
      hideTimer = window.setTimeout(() => setPhase('ready'), 260);
    };
    const onError = () => setPhase('error');
    el.addEventListener('created', () => bump(22, '正在拉取子应用…'));
    el.addEventListener('beforemount', () => bump(58, '正在启动只读页…'));
    el.addEventListener('mounted', finish);
    el.addEventListener('aftershow', finish);
    el.addEventListener('error', onError);
    return () => {
      window.clearTimeout(hideTimer);
      el.removeEventListener('error', onError);
    };
  }, [appName, bootKey, pushSession]);

  if (!meta) {
    return (
      <div
        className="rounded-md border border-destructive/40 bg-destructive/5 p-3 text-[13px]"
        data-testid="remote-form-embed-missing-app"
      >
        <p className="font-medium text-destructive">未注册远程应用「{ownerApp}」</p>
        <p className="mt-1 text-muted-foreground">请确认门户已加载 runtime=remote 的 sys_app，或配置 VITE_*_ENTRY。</p>
        {formDataFallback ? (
          <details className="mt-2">
            <summary className="cursor-pointer text-muted-foreground">查看 form_data 快照</summary>
            <pre className="mt-1 max-h-48 overflow-auto rounded bg-muted p-2 text-[11px]">{formDataFallback}</pre>
          </details>
        ) : null}
      </div>
    );
  }

  if (!defaultPage) {
    return (
      <div className="rounded-md border border-destructive/40 bg-destructive/5 p-3 text-[13px]">
        <p className="font-medium text-destructive">remoteViewPath 无效</p>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-2" data-testid="remote-form-embed">
      {/*
        必须写确定 height（不能只 min-height）：globals.css 把 micro-app / micro-app-body
        设为 height:100%（整页远程子应用滚动用）。父级只有 min-height 时百分比高度塌成 0，
        中间出现一块空白框，表单其实已挂在 0 高的 micro-app-body 里。
      */}
      <div
        ref={wrapRef}
        className="relative h-[min(70vh,640px)] min-h-[420px] w-full overflow-hidden rounded-md border"
      >
        {/*
          审批页 URL 是 /task/process-view/{id}，不能用 native + baseroute=/remote/{app}：
          子应用会拿宿主地址去匹配 basename，对不上就整页空白（Router won't render）。
          pure：路由与地址栏隔离；不设 baseroute，子应用用自身 BASE_URL + default-page。
        */}
        <micro-app
          key={bootKey}
          name={appName}
          url={meta.entry}
          default-page={defaultPage}
          router-mode="pure"
          iframe
          className="block h-full min-h-full w-full"
          onMounted={pushSession}
          onAftershow={pushSession}
        />
        <MicroAppLoadCurtain
          visible={phase !== 'ready'}
          error={phase === 'error'}
          progress={progress}
          title={meta.title}
          hint={hint}
          onRetry={() => {
            setBootKey((k) => k + 1);
            onRetry?.();
          }}
        />
      </div>
      {phase === 'error' || formDataFallback ? (
        <div className="flex flex-wrap items-center gap-2">
          {formDataFallback ? (
            <Button type="button" size="sm" variant="outline" onClick={() => setShowRaw((v) => !v)}>
              {showRaw ? '收起快照' : '展开 form_data 快照'}
            </Button>
          ) : null}
        </div>
      ) : null}
      {showRaw && formDataFallback ? (
        <pre className="max-h-56 overflow-auto rounded border bg-muted p-2 text-[11px]">{formDataFallback}</pre>
      ) : null}
    </div>
  );
}
