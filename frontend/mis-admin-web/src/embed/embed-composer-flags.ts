/**
 * embed 输入区附件 / 语音是否展示。
 *
 * <p>URL query 与 PAGE_CONTEXT 均可控；PAGE_CONTEXT 显式布尔优先。
 * 缺省都显示（与 Copilot 一致）。
 *
 * query：`attachment` / `attach`、`voice` / `mic`
 * 取值：`1|true|on|yes` 显示；`0|false|off|no` 隐藏。
 */

import type { EmbedPageContext } from './embedStore';

export interface EmbedComposerFlags {
  showAttachment: boolean;
  showVoice: boolean;
}

function parseOptionalBool(raw: unknown): boolean | undefined {
  if (typeof raw === 'boolean') return raw;
  if (typeof raw !== 'string') return undefined;
  const v = raw.trim().toLowerCase();
  if (!v) return undefined;
  if (['0', 'false', 'off', 'no', 'hide'].includes(v)) return false;
  if (['1', 'true', 'on', 'yes', 'show'].includes(v)) return true;
  return undefined;
}

function firstQuery(params: URLSearchParams, keys: string[]): boolean | undefined {
  for (const key of keys) {
    const parsed = parseOptionalBool(params.get(key));
    if (parsed !== undefined) return parsed;
  }
  return undefined;
}

export function resolveEmbedComposerFlags(input?: {
  search?: string;
  pageContext?: EmbedPageContext | null;
}): EmbedComposerFlags {
  const params = new URLSearchParams(input?.search ?? '');
  const fromUrlAttach = firstQuery(params, ['attachment', 'attach']);
  const fromUrlVoice = firstQuery(params, ['voice', 'mic']);
  const ctx = input?.pageContext;
  const fromCtxAttach = parseOptionalBool(ctx?.showAttachment);
  const fromCtxVoice = parseOptionalBool(ctx?.showVoice);
  return {
    showAttachment: fromCtxAttach ?? fromUrlAttach ?? true,
    showVoice: fromCtxVoice ?? fromUrlVoice ?? true,
  };
}
