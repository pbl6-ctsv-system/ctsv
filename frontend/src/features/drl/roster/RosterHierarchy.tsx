import { fmt } from '../shared/display';
import { useState, type ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import type { RosterGroup } from '../api/roster';
import { RosterFilters, SelectionCheckbox, type CandidateListProps } from './CandidateTables';
import {
  changeDraftFilter, draftExpansion, emptyFilters, visibleIds,
  type Counts, type FacultyRow, type Filters,
} from './selection';
import roster from './RosterSections.module.css';
import styles from './RosterHierarchy.module.css';

interface FilterProps {
  filters: Filters;
  options: [string, string][][];
  groups: RosterGroup[];
  searching?: boolean;
  onChange: (filters: Filters) => void;
  onCollapse?: () => void;
  children?: ReactNode;
  actions?: ReactNode;
}

export function RosterFilterBar({
  filters, options, groups, searching, onChange, onCollapse, children, actions,
}: FilterProps) {
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState('');
  function change(index: number, value?: string) {
    const next = changeDraftFilter(groups, filters, index, value);
    setNotice(next.removed.length ? 'Đã bỏ lựa chọn không còn phù hợp ở ' + next.removed.join(', ') + '.' : '');
    onChange(next.filters);
  }
  const chips = filters.flatMap((set, index) => {
    if (!set.size) return [];
    const values = options[index].filter(([id]) => set.has(id)).map(([, label]) => label);
    const label = (index === 2 ? 'Khóa ' : '') + values.slice(0, 2).join(', ')
      + (values.length > 2 ? ' +' + (values.length - 2) : '');
    return [{ label, title: values.join(', '), remove: () => change(index) }];
  });
  return <>
    <div className={styles.tools}>
      <div className={styles.search}>{children}</div>
      {!searching && <>
        <button type="button" aria-label="Bộ lọc" aria-expanded={open}
          className={`${kit.btn} ${kit.btnSecondary} ${open || chips.length ? styles.active : ''}`}
          onClick={() => setOpen(!open)}>
          Bộ lọc{chips.length > 0 && ' · ' + chips.length}
          <Icon name="chevron-down" size={15} className={open ? styles.up : undefined} />
        </button>
        {actions}
      </>}
    </div>
    {searching ? chips.length > 0 && <div className={styles.note}>Bộ lọc tạm giữ: {chips.map(c => c.label).join(' · ')}</div> : <>
      {open && <RosterFilters filters={filters} options={options} onSelect={change} />}
      {(chips.length > 0 || onCollapse) && <div className={styles.tools}>
        {!open && chips.map(({ label, title, remove }, index) =>
          <button key={index} type="button" className={styles.chip} title={title} aria-label={'Bỏ lọc ' + label} onClick={remove}>
            <span>{label}</span><Icon name="close" size={14} />
          </button>)}
        {!!chips.length && <button type="button" className={roster.link}
          onClick={() => { setNotice(''); onChange(emptyFilters()); }}>Xóa bộ lọc</button>}
        {onCollapse && <button type="button" className={`${roster.link} ${styles.collapse}`}
          onClick={onCollapse}>Thu gọn tất cả</button>}
      </div>}
      {notice && <div role="status" className={styles.note}>{notice}</div>}
    </>}
  </>;
}

export function useRosterExpansion(filters: Filters, view: { faculties: FacultyRow[]; classCount: number }) {
  const filtering = filters.some(set => set.size);
  const [base, setBase] = useState(new Set<string>());
  const [scope, setScope] = useState(() => ({
    filters, auto: draftExpansion(filters, view), manual: new Map<string, boolean>(),
  }));
  if (scope.filters !== filters) {
    setScope({ filters, auto: draftExpansion(filters, view), manual: filtering ? scope.manual : new Map() });
  }
  const expanded = new Set([...base, ...scope.auto]);
  for (const [id, open] of scope.manual) {
    if (open) expanded.add(id);
    else expanded.delete(id);
  }
  function onToggle(id: string) {
    if (filtering) setScope({ ...scope, manual: new Map(scope.manual).set(id, !expanded.has(id)) });
    else {
      const next = new Set(base);
      if (base.has(id)) next.delete(id);
      else next.add(id);
      setBase(next);
    }
  }
  function collapse() {
    if (filtering) {
      const manual = new Map(scope.manual);
      for (const id of expanded) manual.set(id, false);
      setScope({ ...scope, manual });
    } else setBase(new Set());
  }
  const visible = view.faculties.filter(faculty => expanded.has(faculty.id));
  return { expanded, onToggle, onCollapse: visible.length > 1 ? collapse : undefined };
}

function countText(row: Counts, filtered: boolean) {
  const partial = row.selected > 0 && row.selected < row.count;
  return (partial ? fmt(row.selected) + ' / ' : '') + fmt(row.count)
    + (filtered ? ' SV phù hợp' : ' SV');
}

export function RosterHierarchy({
  faculties, editing, expanded, current, onChoose, onShow, onToggle, filtering, sizes,
}: CandidateListProps & { filtering: boolean; sizes: ReadonlyMap<string, number> }) {
  if (!faculties.length) {
    return <StatePanel empty emptyTitle="Không có lớp phù hợp" emptyMessage="Thử thay đổi bộ lọc để xem thêm lớp." />;
  }
  return <div role="region" className={styles.groups}
    aria-label={editing ? 'Chọn sinh viên theo Khoa và lớp' : 'Danh sách xét theo Khoa và lớp'}>
    {faculties.map(faculty => {
      const open = expanded.has(faculty.id);
      const prefix = /^khoa\s/iu.test(faculty.name) ? '' : 'Khoa ';
      return <section key={faculty.id} className={styles.group}>
        <div className={styles.faculty}>
          {editing && <label><SelectionCheckbox row={faculty} label={'Chọn ' + prefix + faculty.name}
            onChoose={select => onChoose(visibleIds([faculty]), select)} /></label>}
          <button type="button" className={styles.row} aria-expanded={open} onClick={event => {
            const group = event.currentTarget.closest('section');
            if (open && group && group.getBoundingClientRect().top < event.currentTarget.getBoundingClientRect().top - 1) {
              group.scrollIntoView({ block: 'start' });
            }
            onToggle(faculty.id);
          }}>
            <Icon name={open ? 'chevron-down' : 'chevron'} size={16} />
            <span className={styles.name}>{faculty.name}</span>
            <span className={styles.note}>{faculty.classes.length} lớp</span>
            <span className={styles.count}>{countText(faculty, filtering)}</span>
          </button>
        </div>
        {open && faculty.classes.map(row => <div key={row.id} className={styles.entry}>
          {editing && <label><SelectionCheckbox row={row} label={'Chọn lớp ' + row.name}
            onChoose={select => onChoose(row.ids, select)} /></label>}
          <button type="button" className={styles.row}
            aria-current={row.id === current || undefined} onClick={() => onShow(row.id)}>
            <span className={styles.name}><span className={styles.srOnly}>Xem SV lớp </span>{row.name}
              {row.type !== 'Lớp chính' && <span className={styles.badge}>{row.type}</span>}
            </span>
            <span>{countText(row, row.count !== sizes.get(row.id))}</span>
            <Icon name="chevron" size={16} />
          </button>
        </div>)}
      </section>;
    })}
  </div>;
}
