import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { foldVietnamese } from '../shared/drlUi';
import { FILTERS, changeFilter, visibleIds, type Counts, type FacultyRow, type Filters } from './selection';
import styles from './RosterSections.module.css';

export function RosterFilters({ filters, options, onChange }: {
  filters: Filters;
  options: [string, string][][];
  onChange: (filters: Filters) => void;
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
    onChange(changeFilter(filters, index, value));
    if (index === 0) {
      trigger.current?.focus();
      setMenu(undefined);
    }
  }

  return <div ref={container} className={styles.filters} onKeyDown={event => {
    if (event.key === 'Escape' && menu != null) {
      event.stopPropagation();
      trigger.current?.focus();
      setMenu(undefined);
    }
  }}>
    {FILTERS.map((label, index) => {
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
            {choices.map(([id, text]) => <label key={id}>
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

function Tick({ row, label, onChoose }: { row: Counts; label: string; onChoose: (select: boolean) => void }) {
  const input = useRef<HTMLInputElement>(null);
  const mixed = !!row.selected && row.selected < row.count;
  useLayoutEffect(() => {
    if (input.current) input.current.indeterminate = mixed;
  });
  return <td className={styles.checkbox}>
    <input ref={input} type="checkbox" aria-label={label} checked={row.selected === row.count}
      disabled={row.count === row.locked} onChange={() => onChoose(row.selected < row.count)} />
  </td>;
}

const fmt = new Intl.NumberFormat('vi-VN');

export function CandidateTable({ faculties, editing, expanded, current, onChoose, onShow, onToggle }: {
  faculties: FacultyRow[];
  editing: boolean;
  expanded: ReadonlySet<string>;
  current?: string;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
  onShow: (id: string) => void;
  onToggle: (id: string) => void;
}) {
  if (!faculties.length) {
    return <StatePanel empty emptyTitle="Không có lớp phù hợp" emptyMessage="Thử thay đổi bộ lọc để xem thêm lớp." />;
  }
  return <table className={styles.table} aria-label={editing ? 'Chọn sinh viên theo Khoa và lớp' : 'Danh sách xét theo Khoa và lớp'}>
    <thead><tr>
      {editing && <th scope="col" className={styles.checkbox} aria-label="Chọn" />}
      <th scope="col">Khoa / Lớp đánh giá</th>
      <th scope="col" className={styles.type}>Loại lớp</th>
      <th scope="col" className={styles.number}>{editing ? 'SV phù hợp' : 'Số SV'}</th>
      {editing && <th scope="col" className={styles.number}>Đã chọn</th>}
      <th scope="col" className={styles.end}>Chi tiết</th>
    </tr></thead>
    {faculties.map(faculty => {
      const open = expanded.has(faculty.id);
      const prefix = /^khoa\s/iu.test(faculty.name) ? '' : 'Khoa ';
      return <tbody key={faculty.id}>
        <tr className={styles.faculty}>
          {editing && <Tick row={faculty} label={'Chọn ' + prefix + faculty.name}
            onChoose={select => onChoose(visibleIds([faculty]), select)} />}
          <td colSpan={2}>
            <button type="button" className={styles.expand} aria-expanded={open} onClick={() => onToggle(faculty.id)}>
              <Icon name={open ? 'chevron-down' : 'chevron'} size={15} />
              <span>{faculty.name}</span><small>· {faculty.classes.length} lớp</small>
            </button>
          </td>
          <td className={styles.number}>{fmt.format(faculty.count)}</td>
          {editing && <td className={styles.number}>{fmt.format(faculty.selected)}</td>}
          <td className={styles.end} />
        </tr>
        {open && faculty.classes.map(row => <tr key={row.id}
          className={`${styles.classRow} ${row.id === current ? styles.current : ''}`}>
          {editing && <Tick row={row} label={'Chọn lớp ' + row.name} onChoose={select => onChoose(row.ids, select)} />}
          <td className={styles.code}>{row.name}</td>
          <td className={styles.type}>{row.type === 'Lớp ghép' ? <span className={styles.combined}>{row.type}</span>
            : row.type === 'Lớp chính' ? 'Chính' : row.type}</td>
          <td className={styles.number}>{fmt.format(row.count)}</td>
          {editing && <td className={styles.number}>{fmt.format(row.selected)}</td>}
          <td className={styles.end}><button type="button" className={styles.link}
            aria-label={'Xem SV lớp ' + row.name} onClick={() => onShow(row.id)}>
            Xem SV <Icon name="arrow" size={14} />
          </button></td>
        </tr>)}
      </tbody>;
    })}
  </table>;
}
