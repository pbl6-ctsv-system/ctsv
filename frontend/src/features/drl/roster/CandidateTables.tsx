import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { SearchBox, kitStyles as kit } from '../../../shared/ui/kit';
import { foldVietnamese } from '../shared/drlUi';
import { FILTERS, type Counts, type FacultyRow, type Filters } from './selection';
import styles from './RosterSections.module.css';

export function RosterFilters({ filters, options, onSelect, columns, single, className }: {
  columns?: number[];
  single?: boolean;
  className?: string;
  filters: Filters;
  options: [string, string][][];
  onSelect: (index: number, value?: string) => void;
}) {
  const [menu, setMenu] = useState<number>();
  const [query, setQuery] = useState('');
  const container = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const popup = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (menu == null) return;
    function outside(e: Event) {
      if (!container.current?.contains(e.target as Node)) setMenu(undefined);
    }
    document.addEventListener('pointerdown', outside);
    document.addEventListener('focusin', outside);
    return () => {
      document.removeEventListener('pointerdown', outside);
      document.removeEventListener('focusin', outside);
    };
  }, [menu]);
  useLayoutEffect(() => {
    if (menu == null) return;
    function position() {
      if (!trigger.current || !popup.current) return;
      const rect = trigger.current.getBoundingClientRect();
      const below = window.innerHeight - rect.bottom - 10;
      const above = rect.top - 10;
      const flip = below < 180 && above > below;
      const width = Math.min(window.innerWidth - 24, Math.max(250, rect.width));
      const left = Math.max(12, Math.min(rect.left, window.innerWidth - width - 12));
      Object.assign(popup.current.style, {
        width: width + 'px', left: (left - rect.left) + 'px',
        maxHeight: Math.min(310, Math.max(120, flip ? above : below)) + 'px',
        top: flip ? 'auto' : 'calc(100% + 4px)', bottom: flip ? 'calc(100% + 4px)' : 'auto',
      });
    }
    position();
    popup.current?.querySelector<HTMLInputElement>('input[type=search]')?.focus();
    window.addEventListener('resize', position);
    return () => window.removeEventListener('resize', position);
  }, [menu]);

  function choose(index: number, value?: string) {
    onSelect(index, value);
    if (single || index === 0) {
      trigger.current?.focus();
      setMenu(undefined);
    }
  }

  return <div ref={container} className={className ?? styles.filters} onKeyDown={event => {
    if (event.key === 'Escape' && menu != null) {
      event.stopPropagation();
      trigger.current?.focus();
      setMenu(undefined);
    }
  }}>
    {FILTERS.map((label, index) => {
      if (columns && !columns.includes(index)) return null;
      const selected = filters[index];
      const selectedLabel = selected.size === 1 ? options[index].find(([id]) => selected.has(id))?.[1] : undefined;
      const caption = selectedLabel ?? (selected.size ? `${label} (${selected.size})` : label);
      const open = menu === index;
      const term = open && index === 4 ? foldVietnamese(query.trim()) : '';
      const choices = term ? options[index].filter(([, text]) => foldVietnamese(text).includes(term)) : options[index];
      return <div key={label} className={styles.holder}>
        <button type="button" ref={open ? trigger : undefined} aria-expanded={open}
          aria-label={selected.size ? label + ', ' + caption : label}
          className={`${kit.btn} ${kit.btnSecondary} ${styles.filter} ${selected.size ? styles.picked : ''}`}
          onClick={() => { setMenu(open ? undefined : index); setQuery(''); }}>
          <span>{caption}</span><Icon name="chevron-down" size={15} />
        </button>
        {open && <div ref={popup} role="group" aria-label={label} className={styles.pop}>
          {index === 4 && <SearchBox label="Tìm lớp" placeholder="Tìm mã hoặc tên lớp" value={query} onChange={setQuery} />}
          <div className={styles.choices}>
            <button type="button" className={kit.btn} aria-pressed={!selected.size} onClick={() => choose(index)}>Tất cả</button>
            {choices.map(([id, text]) => single ?
              <button type="button" key={id} className={kit.btn} aria-pressed={selected.has(id)}
                onClick={() => choose(index, id)}>{text}</button> : <label key={id}>
              <input type={index ? 'checkbox' : 'radio'} checked={selected.has(id)} name={index ? undefined : 'classType'}
                onChange={() => choose(index, id)} />{text}
            </label>)}
            {!choices.length && <div className={styles.nil}>Không có kết quả</div>}
          </div>
        </div>}
      </div>;
    })}
  </div>;
}

type CheckboxProps = { row: Counts; label: string; onChoose: (select: boolean) => void };

export function SelectionCheckbox({ row, label, onChoose }: CheckboxProps) {
  const input = useRef<HTMLInputElement>(null);
  const mixed = !!row.selected && row.selected < row.count;
  useLayoutEffect(() => {
    if (input.current) input.current.indeterminate = mixed;
  });
  return <input ref={input} type="checkbox" aria-label={label} checked={row.selected === row.count}
    disabled={row.count === row.locked} onChange={() => onChoose(row.selected < row.count)} />;
}

export interface CandidateListProps {
  faculties: FacultyRow[];
  editing: boolean;
  expanded: ReadonlySet<string>;
  current?: string;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
  onShow: (id: string) => void;
  onToggle: (id: string) => void;
}
