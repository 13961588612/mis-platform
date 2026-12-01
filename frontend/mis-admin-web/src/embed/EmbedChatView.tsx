/**
 * EmbedChatView — /embed/* 嵌入页对话主体（T07'）。
 *
 * <p>复用 chat-core（useChat）+ A2UI 渲染层 + Copilot 同款模板报告 / 附件 / 语音。
 * 不加载管理后台布局。写操作经事件桥透出父页。
 */

import {
  lazy,
  Suspense,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ClipboardEvent,
  type DragEvent,
  type KeyboardEvent,
} from 'react';
import {
  Loader2,
  MessageSquarePlus,
  Mic,
  Paperclip,
  SendHorizonal,
  Sparkles,
  Square,
  X,
} from 'lucide-react';
import { cn } from '@/lib/utils';
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { useChat } from '@/lib/chat/useChat';
import { useAttachmentComposer } from '@/lib/chat/useAttachmentComposer';
import { appendTranscript } from '@/lib/chat/speech-transcribe';
import { useVoiceInput } from '@/lib/chat/use-voice-input';
import { SurfaceRenderer } from '@/lib/a2ui/SurfaceRenderer';
import { A2uiProvider } from '@/components/a2ui/A2uiProvider';
import { A2uiPermissionGate } from '@/components/a2ui/A2uiPermissionGate';
import { getA2uiRegistryEntry, isKnownA2uiComponent } from '@/components/a2ui/registry';
import { CopilotCurrentUser, useCopilotUserLabel } from '@/components/chat/CopilotCurrentUser';
import { AssistantAvatar, UserAvatar } from '@/components/chat/CopilotAvatars';
import { AttachmentChips } from '@/components/chat/AttachmentChips';
import { AttachmentList } from '@/components/chat/AttachmentList';
import { BubbleHoverToolbar } from '@/components/chat/bubble-hover-toolbar';
import { ASSISTANT_BUBBLE_BG, USER_BUBBLE_BG } from '@/components/chat/chat-bubble-theme';
import { DispatchTraceHint } from '@/components/chat/DispatchTraceHint';
import { ToolStepsBar } from '@/components/chat/ToolStepsBar';
import { ReportCatalogBar } from '@/components/chat/report/report-catalog-bar';
import { ReportParamCardBubble } from '@/components/chat/report/report-param-card-bubble';
import {
  pickReportCacheBody,
  stripReportPreamble,
} from '@/components/chat/report/is-report-cache-body';
import { createEmbedBffAdapter, onA2uiEventResult, type EmbedWriteMode } from './embed-bridge';
import { resolveEmbedComposerFlags } from './embed-composer-flags';
import { useEmbedStore } from './embedStore';
import { EmbedWelcome } from './embed-welcome';
import type { A2uiComponentName } from '@/lib/a2ui/types';
import type { ChatMessage, DispatchTraceEntry, ToolStep } from '@/lib/chat/types';
import { useChatStore } from '@/stores/chat-store';

function TurnProgressInline({
  dispatchTrace,
  toolSteps,
}: {
  dispatchTrace: DispatchTraceEntry[];
  toolSteps: ToolStep[];
}) {
  if (dispatchTrace.length === 0 && toolSteps.length === 0) return null;
  return (
    <div className="min-w-0 max-w-[min(100%,28rem)] space-y-1.5">
      <DispatchTraceHint entries={dispatchTrace} className="mx-0 mt-0" />
      <ToolStepsBar steps={toolSteps} className="mx-0 mt-0" />
    </div>
  );
}

const MarkdownView = lazy(() =>
  import('@/components/common/markdown-view').then((m) => ({ default: m.MarkdownView })),
);

export interface EmbedChatViewProps {
  hostId: string;
  sessionId: string;
  onNewSession: () => void;
}

function resolveWriteMode(): EmbedWriteMode {
  const mode = new URLSearchParams(window.location.search).get('writeMode');
  return mode === 'direct' ? 'direct' : 'bridge';
}

function A2uiMessageRenderer({ render }: { render: NonNullable<ChatMessage['a2ui']> }) {
  const entry = getA2uiRegistryEntry(render.component);
  if (!entry || !isKnownA2uiComponent(render.component)) {
    return (
      <div className="rounded-lg border border-dashed border-border/70 bg-muted/30 p-3 text-xs text-muted-foreground">
        <div className="font-medium">未知 A2UI 组件：{render.component}</div>
        <pre className="mt-1 max-h-40 overflow-auto whitespace-pre-wrap break-all">
          {JSON.stringify(render.props ?? {}, null, 2)}
        </pre>
      </div>
    );
  }
  const Comp = entry.component;
  return (
    <A2uiPermissionGate requiredPermission={entry.requiredPermission} deniedText={entry.deniedText}>
      <Comp component={render.component as A2uiComponentName} props={render.props} />
    </A2uiPermissionGate>
  );
}

export function EmbedChatView({ hostId, onNewSession }: EmbedChatViewProps) {
  const chat = useChat();
  const dispatchTrace = useChatStore((s) => s.dispatchTrace);
  const toolSteps = useChatStore((s) => s.toolSteps);
  const composer = useAttachmentComposer();
  const voice = useVoiceInput();
  const [input, setInput] = useState('');
  const [dragOver, setDragOver] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const messagesScrollRef = useRef<HTMLDivElement | null>(null);
  const messagesEndRef = useRef<HTMLDivElement | null>(null);
  const stickToBottomRef = useRef(true);

  const writeMode = useMemo<EmbedWriteMode>(resolveWriteMode, []);
  const executeBffAction = useMemo(() => createEmbedBffAdapter(writeMode), [writeMode]);
  const pageContext = useEmbedStore((s) => s.pageContext);
  const { showAttachment, showVoice } = useMemo(
    () =>
      resolveEmbedComposerFlags({
        search: window.location.search,
        pageContext,
      }),
    [pageContext],
  );

  useEffect(() => onA2uiEventResult(), []);

  const lastMsg = chat.messages.length > 0 ? chat.messages[chat.messages.length - 1] : undefined;
  const lastContentLen = lastMsg?.content?.length ?? 0;
  const lastIsParamCard = Boolean(lastMsg?.reportParamCard);
  const lastStep = toolSteps[toolSteps.length - 1];
  const lastTrace = dispatchTrace[dispatchTrace.length - 1];
  const progressSig = `${toolSteps.length}:${lastStep?.status ?? ''}:${lastStep?.summary ?? ''}:${dispatchTrace.length}:${lastTrace?.status ?? ''}`;

  useEffect(() => {
    if (chat.isGenerating || lastIsParamCard) {
      stickToBottomRef.current = true;
    }
    if (!stickToBottomRef.current) return;
    const scrollToEnd = () => {
      const root = messagesScrollRef.current;
      if (root) {
        root.scrollTop = root.scrollHeight;
        return;
      }
      messagesEndRef.current?.scrollIntoView({ block: 'end', behavior: 'auto' });
    };
    scrollToEnd();
    const raf = window.requestAnimationFrame(scrollToEnd);
    return () => window.cancelAnimationFrame(raf);
  }, [
    chat.messages.length,
    lastContentLen,
    lastIsParamCard,
    chat.isGenerating,
    progressSig,
  ]);

  const canSend =
    !chat.isGenerating &&
    !composer.hasUploading &&
    (input.trim().length > 0 || composer.attachments.length > 0) &&
    chat.connectionState !== 'connecting';

  const handleSend = (): void => {
    if (!canSend) return;
    stickToBottomRef.current = true;
    const ready = composer.attachments.filter((a) => a.status === 'done');
    chat.sendMessage(input, ready.length > 0 ? ready : undefined);
    setInput('');
    composer.clear();
  };

  const onKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>): void => {
    if (e.key !== 'Enter' || e.shiftKey) return;
    e.preventDefault();
    handleSend();
  };

  const onPaste = (e: ClipboardEvent<HTMLTextAreaElement>): void => {
    if (!showAttachment) return;
    const items = e.clipboardData?.items;
    if (!items) return;
    const files: File[] = [];
    for (const item of items) {
      if (item.kind === 'file' && item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (file) files.push(file);
      }
    }
    if (files.length > 0) {
      e.preventDefault();
      void composer.addFiles(files);
    }
  };

  const onDrop = (e: DragEvent<HTMLDivElement>): void => {
    e.preventDefault();
    setDragOver(false);
    if (!showAttachment) return;
    const files = Array.from(e.dataTransfer?.files ?? []);
    if (files.length > 0) void composer.addFiles(files);
  };

  const runReportAgent = async ({
    message: runText,
    metadata,
  }: {
    message: string;
    metadata: Record<string, unknown>;
  }): Promise<string | void> => {
    stickToBottomRef.current = true;
    const idsBefore = new Set(useChatStore.getState().messages.map((m) => m.id));
    chat.sendMessage(runText, undefined, metadata, { skipUserBubble: true });
    const pickThisRound = (): string | undefined => {
      const contents = useChatStore
        .getState()
        .messages.filter(
          (m) => m.role === 'assistant' && !m.reportParamCard && !idsBefore.has(m.id),
        )
        .map((m) => m.content);
      return pickReportCacheBody(contents);
    };
    const waitUntil = Date.now() + 15 * 60 * 1000;
    await new Promise<void>((resolve) => {
      const tick = () => {
        if (!useChatStore.getState().isGenerating || Date.now() > waitUntil) {
          resolve();
          return;
        }
        window.setTimeout(tick, 400);
      };
      window.setTimeout(tick, 600);
    });
    let body = pickThisRound();
    const lateUntil = Date.now() + 2000;
    while (!body && Date.now() < lateUntil) {
      await new Promise((r) => window.setTimeout(r, 200));
      body = pickThisRound();
    }
    return body;
  };

  const statusBadge = useMemo(() => {
    switch (chat.connectionState) {
      case 'connected':
        return <Badge variant="success">已连接</Badge>;
      case 'connecting':
      case 'reconnecting':
        return (
          <Badge variant="warning">
            <Loader2 className="h-3 w-3 animate-spin" />
            {chat.connectionState === 'connecting' ? '连接中' : '重连中'}
          </Badge>
        );
      case 'error':
        return <Badge variant="destructive">连接异常</Badge>;
      default:
        return <Badge variant="secondary">未连接</Badge>;
    }
  }, [chat.connectionState]);

  return (
    <A2uiProvider dispatchAction={chat.dispatchA2uiAction} executeBffAction={executeBffAction}>
      <div
        className={cn('relative flex h-full min-h-0 flex-col', dragOver && 'ring-2 ring-primary/60')}
        onDragOver={(e) => {
          if (!showAttachment) return;
          e.preventDefault();
          setDragOver(true);
        }}
        onDragLeave={(e) => {
          if (e.currentTarget === e.target) setDragOver(false);
        }}
        onDrop={onDrop}
      >
        {dragOver ? (
          <div className="pointer-events-none absolute inset-0 z-10 flex items-center justify-center rounded-lg border-2 border-dashed border-primary bg-primary/5 text-sm text-primary">
            释放以添加附件
          </div>
        ) : null}

        <div className="flex shrink-0 items-center gap-2 border-b px-4 py-2.5">
          <Sparkles className="h-4 w-4 text-primary" />
          <span className="text-sm font-semibold">AI Copilot</span>
          {hostId ? (
            <Badge variant="secondary" className="max-w-[10rem] truncate text-[11px]">
              {hostId}
            </Badge>
          ) : null}
          <CopilotCurrentUser compact />
          <span className="ml-auto flex items-center gap-2">{statusBadge}</span>
          <Button
            type="button"
            size="icon"
            variant="ghost"
            className="h-7 w-7"
            title="新建会话"
            onClick={onNewSession}
          >
            <MessageSquarePlus className="h-4 w-4" />
          </Button>
        </div>

        {chat.error ? (
          <Alert variant="destructive" className="mx-3 mt-2 rounded-md py-2">
            <AlertTitle className="text-xs font-semibold">对话错误</AlertTitle>
            <AlertDescription className="break-all text-xs">{chat.error}</AlertDescription>
          </Alert>
        ) : null}

        <div
          ref={messagesScrollRef}
          className="min-h-0 flex-1 overflow-auto px-3 py-3"
          onScroll={() => {
            if (chat.isGenerating) return;
            const el = messagesScrollRef.current;
            if (!el) return;
            const gap = el.scrollHeight - el.scrollTop - el.clientHeight;
            stickToBottomRef.current = gap < 96;
          }}
        >
          {chat.messages.length === 0 && !chat.isGenerating ? (
            <EmbedWelcome hostId={hostId} />
          ) : (
            <div className="space-y-3">
              {(() => {
                let activeAssistantIndex = -1;
                if (chat.isGenerating) {
                  for (let i = chat.messages.length - 1; i >= 0; i -= 1) {
                    const m = chat.messages[i];
                    if (m.role === 'assistant' && m.status === 'streaming') {
                      activeAssistantIndex = i;
                      break;
                    }
                  }
                }
                const showTurnProgress =
                  chat.isGenerating && (dispatchTrace.length > 0 || toolSteps.length > 0);
                const showOrphanThinking = chat.isGenerating && activeAssistantIndex < 0;
                return (
                  <>
                    {chat.messages.map((msg, index) => {
                      if (msg.role === 'tool') return null;
                      if (msg.reportParamCard) {
                        return (
                          <ReportParamCardBubble
                            key={msg.role + '-' + msg.id + '-' + index}
                            message={msg}
                            onAgentRun={runReportAgent}
                          />
                        );
                      }
                      const attachProgress =
                        showTurnProgress && index === activeAssistantIndex;
                      return (
                        <ChatBubble
                          key={msg.role + '-' + msg.id + '-' + index}
                          message={msg}
                          turnProgress={
                            attachProgress ? { dispatchTrace, toolSteps } : undefined
                          }
                        />
                      );
                    })}
                    {showOrphanThinking ? (
                      <div className="flex items-start gap-3 py-1">
                        <AssistantAvatar className="mt-0.5 h-8 w-8" />
                        <div
                          className="max-w-[85%] space-y-1.5 rounded-2xl border border-black/5 px-3.5 py-2.5 text-xs text-muted-foreground"
                          style={{ backgroundColor: ASSISTANT_BUBBLE_BG }}
                        >
                          <div className="flex items-center gap-2">
                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            正在思考…
                          </div>
                          {showTurnProgress ? (
                            <TurnProgressInline
                              dispatchTrace={dispatchTrace}
                              toolSteps={toolSteps}
                            />
                          ) : null}
                        </div>
                      </div>
                    ) : null}
                    <div ref={messagesEndRef} />
                  </>
                );
              })()}
            </div>
          )}
        </div>

        <div className="shrink-0 px-3 py-3">
          <div className="w-full rounded-2xl border border-border/70 bg-white p-3 text-foreground shadow-sm">
            <ReportCatalogBar disabled={chat.isGenerating} />
            {showAttachment ? (
              <AttachmentChips
                attachments={composer.attachments}
                onRemove={composer.removeAt}
                onRetry={composer.retryAt}
                disabled={chat.isGenerating}
                className="mb-2"
              />
            ) : null}
            {showAttachment && composer.rejectionHint ? (
              <p className="mb-2 text-[11px] text-destructive">{composer.rejectionHint}</p>
            ) : null}
            {showVoice && voice.error ? (
              <p className="mb-2 text-[11px] text-destructive">{voice.error}</p>
            ) : null}
            {showAttachment ? (
              <input
                ref={fileInputRef}
                type="file"
                multiple
                accept=".png,.jpg,.jpeg,.gif,.webp,.pdf,.doc,.docx,.xlsx,.csv,.txt,.md,image/*,application/pdf"
                className="hidden"
                onChange={(e) => {
                  const files = Array.from(e.target.files ?? []);
                  if (files.length > 0) void composer.addFiles(files);
                  e.target.value = '';
                }}
              />
            ) : null}
            <Textarea
              rows={2}
              value={input}
              disabled={chat.isGenerating}
              onChange={(e) => setInput(e.target.value)}
              onKeyDown={onKeyDown}
              onPaste={onPaste}
              placeholder={
                showAttachment
                  ? '输入消息，Enter 发送，Shift+Enter 换行；可拖拽或粘贴图片'
                  : '输入消息，Enter 发送，Shift+Enter 换行'
              }
              className="min-h-[3.25rem] w-full resize-none border-0 bg-transparent p-0 shadow-none focus-visible:ring-0"
            />
            <div className="mt-2 flex items-center justify-end gap-1.5">
              {showVoice && voice.status === 'recording' ? (
                <Button
                  type="button"
                  size="icon"
                  variant="ghost"
                  className="h-9 w-9 shrink-0 rounded-full text-muted-foreground hover:bg-muted hover:text-foreground"
                  title="取消录音"
                  aria-label="取消录音"
                  onClick={() => voice.cancel()}
                >
                  <X className="h-4 w-4" />
                </Button>
              ) : null}
              {showVoice ? (
                <Button
                  type="button"
                  size="icon"
                  variant="ghost"
                  className={cn(
                    'h-9 w-9 shrink-0 rounded-full',
                    voice.status === 'recording'
                      ? 'bg-destructive/10 text-destructive hover:bg-destructive/15 hover:text-destructive'
                      : 'text-muted-foreground hover:bg-muted hover:text-foreground',
                  )}
                  title={
                    voice.status === 'recording'
                      ? `停止并转写（${voice.elapsedSec}s）`
                      : voice.status === 'transcribing'
                        ? '正在转写'
                        : '语音输入'
                  }
                  aria-label="语音输入"
                  disabled={chat.isGenerating || voice.status === 'transcribing'}
                  onClick={() => {
                    if (voice.status === 'recording') {
                      void voice.stopAndTranscribe().then((text) => {
                        if (text) setInput((prev) => appendTranscript(prev, text));
                      });
                      return;
                    }
                    void voice.start();
                  }}
                >
                  {voice.status === 'transcribing' ? (
                    <Loader2 className="h-4 w-4 animate-spin" />
                  ) : (
                    <Mic className="h-4 w-4" />
                  )}
                </Button>
              ) : null}
              {showAttachment ? (
                <Button
                  type="button"
                  size="icon"
                  variant="ghost"
                  className="h-9 w-9 shrink-0 rounded-full text-muted-foreground hover:bg-muted hover:text-foreground"
                  title="添加附件"
                  aria-label="添加附件"
                  disabled={!composer.canAddMore || chat.isGenerating || voice.status !== 'idle'}
                  onClick={() => fileInputRef.current?.click()}
                >
                  <Paperclip className="h-4 w-4" />
                </Button>
              ) : null}
              {chat.isGenerating ? (
                <Button
                  type="button"
                  size="icon"
                  variant="destructive"
                  className="h-9 w-9 shrink-0 rounded-full"
                  title="停止生成"
                  aria-label="停止生成"
                  onClick={() => chat.stopGenerating()}
                >
                  <Square className="h-3.5 w-3.5 fill-current" />
                </Button>
              ) : (
                <Button
                  type="button"
                  size="icon"
                  className="h-9 w-9 shrink-0 rounded-full"
                  disabled={!canSend}
                  title="发送"
                  aria-label="发送"
                  onClick={handleSend}
                >
                  <SendHorizonal className="h-4 w-4" />
                </Button>
              )}
            </div>
          </div>
        </div>
      </div>
    </A2uiProvider>
  );
}

function ChatBubble({
  message,
  turnProgress,
}: {
  message: ChatMessage;
  turnProgress?: { dispatchTrace: DispatchTraceEntry[]; toolSteps: ToolStep[] };
}) {
  const userLabel = useCopilotUserLabel();
  const isUser = message.role === 'user';
  const displayContent = isUser ? message.content : stripReportPreamble(message.content);
  const copyText = (displayContent || '').trim();
  const isStreaming = !isUser && message.status === 'streaming';
  const showThinking =
    isStreaming && !(displayContent || '').trim() && !message.surfaceId && !message.a2ui;

  const bubble = (
    <div
      className={cn(
        'flex min-w-0 max-w-[85%] flex-col',
        isUser ? 'items-end' : 'items-start',
      )}
    >
      <div
        className={cn(
          'rounded-2xl px-3.5 py-2.5 text-sm',
          isUser ? 'text-white' : 'border border-black/5 text-foreground',
          message.status === 'error' && 'text-destructive',
        )}
        style={{ backgroundColor: isUser ? USER_BUBBLE_BG : ASSISTANT_BUBBLE_BG }}
      >
        {message.surfaceId ? (
          <SurfaceRenderer surfaceId={message.surfaceId} />
        ) : message.a2ui ? (
          <A2uiMessageRenderer render={message.a2ui} />
        ) : displayContent ? (
          isUser ? (
            <p className="whitespace-pre-wrap break-words">{displayContent}</p>
          ) : (
            <Suspense fallback={<span className="text-muted-foreground">…</span>}>
              <MarkdownView content={displayContent} />
            </Suspense>
          )
        ) : showThinking ? (
          <div className="flex items-center gap-1 text-muted-foreground">
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
            <span>正在思考…</span>
          </div>
        ) : message.attachments && message.attachments.length > 0 ? null : (
          <span className="text-muted-foreground">…</span>
        )}
        {turnProgress ? (
          <div className="mt-1.5">
            <TurnProgressInline
              dispatchTrace={turnProgress.dispatchTrace}
              toolSteps={turnProgress.toolSteps}
            />
          </div>
        ) : null}
        {message.attachments && message.attachments.length > 0 ? (
          <AttachmentList
            attachments={message.attachments}
            className={cn('mt-2', isUser ? 'justify-end' : 'justify-start')}
          />
        ) : null}
      </div>
      <BubbleHoverToolbar text={copyText} align={isUser ? 'right' : 'left'} />
    </div>
  );

  if (isUser) {
    return (
      <div className="group flex items-start justify-end gap-3 py-1">
        {bubble}
        <UserAvatar name={userLabel} className="mt-0.5 h-8 w-8 bg-[#1677FF]" />
      </div>
    );
  }

  return (
    <div className="group flex items-start gap-3 py-1">
      <AssistantAvatar className="mt-0.5 h-8 w-8" />
      {bubble}
    </div>
  );
}

export default EmbedChatView;
