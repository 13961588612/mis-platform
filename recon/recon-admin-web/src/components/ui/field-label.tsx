import * as React from 'react';
import { createPortal } from 'react-dom';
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
 * 表单字段标签 + 右上角「?」说明气泡。
 * 气泡通过 Portal 挂到 body 上（fixed 定位 + 高 z-index）：
 * 放在 Dialog 滚动区 / 表格旁时不会被表格或滚动容器裁剪、遮挡。
 */
export function FieldLabel({ children, hint, htmlFor, className }: FieldLabelProps) {
  const iconRef = React.useRef<HTMLSpanElement>(null);
  const [open, setOpen] = React.useState(false);
  const [pos, setPos] = React.useState<{ top: number; left: number } | null>(null);

  const WIDTH = 288; // w-72
  const MARGIN = 8;
  const EST_HEIGHT = 96;

  const place = React.useCallback(() => {
    const el = iconRef.current;
    if (!el) return;
    const r = el.getBoundingClientRect();
    const left = Math.max(MARGIN, Math.min(r.right - WIDTH, window.innerWidth - WIDTH - MARGIN));
    let top = r.bottom + 4;
    // 下方空间不足则翻到上方
    if (top + EST_HEIGHT > window.innerHeight - MARGIN && r.top - EST_HEIGHT - 4 > MARGIN) {
      top = r.top - EST_HEIGHT - 4;
    }
    setPos({ top, left });
  }, []);

  const show = () => {
    if (!hint) return;
    place();
    setOpen(true);
  };
  const hide = () => setOpen(false);

  React.useEffect(() => {
    if (!open) return;
    const close = () => setOpen(false);
    // 滚动（含 Dialog 内部滚动）或窗口尺寸变化时关闭，避免气泡错位
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  return (
    <div className={cn('flex items-start justify-between gap-2', className)}>
      <Label htmlFor={htmlFor} className="leading-5">
        {children}
      </Label>
      {hint ? (
        <span
          ref={iconRef}
          tabIndex={0}
          className="inline-flex shrink-0 translate-y-0.5 outline-none"
          onMouseEnter={show}
          onMouseLeave={hide}
          onFocus={show}
          onBlur={hide}
        >
          <HelpCircle className="h-3.5 w-3.5 cursor-help text-muted-foreground/60 transition-colors hover:text-muted-foreground" />
          {open && pos
            ? createPortal(
                <span
                  role="tooltip"
                  style={{ top: pos.top, left: pos.left, width: WIDTH }}
                  className="pointer-events-none fixed z-[9999] rounded-md border bg-popover px-3 py-2 text-[11px] font-normal leading-4 text-popover-foreground shadow-md"
                >
                  {hint}
                </span>,
                document.body,
              )
            : null}
        </span>
      ) : null}
    </div>
  );
}
