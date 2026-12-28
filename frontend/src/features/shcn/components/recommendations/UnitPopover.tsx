import { useLayoutEffect, useRef, useState, type ReactNode, type RefObject } from 'react';
import { createPortal } from 'react-dom';
import styles from '../../pages/Recommendations.module.css';

/** Feature-local anchored panel. Portalling keeps it outside table overflow without changing Shared. */
export function UnitPopover({
  id,
  label,
  anchor,
  busy = false,
  onClose,
  children,
}: {
  id: string;
  label: string;
  anchor: RefObject<HTMLButtonElement | null>;
  busy?: boolean;
  onClose: () => void;
  children: ReactNode;
}) {
  const panel = useRef<HTMLDivElement>(null),
    latest = useRef({ busy, onClose });
  latest.current = { busy, onClose };
  const [position, setPosition] = useState<{
    top: number;
    left: number;
    width: number;
    maxHeight: number;
  } | null>(null);
  useLayoutEffect(() => {
    let frame = 0;
    const place = () => {
      const a = anchor.current?.getBoundingClientRect(),
        p = panel.current;
      if (!a || !p) return;
      const width = Math.min(420, innerWidth - 24),
        maxHeight = Math.max(160, innerHeight - 24),
        height = Math.min(p.scrollHeight, maxHeight);
      const top =
        a.bottom + 8 + height <= innerHeight - 12
          ? a.bottom + 8
          : Math.max(12, Math.min(a.top - height - 8, innerHeight - height - 12));
      const next = {
        top: Math.round(top),
        left: Math.round(Math.max(12, Math.min(a.left, innerWidth - width - 12))),
        width,
        maxHeight,
      };
      setPosition(old =>
        old && Object.keys(next).every(key => old[key as keyof typeof old] === next[key as keyof typeof next])
          ? old
          : next
      );
    };
    const schedule = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(place);
    };
    const outside = (event: PointerEvent) => {
      if (
        !latest.current.busy &&
        !panel.current?.contains(event.target as Node) &&
        !anchor.current?.contains(event.target as Node)
      )
        latest.current.onClose();
    };
    const element = panel.current,
      trigger = anchor.current;
    place();
    const focus = requestAnimationFrame(() =>
      panel.current?.querySelector<HTMLElement>('input:not(:disabled),button:not(:disabled)')?.focus()
    );
    const resize = new ResizeObserver(schedule);
    if (panel.current) resize.observe(panel.current);
    window.addEventListener('resize', schedule);
    window.addEventListener('scroll', schedule, true);
    document.addEventListener('pointerdown', outside, true);
    return () => {
      cancelAnimationFrame(frame);
      cancelAnimationFrame(focus);
      resize.disconnect();
      window.removeEventListener('resize', schedule);
      window.removeEventListener('scroll', schedule, true);
      document.removeEventListener('pointerdown', outside, true);
      if (element?.contains(document.activeElement) || document.activeElement === document.body)
        trigger?.focus();
    };
  }, [anchor]);
  if (typeof document === 'undefined') return null;
  return createPortal(
    <div
      ref={panel}
      id={id}
      role="dialog"
      aria-label={label}
      aria-busy={busy}
      className={`shcn-dut ${styles.unitPopover}`}
      style={position ?? { visibility: 'hidden', top: 0, left: 0, width: 420 }}
      onKeyDown={event => {
        if (event.key === 'Escape') {
          event.preventDefault();
          event.stopPropagation();
          if (!busy) onClose();
        }
        if (event.key === 'Tab') {
          const focusable = [
            ...panel.current!.querySelectorAll<HTMLElement>(
              'button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex="0"]'
            ),
          ].filter(el => el.tabIndex >= 0);
          const first = focusable[0],
            last = focusable.at(-1);
          if (event.shiftKey && document.activeElement === first) {
            event.preventDefault();
            last?.focus();
          } else if (!event.shiftKey && document.activeElement === last) {
            event.preventDefault();
            first?.focus();
          }
        }
      }}
    >
      {children}
    </div>,
    document.body
  );
}
