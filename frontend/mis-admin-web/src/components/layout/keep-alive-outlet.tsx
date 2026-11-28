import {
  lazy,
  Suspense,
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type ComponentType,
} from 'react';
import { useLocation } from 'react-router-dom';
import microApp from '@micro-zoe/micro-app';
import { joinAppPath } from '@/lib/app-base';
import { cn } from '@/lib/utils';
import { MicroAppLoadCurtain } from '@/components/layout/micro-app-load-curtain';
import { useTabStore } from '@/stores/tab-store';
import { useAuthStore } from '@/stores/auth-store';
import { getIframeApp, useIframeRegistryVersion } from '@/lib/nav/iframe-apps';
import {
  getRemoteApp,
  remoteCodeFromPath,
  useRemoteRegistryVersion,
} from '@/lib/nav/remote-apps';
import { INTRANET_ONLY_HINT, isIntranetPathBlocked } from '@/lib/nav/intranet-app';
import { DashboardPage } from '@/features/dashboard/dashboard-page';
// P0-5：/portal 归位进 AppLayout 后，门户页面也由本组件渲染（与 /task/* 同构）
import { PortalPage } from '@/features/portal/portal-page';
import {
  AppManagePage,
  ConfigPage,
  EmployeePage,
  ModulePage,
} from '@/features/system/admin-list-page';
import { PostManagePage } from '@/features/system/post/post-manage-page';
import { UserListPage } from '@/features/system/user/user-list-page';
import { OrgListPage } from '@/features/system/org/org-list-page';
import { DeptManagePage } from '@/features/system/dept/dept-manage-page';
import { RoleListPage } from '@/features/system/role/role-list-page';
import { MenuManagePage } from '@/features/system/menu/menu-manage-page';
import { DictManagePage } from '@/features/system/dict/dict-manage-page';
import { LoginLogListPage, OperLogListPage } from '@/features/monitor/log-pages';
import { TaskMySentPage } from '@/features/taskflow/my-sent-page';
import { TaskMyProcessedPage } from '@/features/taskflow/my-processed-page';
import { InboxPage } from '@/features/taskflow/inbox-page';
import { TaskListPage } from '@/features/taskflow/task-list-page';
import { ProcessDetailPage } from '@/features/taskflow/process-detail-page';
import { FormTestPage } from '@/features/taskflow/form-test-page';
import { AuditOpPage } from '@/features/system/audit/audit-op-page';
import { ExecMonitorPage } from '@/features/system/exec-monitor/exec-monitor-page';
import { WorkflowDesignerPage } from '@/features/system/workflow-designer/designer-page';
import { WorkflowDefinitionPage } from '@/features/system/workflow-designer/definitions-page';
import { BizCategoryManagePage } from '@/features/system/biz-category/biz-category-manage-page';
import { FormDefinitionManagePage } from '@/features/biz/forms/form-definition-manage-page';
import { KbOverviewPage } from '@/features/kb/kb-overview-page';
import { KbCategoryPage } from '@/features/kb/category/kb-category-page';
import { KbLibraryPage } from '@/features/kb/library/kb-library-page';
import { KbLibraryDetailPage } from '@/features/kb/library/kb-library-detail-page';
import { KbDocumentPage } from '@/features/kb/document/kb-document-page';
import { KbPermissionPage } from '@/features/kb/permission/kb-permission-page';
import { KbQaPage } from '@/features/kb/qa/kb-qa-page';
import { KbHitTestPage } from '@/features/kb/hittest/kb-hit-test-page';
import { KbSynonymPage } from '@/features/kb/synonym/kb-synonym-page';
import { KbOperationsPage } from '@/features/kb/operations/kb-operations-page';
import { KbEnginePage } from '@/features/kb/engine/kb-engine-page';
import {
  AgentAgentDetailPage,
  AgentAgentsPage,
  AgentApprovalsPage,
  AgentCatalogPage,
  AgentChatPage,
  AgentDispatchPage,
  AgentFeedbackPage,
  AgentMcpPage,
  AgentMonitorPage,
  AgentOverviewPage,
  AgentSessionsPage,
  AgentSkillsPage,
  AgentWecomPage,
} from '@/features/agent/pages';
import { TerminalsPage } from '@/features/finance/bank-account/pos-account/terminals-page';
import { SktPage } from '@/features/finance/bank-account/pos-account/skt-page';
import { ReconcilePage } from '@/features/finance/bank-account/pos-account/reconcile-page';
import { MarksPage } from '@/features/finance/bank-account/pos-account/marks-page';
import { flattenSystemNavLeaves } from '@/lib/nav/system-nav';
import { flattenKbNavLeaves } from '@/lib/nav/kb-nav';
import { flattenAgentNavLeaves } from '@/lib/nav/agent-nav';
import { flattenIqdNavLeaves } from '@/lib/nav/iqd-nav';
import { flattenFinanceNavLeaves } from '@/lib/nav/finance-nav';
import { flattenTaskNavLeaves } from '@/lib/nav/task-nav';

// ---------------------------------------------------------------------------
// T09/T10 存量页：路由级懒加载（React.lazy + Suspense，每路由独立 chunk ≤80KB/页）。
// 页面文件默认导出组件；chunk 首访进入时才拉取。
// ---------------------------------------------------------------------------
const LazyDataQueryPage = lazy(() => import('@/features/agent/ai/data-query-page'));
const LazyApprovalCenterPage = lazy(() => import('@/features/agent/ai/approval-center-page'));
const LazyMonitorDashboardPage = lazy(() => import('@/features/agent/ai/monitor-dashboard-page'));
// W2 问数管理（/iqd/*，懒加载；V77 路由前缀由 /ai/iqd 迁至 /iqd）
// v1.11（Q2=是）：问数域目录由 features/agent/ai/iqd 迁移至 features/agent/iqd（命名边界对齐）
const LazyIqdConfigPage = lazy(() => import('@/features/agent/iqd/iqd-config-page'));
const LazyIqdCatalogPage = lazy(() => import('@/features/agent/iqd/iqd-catalog-page'));
const LazyIqdScopePage = lazy(() => import('@/features/agent/iqd/iqd-scope-page'));
const LazyIqdTestChatPage = lazy(() => import('@/features/agent/iqd/iqd-test-chat-page'));
const LazyIqdTracePage = lazy(() => import('@/features/agent/iqd/iqd-trace-page'));
const LazyIqdEnhancePage = lazy(() => import('@/features/agent/iqd/iqd-enhance-page'));
const LazyIqdReportAdminPage = lazy(() => import('@/features/agent/iqd/iqd-report-admin-page'));
const LazyIqdInstructionPage = lazy(() => import('@/features/agent/iqd/iqd-instruction-page'));
// v1.11 建模台主页（MR-S1，T01 仅页面壳；三栏与画布在 T02 补全）
const LazyIqdModelingPage = lazy(() => import('@/features/agent/iqd/iqd-modeling-page'));
const LazyIqdMappingPage = lazy(() => import('@/features/agent/iqd/iqd-mapping-page'));

/** 懒加载页面的 Suspense 占位（轻量，避免白屏闪烁）。 */
function LazyPageFallback() {
  return (
    <div className="flex min-h-[40vh] items-center justify-center text-sm text-muted-foreground">
      页面加载中…
    </div>
  );
}

export { registerIframeApps } from '@/lib/nav/iframe-apps';

function ForbiddenPage() {
  return (
    <div className="flex min-h-[40vh] items-center justify-center">
      <div className="rounded-lg border bg-card p-8 text-center shadow-card">
        <h1 className="text-xl font-semibold">403 无权限</h1>
        <p className="mt-2 text-sm text-muted-foreground">你没有访问该页面的权限。</p>
      </div>
    </div>
  );
}

/** 远程页面：iframe 嵌入 */
function IframePage({ basePath, title }: { basePath: string; title: string }) {
  return (
    <iframe
      src={basePath}
      className="flex-1 min-h-0 w-full border-0"
      title={title}
      sandbox="allow-scripts allow-same-origin allow-forms allow-popups"
    />
  );
}

/**
 * micro-app 远程子应用：壳内融合渲染（独立运行时，与 React 组件不同生命周期）。
 * baseroute 下发为子应用 __MICRO_APP_BASE_ROUTE__；keep-alive 由 micro-app 内置保活。
 * 令牌：getData/addDataListener 接收 forceSetData 下发的 AUTH_TOKEN（含 keep-alive aftershow）。
 */
function RemotePage({ code }: { code: string }) {
  const meta = getRemoteApp(code);
  const token = useAuthStore((s) => s.accessToken);
  const user = useAuthStore((s) => s.user);
  const permissions = useAuthStore((s) => s.permissions);
  const wrapRef = useRef<HTMLDivElement>(null);
  const [bootKey, setBootKey] = useState(0);
  const [phase, setPhase] = useState<'loading' | 'ready' | 'error'>('loading');
  const [progress, setProgress] = useState(8);
  const [hint, setHint] = useState('正在连接应用…');
  // iframe 模式下 setData 早于子应用就绪会丢；keep-alive 唤回只走 aftershow、不走 mounted。
  // 一律 forceSetData：令牌变化、首次 mounted、缓存 aftershow 都把当前会话推给子应用。
  const pushSession = useCallback(() => {
    if (!token) return;
    microApp.forceSetData(code, { type: 'AUTH_TOKEN', token, user, permissions });
  }, [code, token, user, permissions]);
  useEffect(() => {
    pushSession();
  }, [pushSession]);
  useEffect(() => {
    setPhase('loading');
    setProgress(8);
    setHint('正在连接应用…');
  }, [code, bootKey]);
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
      setHint('即将进入…');
      hideTimer = window.setTimeout(() => setPhase('ready'), 260);
    };
    const onCreated = () => bump(22, '正在拉取资源…');
    const onBeforemount = () => bump(58, '正在启动应用…');
    const onError = () => setPhase('error');
    el.addEventListener('created', onCreated);
    el.addEventListener('beforemount', onBeforemount);
    el.addEventListener('mounted', finish);
    el.addEventListener('aftershow', finish);
    el.addEventListener('error', onError);
    return () => {
      window.clearTimeout(hideTimer);
      el.removeEventListener('created', onCreated);
      el.removeEventListener('beforemount', onBeforemount);
      el.removeEventListener('mounted', finish);
      el.removeEventListener('aftershow', finish);
      el.removeEventListener('error', onError);
    };
  }, [code, bootKey, pushSession]);
  if (!meta) return null;
  return (
    <div ref={wrapRef} className="relative flex min-h-0 flex-1 flex-col">
      {/* baseroute 须与浏览器地址前缀一致（/mis/remote/imap）；只写 /remote/imap 时 iframe 会嵌成壳页面 */}
      <micro-app
        key={bootKey}
        name={code}
        url={meta.entry}
        baseroute={joinAppPath(`/remote/${code}`)}
        router-mode="native"
        keep-alive
        iframe
        className="block min-h-0 w-full flex-1"
        onMounted={pushSession}
        onAftershow={pushSession}
      />
      <MicroAppLoadCurtain
        visible={phase !== 'ready'}
        error={phase === 'error'}
        progress={progress}
        title={meta.title}
        hint={hint}
        onRetry={() => setBootKey((k) => k + 1)}
      />
    </div>
  );
}

const PAGE_MAP: Record<string, ComponentType> = {
  '/portal': PortalPage,
  '/dashboard': DashboardPage,
  '/403': ForbiddenPage,
  '/system/user': UserListPage,
  '/system/org': OrgListPage,
  '/system/dept': DeptManagePage,
  '/system/employee': EmployeePage,
  '/system/post': PostManagePage,
  '/system/app': AppManagePage,
  '/system/module': ModulePage,
  '/system/role': RoleListPage,
  '/system/menu': MenuManagePage,
  '/system/dict': DictManagePage,
  '/system/config': ConfigPage,
  // 业务分类（biz_category）：租户通用邻接树，租户通用业务类型载体（与 APP 无关）
  '/system/biz-category': BizCategoryManagePage,
  '/monitor/login-log': LoginLogListPage,
  '/monitor/oper-log': OperLogListPage,
  '/system/audit-op': AuditOpPage,
  '/system/exec-monitor': ExecMonitorPage,
  // 任务流：流程维度（工作台）+ 管理维度（流程中心）
  '/task/inbox': InboxPage,
  // 注：流程详情 `/task/process/:id` 是动态路径，登记在下方 DYNAMIC_PAGES（前缀匹配），
  // 放进PAGE_MAP 会被 `PAGE_MAP[path]` 精确匹配miss ⇒ 落到「页面不存在」。
  '/task/pending': TaskListPage,
  '/task/my-sent': TaskMySentPage,
  '/task/my-processed': TaskMyProcessedPage,
  '/system/form-test': FormTestPage,
  // 编排已 Dialog 化：本路由保留为重定向壳（进来后 replace 回流程定义页），
  // 但 **不能注销** —— V123 的 sys_menu 95007 与 V128 绑在它上面的两个 sys_menu_api
  //（取消发布 / PUT 更新定义）都还指着这个 path，注销会让菜单解析不到页面。
  '/system/workflow/designer': WorkflowDesignerPage,
  '/system/workflow/definitions': WorkflowDefinitionPage,
  // 业务 · 表单注册（对齐 system-nav 的「表单管理」branch 叶子 /system/forms）
  '/system/forms': FormDefinitionManagePage,
  // 知识库子系统（路径与 V13__kb_seed.sql / V17__kb_hittest_perms.sql 的 sys_menu.path 一一对应）
  '/kb/overview': KbOverviewPage,
  '/kb/categories': KbCategoryPage,
  '/kb/libraries': KbLibraryPage,
  '/kb/documents': KbDocumentPage,
  '/kb/permissions': KbPermissionPage,
  '/kb/qa': KbQaPage,
  '/kb/hit-test': KbHitTestPage,
  '/kb/synonyms': KbSynonymPage,
  '/kb/operations': KbOperationsPage,
  '/kb/engine': KbEnginePage,
  // 智能体运营控制台（路径与 V19__agent_ops_seed.sql 的 sys_menu.path 一一对应）
  '/agent/overview': AgentOverviewPage,
  '/agent/chat': AgentChatPage,
  '/agent/sessions': AgentSessionsPage,
  '/agent/feedback': AgentFeedbackPage,
  '/agent/agents': AgentAgentsPage,
  '/agent/catalog': AgentCatalogPage,
  '/agent/dispatch': AgentDispatchPage,
  '/agent/skills': AgentSkillsPage,
  '/agent/skills/permissions': AgentSkillsPage,
  '/agent/mcp': AgentMcpPage,
  '/agent/channels/wecom': AgentWecomPage,
  '/agent/monitor': AgentMonitorPage,
  '/agent/approvals': AgentApprovalsPage,
  // T10：存量页迁移（审批中心 / 系统监控；知识库问答与 Skill 管理已下线）
  '/ai/approvals': LazyApprovalCenterPage,
  '/ai/monitor': LazyMonitorDashboardPage,
  // W2：问数管理（V77 独立门户应用 iqd，路由迁 /iqd/*；组件不变）
  '/iqd/data-query': LazyDataQueryPage,
  '/iqd/config': LazyIqdConfigPage,
  '/iqd/catalog': LazyIqdCatalogPage,
  '/iqd/scope': LazyIqdScopePage,
  '/iqd/mapping': LazyIqdMappingPage,
  '/iqd/test-chat': LazyIqdTestChatPage,
  '/iqd/traces': LazyIqdTracePage,
  '/iqd/enhance': LazyIqdEnhancePage,
  '/iqd/reports': LazyIqdReportAdminPage,
  '/iqd/instruction': LazyIqdInstructionPage,
  // v1.11 建模台主页（V87 sys_menu 92600 / IQD_NAV 同步登记）
  '/iqd/modeling': LazyIqdModelingPage,
  // V86：财务辅助 · POS 对账
  '/finance/bank-account/pos-account/terminals': TerminalsPage,
  '/finance/bank-account/pos-account/skt': SktPage,
  '/finance/bank-account/pos-account/reconcile': ReconcilePage,
  '/finance/bank-account/pos-account/marks': MarksPage,
};

export const KEEP_ALIVE_META: Record<string, { title: string; icon?: string }> = Object.fromEntries(
  [
    ...flattenSystemNavLeaves(),
    ...flattenKbNavLeaves(),
    ...flattenAgentNavLeaves(),
    ...flattenIqdNavLeaves(),
    ...flattenFinanceNavLeaves(),
    ...flattenTaskNavLeaves(),
  ].map((i) => [i.path, { title: i.title, icon: i.icon }]),
);

/**
 * 动态明细路由规则（L-06 起引入）。
 *
 * <p>`PAGE_MAP` 是**精确路径**匹配，`/kb/libraries/12` 这类带 ID 的明细页命不中。
 * 这里补一层前缀匹配：`prefix` 之后剩余的段数不得超过 `maxSegments`（默认 1），
 * 避免 `/kb/libraries/12/documents` 这种更深的路径被误吞。
 *
 * <p>`maxSegments` 用于带二级 Tab 的明细页：智能体的
 * `/agent/agents/:id/skills|config|coordination` 剩两段，必须显式放宽到 2，
 * 否则会落到「页面不存在」。
 *
 * <p>明细页不进侧栏（不写入 KB_NAV / AGENT_NAV），但需要独立的 Tab 标题——否则详情 Tab
 * 会沿用列表页的「知识库」标题，同时开多个详情时完全无法区分。
 */
interface DynamicPageRule {
  prefix: string;
  component: ComponentType;
  title: string;
  icon: string;
  /** 前缀之后允许的最大路径段数，缺省 1（即只允许 `/prefix/{id}`）。 */
  maxSegments?: number;
}

const DYNAMIC_PAGES: DynamicPageRule[] = [
  {
    prefix: '/kb/libraries/',
    component: KbLibraryDetailPage,
    title: '知识库详情',
    icon: 'Database',
  },
  // 任务流 · 流程详情（不进侧栏）。门户卡片 / 我的待办 / 我发起的 / 我审批的 共 7 处跳转
  // 都指向 `/task/process/{实例ID}`，必须走前缀匹配；单段 ID 故maxSegments 缺省 1。
  {
    prefix: '/task/process/',
    component: ProcessDetailPage,
    title: '流程详情',
    icon: 'Workflow',
  },
  // 智能体运营控制台：Agent 详情子路由（V19: type=2 + visible=0，不进侧栏）。
  // 覆盖 `/agent/agents/:id` 与 `/agent/agents/:id/{skills|config|coordination}`，
  // 故 maxSegments = 2；更深的路径仍不误吞。
  // 顶栏主 Tab 去重见 `lib/workspace-tab-id.ts`（同 agent 二级 Tab 共用一个主 Tab）。
  {
    prefix: '/agent/agents/',
    component: AgentAgentDetailPage,
    title: 'Agent 详情',
    icon: 'Bot',
    maxSegments: 2,
  },
];

/** 命中动态明细规则则返回该规则，否则 null。 */
function matchDynamicPage(path: string): DynamicPageRule | null {
  for (const rule of DYNAMIC_PAGES) {
    if (!path.startsWith(rule.prefix)) continue;
    const rest = path.slice(rule.prefix.length);
    if (rest === '') continue;
    const segments = rest.split('/');
    // 尾部空段（`/agent/agents/7/`）视为无效，避免多出一个重复 Tab
    if (segments.some((s) => s === '')) continue;
    if (segments.length > (rule.maxSegments ?? 1)) continue;
    return rule;
  }
  return null;
}

/** 解析路径对应的页面组件：先精确后动态，都没有则 null（渲染「页面不存在」）。 */
export function resolvePageComponent(path: string): ComponentType | null {
  return PAGE_MAP[path] ?? matchDynamicPage(path)?.component ?? null;
}

/**
 * 解析动态明细页的 Tab 元信息；非明细路径返回 null。
 *
 * <p>供 AppLayout 在 `navItem`（按前缀匹配到列表页）**之前**取用，
 * 保证详情 Tab 的标题是「知识库详情」而不是列表页的「知识库」。
 */
export function resolveDynamicPageMeta(path: string): { title: string; icon: string } | null {
  const rule = matchDynamicPage(path);
  return rule ? { title: rule.title, icon: rule.icon } : null;
}

/** 按已打开 Tab 缓存页面实例；切 Tab 仅显隐，关闭 Tab 才卸载。host/iframe/remote 统一在此渲染。 */
export function KeepAliveOutlet() {
  const location = useLocation();
  const tabs = useTabStore((s) => s.tabs);
  // 订阅注册表，避免 register 后不重渲染
  useIframeRegistryVersion();
  useRemoteRegistryVersion();

  /**
   * 壳子侧栏 remote 菜单导航同步。
   *
   * <p>micro-app native 模式下，壳子用 react-router pushState 改 URL 不触发 popstate，
   * micro-app 感知不到 URL 变化 → iframe 内子应用不跳转（菜单点过去内容不变）。
   * 这里在 remote 子路径变化时主动调用 microApp.router.replace 驱动子应用路由。
   *
   * <p>path 必须传包含 baseroute 的完整浏览器路径（如 /mis/remote/recon/datasources）：
   * micro-app 以 proxyWindow.location.href 为 base 解析，传相对子路径会丢掉 baseroute 前缀。
   */
  useEffect(() => {
    const code = remoteCodeFromPath(location.pathname);
    if (!code) return;
    microApp.router
      .replace({ name: code, path: joinAppPath(location.pathname) })
      .catch(() => {
        /* 子应用尚未渲染完成（首次挂载/资源加载中）时 replace 会 reject，忽略即可 */
      });
  }, [location.pathname]);

  // Tab 按完整路径保存：remote 子应用每个子页独立占一个 Tab。
  const active = location.pathname;
  const paths = new Set(tabs.map((t) => t.path));
  paths.add(active);

  const activeIframeCode = active.startsWith('/iframe/') ? active.slice('/iframe/'.length) : null;
  const activeIframe = activeIframeCode ? getIframeApp(activeIframeCode) : null;
  const activeRemoteCode = remoteCodeFromPath(active);
  const activeRemote = activeRemoteCode ? getRemoteApp(activeRemoteCode) : null;
  const activeHostMissing = !activeIframeCode && !activeRemoteCode && !resolvePageComponent(active);
  const activeIframeMissing = Boolean(activeIframeCode) && !activeIframe;
  const activeRemoteMissing = Boolean(activeRemoteCode) && !activeRemote;

  /**
   * remote 子应用渲染策略。
   *
   * <p>侧栏菜单、页内多 Tab、Tab 保活都由子应用自己负责（壳子在 remote 模式下隐藏
   * 侧栏与 TabBar）；壳子这里只挂当前激活 code 的一个 `<micro-app>` 实例。
   * 壳子 URL 仍随子应用路由同步（micro-app native 模式 + 上方 router.afterEach 守卫）。
   */

  return (
    <div className="relative h-full min-h-0 w-full flex-1 overflow-hidden">
      {[...paths].map((path) => {
        const isActive = path === active;
        const iframeCode = path.startsWith('/iframe/') ? path.slice('/iframe/'.length) : null;
        const iframeMeta = iframeCode ? getIframeApp(iframeCode) : null;
        const remoteCode = remoteCodeFromPath(path);

        if (iframeCode) {
          if (!iframeMeta) return null;
          return (
            <div
              key={path}
              className={cn(
                'absolute inset-0 flex flex-col bg-background',
                isActive ? 'z-10' : 'pointer-events-none z-0 hidden',
              )}
              aria-hidden={!isActive}
            >
              <IframePage basePath={iframeMeta.basePath} title={iframeMeta.title} />
            </div>
          );
        }

        // remote Tab：由下方「每 code 一个实例」统一渲染，这里不按 Tab 挂载
        if (remoteCode) return null;

        const Comp = resolvePageComponent(path);
        if (!Comp) return null;
        return (
          <div
            key={path}
            className={cn(
              // 铺满主区；overflow-auto 作为无内部滚动区页面的兜底（有内部 overflow-auto 时优先滚内层）
              // bg-background：避免透明页透出 Keep-alive 下层（如建模台 ReactFlow）
              'absolute inset-0 min-h-0 flex-col overflow-auto bg-background',
              // inactive 用 hidden（display:none）：仅 invisible 时 ReactFlow 高 z-index 节点仍可能透到前台 Tab
              isActive ? 'z-10 flex' : 'pointer-events-none z-0 hidden',
            )}
            aria-hidden={!isActive}
          >
            {/* Suspense 包裹：懒加载路由（存量页 /ai/*）chunk 拉取时展示占位 */}
            <Suspense fallback={<LazyPageFallback />}>
              <Comp />
            </Suspense>
          </div>
        );
      })}

      {activeRemoteCode && !isIntranetPathBlocked(active) ? (
        <div key={`remote-${activeRemoteCode}`} className="absolute inset-0 flex flex-col">
          <RemotePage code={activeRemoteCode} />
        </div>
      ) : null}
      {activeRemoteCode && isIntranetPathBlocked(active) ? (
        <div className="flex flex-1 items-center justify-center px-6 text-center text-sm text-amber-800">
          {INTRANET_ONLY_HINT}
        </div>
      ) : null}

      {activeIframeMissing ? (
        <div className="flex flex-1 items-center justify-center text-sm text-muted-foreground">
          正在加载远程应用…
        </div>
      ) : null}
      {activeRemoteMissing ? (
        <div className="flex flex-1 items-center justify-center text-sm text-muted-foreground">
          正在加载远程应用…
        </div>
      ) : null}
      {activeHostMissing ? (
        <div className="flex flex-1 items-center justify-center text-sm text-muted-foreground">
          页面不存在
        </div>
      ) : null}
    </div>
  );
}
