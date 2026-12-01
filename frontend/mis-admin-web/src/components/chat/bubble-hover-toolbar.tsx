/**
 * 气泡悬停工具栏：默认透明，hover 后出现；当前仅复制正文。
 */

import { useState } from 'react';
import { Check, Copy } from 'lucide-react';
import { cn } from '@/lib/utils';

export function BubbleHoverToolbar({
  text,
  align = 'left',
}: {
  text: string;
  align?: 'left' | 'right';
}) {
  const [copied, setCopied] = useState(false);
  const payload = text.trim();
  if (!payload) return null;

  const copy = async (): Promise<void> => {
    try {
      await navigator.clipboard.writeText(payload);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      /* 无剪贴板权限时静默 */
    }
  };

  return (
    <div
      className={cn(
        'mt-1 flex opacity-0 transition-opacity group-hover:opacity-100 group-focus-within:opacity-100',
        align === 'right' ? 'justify-end' : 'justify-start',
      )}
    >
      <button
        type="button"
        className="inline-flex h-7 w-7 items-center justify-center rounded-md bg-black/5 text-muted-foreground backdrop-blur-sm hover:bg-black/10 hover:text-foreground"
        title={copied ? '已复制' : '复制'}
        aria-label={copied ? '已复制' : '复制'}
        onClick={() => void copy()}
      >
        {copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
      </button>
    </div>
  );
}
