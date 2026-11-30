import * as React from 'react';
import { HelpCircle } from 'lucide-react';
import { cn } from '@/lib/utils';
import { Label } from './label';

interface FieldLabelProps {
  /** 字段名 */
  children: React.ReactNode;
  /** 字段说明：收进右上角「?」气泡，不再占正文一行；不传则只渲染标签 */
  hint?: React.ReactNode;
  htmlFor?: string;
  className?: string;
}

/**
 * 表单字段标签 + 右上角「?」说明气泡（纯 CSS，无额外依赖）。
 * 气泡固定右对齐向下展开：Dialog 内容区是 overflow-y-auto，向上/向右展开会被裁掉。
 */
export function FieldLabel({ children, hint, htmlFor, className }: FieldLabelProps) {
  return (
    <div className={cn('flex items-start justify-between gap-2', className)}>
      <Label htmlFor={htmlFor} className="leading-5">
        {children}
      </Label>
      {hint ? (
        <span className="group relative inline-flex shrink-0 translate-y-0.5">
          <HelpCircle className="h-3.5 w-3.5 cursor-help text-muted-foreground/60 transition-colors group-hover:text-muted-foreground" />
          <span
            role="tooltip"
            className="pointer-events-none absolute right-0 top-full z-50 mt-1 w-64 rounded-md border bg-popover px-3 py-2 text-[11px] font-normal leading-4 text-popover-foreground opacity-0 shadow-md transition-opacity duration-150 group-hover:opacity-100"
          >
            {hint}
          </span>
        </span>
      ) : null}
    </div>
  );
}
