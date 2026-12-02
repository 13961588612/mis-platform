/**
 * embed 空态：展示当前宿主应用可做的事（问答 + 模板报告），不再写 A2UI 协议旁白。
 */

import { useCallback, useEffect, useMemo, useState } from 'react';
import { FileBarChart2, Loader2, MessageCircle } from 'lucide-react';
import { toast } from 'sonner';
import { cn } from '@/lib/utils';
import { fetchAiReportCatalog, type AiReportCatalogGroup } from '@/lib/api/ai-report';
import { useChatStore } from '@/stores/chat-store';
import { openReportParamCard } from '@/components/chat/report/open-report-param-card';
import { useEmbedStore } from './embedStore';

function contextText(value: unknown): string {
  return typeof value === 'string' ? value.trim() : '';
}

export function EmbedWelcome({ hostId }: { hostId: string }) {
  const pageContext = useEmbedStore((s) => s.pageContext);
  const [groups, setGroups] = useState<AiReportCatalogGroup[]>([]);
  const [loading, setLoading] = useState(true);
  const [preparingCode, setPreparingCode] = useState<string | null>(null);

  const appName = useMemo(() => {
    const ref = pageContext?.contextRef ?? {};
    return (
      contextText(pageContext?.title) ||
      contextText(ref.pageName) ||
      contextText(ref.formName) ||
      contextText(pageContext?.module) ||
      contextText(ref.moduleCode) ||
      (hostId && hostId !== 'anon' && hostId !== 'embed-demo' ? hostId : '') ||
      '当前应用'
    );
  }, [hostId, pageContext]);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const data = await fetchAiReportCatalog();
        const next = (Array.isArray(data) ? data : []).filter((g) => (g.reports?.length ?? 0) > 0);
        if (!cancelled) setGroups(next);
      } catch {
        if (!cancelled) setGroups([]);
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  const openReport = useCallback(async (reportCode: string) => {
    if (preparingCode) return;
    const sid = useChatStore.getState().sessionId;
    if (!sid) {
      toast.error('会话尚未就绪，请稍后再试');
      return;
    }
    setPreparingCode(reportCode);
    try {
      await openReportParamCard(sid, reportCode);
    } finally {
      setPreparingCode(null);
    }
  }, [preparingCode]);

  const reports = groups.flatMap((g) =>
    (g.reports ?? []).map((r) => ({ ...r, groupName: g.group_name })),
  );

  return (
    <div className="flex h-full min-h-[12rem] items-center justify-center px-2">
      <div className="w-full max-w-md space-y-4 text-center">
        <p className="text-sm font-medium text-foreground">
          {appName} · 我可以帮你
        </p>
        <ul className="space-y-2 text-left text-sm text-muted-foreground">
          <li className="flex items-start gap-2">
            <MessageCircle className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden />
            <span>问答：经营数据、口径说明、页面相关问题</span>
          </li>
          <li className="flex items-start gap-2">
            <FileBarChart2 className="mt-0.5 h-4 w-4 shrink-0 text-primary" aria-hidden />
            <span>模板报告：选店、选日期后直接成文（与管理台 Copilot 相同）</span>
          </li>
        </ul>
        {loading ? (
          <div className="flex items-center justify-center gap-2 text-xs text-muted-foreground">
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
            加载可生成的报告…
          </div>
        ) : reports.length > 0 ? (
          <div className="flex flex-wrap justify-center gap-1.5">
            {reports.map((r) => (
              <button
                key={r.report_code}
                type="button"
                disabled={!!preparingCode}
                title={r.description ?? r.groupName}
                onClick={() => void openReport(r.report_code)}
                className={cn(
                  'inline-flex h-7 max-w-[11rem] items-center rounded-full border border-border/80 bg-background px-3 text-xs text-foreground',
                  'hover:bg-muted/70 disabled:pointer-events-none disabled:opacity-50',
                )}
              >
                <span className="truncate">{r.title}</span>
              </button>
            ))}
          </div>
        ) : (
          <p className="text-xs text-muted-foreground">暂无可用模板报告，也可直接在下方提问。</p>
        )}
      </div>
    </div>
  );
}
