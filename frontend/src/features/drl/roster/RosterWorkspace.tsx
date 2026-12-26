import { fmt } from '../shared/display';
import { BackArrow } from '../shared/BackArrow';
import { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import type { RoundDetail } from '../api/rounds';
import { RosterFooter } from './RosterFooter';
import { RosterFilterBar, RosterHierarchy, useRosterExpansion } from './RosterHierarchy';
import { RosterResults, RosterSearchBox, useRosterLookup } from './RosterLookup';
import { ClassStudents } from './RosterStudentPanel';
import { emptyFilters, filterRoster, groupRoster, visibleIds, type Roster } from './selection';
import styles from './RosterSections.module.css';

interface Props {
  readOnly?: boolean;
  client: AuthClient;
  round: RoundDetail;
  active: boolean;
  overlay: boolean;
  roster: Roster;
  mode: 'view' | 'draft' | 'add' | 'extend';
  initialSearch?: string;
  onSearchChange?: (text: string) => void;
  checking: boolean;
  canExtend: boolean;
  onExtend: () => void;
  editLabel?: string;
  blockedReason?: string;
  picked: Set<string>;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onStartEdit: (keyword?: string) => void;
  onCancel: () => void;
  onClear: () => void;
  onSave: () => void;
}


function DraftSummary({ view, editing, filtering, hasSaved, onChoose }: {
  view: ReturnType<typeof groupRoster>;
  editing: boolean;
  filtering: boolean;
  hasSaved: boolean;
  onChoose: Props['onChoose'];
}) {
  if (!editing && !filtering) return null;
  const missing = view.count - view.selected;
  const description = filtering ? 'phù hợp' : hasSaved ? 'đã lưu hoặc có thể bổ sung' : 'đủ điều kiện';
  const action = !filtering && !view.selected ? 'Chọn toàn trường'
    : (view.selected ? 'Chọn thêm ' : 'Chọn ') + fmt(missing) + ' SV';
  return <div className={styles.bar}>
    <strong>{fmt(view.count)} sinh viên {description} · {view.classCount} lớp · {view.faculties.length} Khoa</strong>
    {editing && view.count > 0 && (missing
      ? <button type="button" className={`${kit.btn} ${kit.btnPrimary}`}
          onClick={() => onChoose(visibleIds(view.faculties), true)}>
          <Icon name="plus" size={16} />{action}
        </button>
      : <span className={styles.complete} role="status">✓ {filtering ? 'Đã chọn đủ phạm vi' : 'Đã chọn tất cả'}</span>)}
  </div>;
}

export function RosterWorkspace({
  readOnly, client, round, active, overlay, roster, mode, initialSearch, onSearchChange, checking, canExtend, onExtend, editLabel, blockedReason, picked,
  onChoose, onInspectorOpenChange, onStartEdit, onCancel, onClear, onSave,
}: Props) {
  const editing = mode !== 'view';
  const adding = mode === 'add';
  const extending = mode === 'extend';
  const open = round.status === 'OPEN';
  const [filters, setFilters] = useState(emptyFilters);
  const [panel, setPanel] = useState<string>();
  const filtered = useMemo(() => filterRoster(roster.groups, filters, true), [roster, filters]);
  const view = useMemo(() => groupRoster(filtered.rows, editing ? picked : null),
    [filtered, editing, picked]);
  const filtering = filters.some(values => values.size);
  const { expanded, onToggle, onCollapse } = useRosterExpansion(filters, view);
  const lookup = useRosterLookup({ client, roundId: round.roundId, roster, choosing: adding || mode === 'draft', active, initialSearch });
  const searching = !!lookup.query.trim();
  const current = panel ? filtered.rows.find(row => row.id === panel) : undefined;
  const inspector = active && !searching && !!current;
  const close = useCallback(() => setPanel(undefined), []);
  useLayoutEffect(() => {
    if (!active) return;
    onInspectorOpenChange(inspector);
    return () => onInspectorOpenChange(false);
  }, [inspector, active, onInspectorOpenChange]);

  const main = useRef<HTMLDivElement>(null);
  const returnPosition = useRef<number | undefined>(undefined);
  function search(text: string, immediate = false) {
    if (!searching && text.trim()) returnPosition.current = main.current?.closest('section')?.scrollTop;
    onSearchChange?.(text);
    lookup.search(text, immediate);
  }
  useLayoutEffect(() => {
    if (!active || returnPosition.current === undefined) return;
    const workspace = main.current?.closest('section');
    if (!workspace) return;
    if (searching) {
      workspace.scrollTop = 0;
      main.current?.querySelector('input')?.focus({ preventScroll: true });
    } else {
      workspace.scrollTop = returnPosition.current;
      returnPosition.current = undefined;
    }
  }, [active, searching]);

  if (adding && !roster.groups.length) return <>
    <StatePanel empty emptyTitle="Không có sinh viên đủ điều kiện để bổ sung" />
    <button type="button" className={kit.btn} onClick={onCancel}>Quay lại danh sách</button>
  </>;
  if (!roster.groups.length) return <StatePanel empty emptyTitle="Không có sinh viên đủ điều kiện" />;
  return <div className={styles.layout}>
    <div className={styles.main} inert={inspector && overlay} ref={main}>
      {open && !searching && <div className={styles.bar}>
        <strong>{adding ? 'Bổ sung sinh viên · ' : extending ? 'Gia hạn hàng loạt · ' : ''}
          {fmt(view.count)} sinh viên{filtering ? ' phù hợp' : ''} · {view.classCount} lớp · {view.faculties.length} Khoa
        </strong>
        {!editing ? <div className={styles.actions}>
          {canExtend && <button type="button" className={kit.btn + ' ' + (editLabel && !checking ? kit.btnSecondary : kit.btnPrimary)}
            onClick={() => { close(); onExtend(); }}><Icon name="calendar" size={16} />Gia hạn hàng loạt</button>}
          {editLabel && <button type="button" className={kit.btn + ' ' + (checking ? kit.btnSecondary : kit.btnPrimary)}
            onClick={() => onStartEdit()}>{!checking && <Icon name="plus" size={16} />}{editLabel}</button>}
        </div> : view.count > view.selected ? <button type="button" className={kit.btn + ' ' + kit.btnPrimary}
          onClick={() => onChoose(visibleIds(view.faculties), true)}>
          {view.selected ? 'Chọn thêm ' : filtering ? 'Chọn ' : extending ? 'Chọn toàn đợt · ' : 'Chọn tất cả '}
          {fmt(view.count - view.selected)} SV{filtering ? ' phù hợp' : adding && !view.selected ? ' có thể bổ sung' : ''}
        </button> : view.count > 0 && <span className={styles.complete}>✓ Đã chọn đủ phạm vi</span>}
      </div>}
      {searching ? <div className={styles.bar}>
        <strong role="status">{open || readOnly ? (adding ? 'Tìm sinh viên bổ sung' : 'Tìm trong toàn đợt') + (lookup.total === undefined ? '' : ' · ' + fmt(lookup.total) + ' SV')
          : lookup.total === undefined ? 'Tìm kiếm toàn trường'
          : fmt(lookup.total) + ' sinh viên được tìm thấy trên toàn trường'}</strong>
        <button type="button" className={styles.link} onClick={() => search('')}><BackArrow /> Danh sách</button>
      </div> : !open && <DraftSummary view={view} editing={editing} filtering={filtering}
        hasSaved={roster.saved.size > 0} onChoose={onChoose} />}
      <RosterFilterBar filters={filters} options={filtered.options} groups={roster.groups}
        searching={searching} onCollapse={onCollapse}
        onChange={next => { setFilters(next); close(); }}
        actions={!open && !editing && editLabel && <button type="button" className={`${kit.btn} ${kit.btnPrimary}`}
          onClick={() => onStartEdit()}><Icon name="pencil" size={16} />{editLabel}</button>}>
        <RosterSearchBox lookup={{ ...lookup, search }} />
      </RosterFilterBar>
      {searching
        ? <RosterResults readOnly={readOnly} key={round.scheduleTag} client={client} round={round} mode={mode}
            onFindCandidate={open && !editing && editLabel ? () => onStartEdit(lookup.query.trim()) : undefined}
            lookup={lookup} roster={roster} rows={filtered.rows} picked={editing ? picked : undefined} onChoose={onChoose} />
        : <RosterHierarchy faculties={view.faculties} editing={editing} expanded={expanded} current={current?.id}
            onToggle={onToggle} onChoose={onChoose} onShow={id => setPanel(current?.id === id ? undefined : id)}
            filtering={filtering} sizes={filtered.sizes} />}
      {editing && <RosterFooter roster={roster} picked={picked} filtering={filtering || searching}
        operation={adding || extending ? mode : undefined}
        outside={open && filtering ? picked.size - view.selected : 0}
        blockedReason={extending ? canExtend ? undefined : 'Đã hết hạn chấm của lớp.' : blockedReason} onClear={onClear} onCancel={onCancel} onSave={() => { close(); onSave(); }} />}
    </div>
    {current && <ClassStudents readOnly={readOnly} key={current.id} active={inspector} client={client} round={round} row={current}
      extending={extending} roster={roster} total={filtered.sizes.get(current.id) ?? 0} picked={editing ? picked : undefined}
      onChoose={onChoose} onClose={close} onSearch={text => search(text, true)} />}
  </div>;
}
