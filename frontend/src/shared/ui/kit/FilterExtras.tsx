import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { Icon } from '../Icon';
import base from './EditorialBase.module.css';
import bar from './FilterBar.module.css';
import styles from './FilterExtras.module.css';

export function FilterExtras({ count, children, onOpen, label = 'Bộ lọc khác', open: controlledOpen, onOpenChange }: {
  count: number;
  children: ReactNode;
  onOpen?: () => void;
  label?: string;
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
}) {
  const [localOpen, setLocalOpen] = useState(false);
  const open = controlledOpen ?? localOpen;
  const id = useId();
  const trigger = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  function setOpen(next: boolean) {
    if (controlledOpen === undefined) setLocalOpen(next);
    onOpenChange?.(next);
  }
  useEffect(() => {
    if (!open) return;
    function outside(event: PointerEvent) {
      const target = event.target;
      if (target instanceof Node && !trigger.current?.contains(target) && !panel.current?.contains(target)) {
        if (controlledOpen === undefined) setLocalOpen(false);
        onOpenChange?.(false);
      }
    }
    document.addEventListener('pointerdown', outside);
    return () => document.removeEventListener('pointerdown', outside);
  }, [open, controlledOpen, onOpenChange]);
  function close() {
    setOpen(false);
    trigger.current?.focus();
  }
  return (
    <>
      <button
        ref={trigger}
        type="button"
        aria-label={label}
        aria-description={count > 0 ? count.toLocaleString('vi-VN') + ' điều kiện đang áp dụng' : undefined}
        aria-expanded={open}
        aria-controls={id}
        className={`${base.btn} ${base.btnSecondary} ${open || count ? bar.filterTriggerActive : ''}`}
        onClick={() => {
          if (!open) onOpen?.();
          setOpen(!open);
        }}
        onKeyDown={(event) => {
          if (event.key === 'Escape' && open) {
            event.stopPropagation();
            close();
          }
        }}
      >
        {label}
        {count > 0 && <span aria-hidden="true" className={bar.filterBadgeCount + ' ' + styles.count}
          data-count={count.toLocaleString('vi-VN')} />}
        <Icon name="chevron-down" size={15} />
      </button>
      <div ref={panel} id={id} hidden={!open} className={styles.extraFields}
        role="group" aria-label={label}
        onKeyDown={(event) => {
          if (event.key === 'Escape') {
            event.stopPropagation();
            close();
          }
        }}>
        {open && children}
      </div>
    </>
  );
}

export interface FilterChip {
  key: string;
  label: string;
  onRemove: () => void;
}

export function FilterChips({ chips, onClear }: { chips: readonly FilterChip[]; onClear: () => void }) {
  if (chips.length === 0) return null;
  return (
    <div role="group" aria-label="Bộ lọc đang áp dụng" className={styles.chips}>
      {chips.map(({ key, label, onRemove }) => (
        <button type="button" className={styles.chip} key={key} aria-label={`Bỏ lọc ${label}`} onClick={onRemove}>
          <span>{label}</span>
          <Icon name="close" size={14} />
        </button>
      ))}
      <button type="button" className={bar.filterResetBtn} onClick={onClear}>Xóa bộ lọc</button>
    </div>
  );
}
