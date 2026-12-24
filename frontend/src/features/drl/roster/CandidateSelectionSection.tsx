import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SegmentedControl, kitStyles as kit } from '../../../shared/ui/kit';
import type { RosterEdit, RosterReceipt, RosterSelection } from '../api/roster';
import type { RoundDetail } from '../api/rounds';
import { BulkDeadlineDialog } from './BulkDeadlineDialog';
import { CandidateTable, RosterFilters } from './CandidateTables';
import { RosterConfirmDialog, type RosterReviewSession } from './RosterConfirmDialog';
import { ClassStudents, StudentLookup } from './RosterStudentPanel';
import {
  emptyFilters, filterRoster, groupRoster, pickStudents, reapplyEdit, selectedScope, selectionDelta, visibleIds,
  type Filters, type Roster, type Stage,
} from './selection';
import drl from '../shared/DrlChrome.module.css';
import styles from './RosterSections.module.css';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  active: boolean;
  overlay: boolean;
  roster: Roster;
  editing: boolean;
  editLabel?: string;
  previous?: RosterEdit;
  blockedReason?: string;
  onStartEdit: () => void;
  onCancel: () => void;
  onWindowClosed: () => void;
  onReloadRound: () => void;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onCommitted: (receipt: RosterReceipt, replayed: boolean) => void;
  onReload: (changes: RosterEdit) => void;
}

const STAGES = [
  { value: 'all', label: 'Tất cả' }, { value: 'complete', label: 'Chọn đủ' },
  { value: 'partial', label: 'Chọn một phần' }, { value: 'none', label: 'Chưa chọn' },
] as const;
const number = new Intl.NumberFormat('vi-VN');
const students = (n: number) => `${number.format(n)} SV`;
const scope = (n: number, c: number, f: number) => `${students(n)} · ${c} lớp · ${f} Khoa`;

export function CandidateSelectionSection({
  client, round, active, overlay, roster, editing, editLabel, previous, blockedReason,
  onStartEdit, onCancel, onWindowClosed, onDirtyChange, onBusyChange,
  onInspectorOpenChange, onCommitted, onReload, onReloadRound,
}: Props) {
  const adding = round.status === 'OPEN';
  const hasSaved = roster.saved.size > 0;
  const [extending, setExtending] = useState(false);
  const [deadlineIds, setDeadlineIds] = useState<string[]>();
  const choosing = editing || extending;
  const locked = adding && editing ? roster.saved : undefined;
  const [filters, setFilters] = useState(emptyFilters);
  const [stage, setStage] = useState<Stage>('all');
  const [expanded, setExpanded] = useState(new Set<string>());
  const priorExpanded = useRef(new Set<string>());
  const [panel, setPanel] = useState<string>();
  const [review, setReview] = useState<RosterEdit | RosterSelection>();
  const reviewSession = useRef<RosterReviewSession>({});
  const [picked, setPicked] = useState<Set<string>>(() => editing
    ? previous ? reapplyEdit(roster, previous) : new Set(roster.saved.keys()) : new Set());
  const [reloaded, setReloaded] = useState(!!previous);
  const grid = useRef<HTMLDivElement>(null);

  const filtered = useMemo(() => filterRoster(roster.groups, filters), [roster, filters]);
  const view = useMemo(() => groupRoster(filtered.rows, choosing ? picked : null, stage, locked),
    [filtered, choosing, picked, stage, locked]);
  const total = useMemo(() => selectedScope(roster, picked, !!locked), [roster, picked, locked]);
  const dirty = useMemo(() => editing && (picked.size !== roster.saved.size || Array.from(picked).some(id => !roster.saved.has(id))),
    [editing, picked, roster.saved]);
  const filtering = stage !== 'all' || filters.some(set => set.size);
  const selectedHere = view.selected - view.locked;
  const missing = view.count - view.selected;
  const caption = scope(view.count, view.classCount, view.faculties.length);
  const current = panel && panel !== 'lookup' ? filtered.rows.find(row => row.id === panel) : undefined;
  const inspector = active && (panel === 'lookup' || !!current);

  useLayoutEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);
  useLayoutEffect(() => {
    if (!active) return;
    onInspectorOpenChange(inspector);
    return () => onInspectorOpenChange(false);
  }, [inspector, active, onInspectorOpenChange]);
  useEffect(() => {
    if (!active) setPanel(undefined);
  }, [active]);

  const changeSelection = useCallback((ids: Iterable<string>, select: boolean) => {
    // Consume a faculty's single-use iterator once, outside React's replayable state updater.
    setPicked(pickStudents(picked, ids, select, locked));
  }, [picked, locked]);
  const close = useCallback(() => setPanel(undefined), []);

  function setScope(next: Filters, nextStage: Stage) {
    if (nextStage !== 'all' && stage === 'all') priorExpanded.current = expanded;
    if (filters !== next) priorExpanded.current = new Set();
    setExpanded(nextStage === 'all' ? priorExpanded.current : new Set(roster.groups.map(g => g.facultyId)));
    setFilters(next);
    setStage(nextStage);
    setPanel(undefined);
    if (grid.current) grid.current.scrollTop = 0;
  }

  function toggleExtension(next: boolean) {
    setExtending(next);
    setPanel(undefined);
    setPicked(new Set());
    setStage('all');
    setDeadlineIds(undefined);
  }

  function confirm() {
    if (extending) {
      setPanel(undefined);
      setDeadlineIds([...picked].map(id => roster.saved.get(id)!));
      return;
    }
    const delta = selectionDelta(roster.saved, picked);
    const adjusting = !adding && hasSaved;
    // Both lists come from unique IDs. A different order of clicks is still the same selection.
    const scope = JSON.stringify([round.roundId, adjusting ? 'EDIT_DRAFT' : 'ADD_STUDENTS',
      [...delta.addStudentIds].sort(), [...delta.removeBallotIds].sort()]);
    if (reviewSession.current.scope !== scope) reviewSession.current = { scope };
    setPanel(undefined);
    setReview(adjusting ? delta : { mode: 'STUDENTS', studentIds: delta.addStudentIds });
  }

  const reset = <>
    {filtering && <button type="button" className={styles.link} onClick={() => setScope(emptyFilters(), 'all')}>Xóa bộ lọc</button>}
    {view.faculties.filter(f => expanded.has(f.id)).length > 1 &&
      <button type="button" className={styles.link} onClick={() => setExpanded(new Set())}>Thu gọn tất cả</button>}
  </>;
  const chooseLabel = !view.count ? 'Chọn sinh viên' : !missing ? 'Đã chọn tất cả'
    : !filtering && !view.selected ? `Chọn toàn trường (${students(view.count)})`
    : (view.selected ? 'Chọn thêm ' : 'Chọn ') + students(missing);
  return (
    <div className={styles.layout}>
      <div className={styles.main} inert={inspector && overlay}>
        {reloaded && <NoticeBanner tone="warn" action={<button type="button" className={kit.btn} onClick={() => setReloaded(false)}>Đóng</button>}>
          Danh sách vừa được cập nhật. Các thay đổi còn phù hợp đã được giữ lại. Hãy kiểm tra trước khi lưu.
        </NoticeBanner>}
        {!choosing && (
          <div className={styles.bar}>
            <div className={styles.actions}><strong>{caption}</strong>{reset}</div>
            <div className={styles.actions}>
              <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setPanel('lookup')}>
                <Icon name="search" size={16} />Tra cứu SV
              </button>
              {adding && round.schedule && hasSaved && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
                onClick={() => toggleExtension(true)}>
                <Icon name="calendar" size={16} />Gia hạn tự đánh giá
              </button>}
              {editLabel && <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} onClick={onStartEdit}>
                <Icon name={adding ? 'plus' : 'pencil'} size={16} />{editLabel}
              </button>}
            </div>
          </div>
        )}
        <RosterFilters filters={filters} options={filtered.options} onChange={next => setScope(next, stage)} />
        {extending && <div className={styles.bar}>
          <strong>Gia hạn tự đánh giá</strong>
          <span className={styles.muted}>Chỉ gia hạn cho SV chưa xác nhận ở lớp chưa chốt điểm.</span>
        </div>}
        {choosing && <div className={`${styles.selectionBar} ${drl.segmentedFilters}`}>
          <SegmentedControl ariaLabel="Trạng thái chọn lớp" options={STAGES} value={stage} onChange={next => setScope(filters, next)} />
          <div className={styles.actions}><span className={styles.muted}>{caption}</span>{reset}</div>
          <div className={`${styles.actions} ${styles.bulkActions}`}>
            {filtering && selectedHere > 0 &&
              <button type="button" className={`${kit.btn} ${styles.drop}`}
                onClick={() => changeSelection(visibleIds(view.faculties), false)}>Bỏ chọn {students(selectedHere)}</button>}
            <button type="button" className={`${kit.btn} ${styles.pick}`} disabled={!missing}
              onClick={() => changeSelection(visibleIds(view.faculties), true)}>
              <Icon name={view.count && !missing ? 'check' : 'plus'} size={16} />{chooseLabel}
            </button>
          </div>
        </div>}
        <div ref={grid} className={`${drl.tableFrame} ${styles.grid}`}>
          <CandidateTable faculties={view.faculties} editing={choosing} expanded={expanded} current={current?.id}
            onToggle={id => setExpanded(prev => {
              const next = new Set(prev);
              if (next.has(id)) next.delete(id); else next.add(id);
              return next;
            })}
            onChoose={changeSelection} onShow={id => setPanel(current?.id === id ? undefined : id)} />
        </div>
        {choosing && <>
          {dirty && blockedReason && <NoticeBanner tone="warn">{blockedReason}</NoticeBanner>}
          {extending && total.count > 20_000 && <NoticeBanner tone="warn">
            Chọn tối đa 20.000 SV mỗi lần gia hạn. Hãy thu hẹp phạm vi theo Khoa hoặc lớp.
          </NoticeBanner>}
          <div className={`${styles.bar} ${styles.footer}`}>
            <div aria-live="polite">
              <strong>{locked ? 'Bổ sung ' : 'Đã chọn '}{scope(total.count, total.classes, total.faculties)}</strong>
              {filtering && <div className={styles.muted}>Trong phạm vi lọc có {students(selectedHere)} {locked ? 'chọn thêm' : 'đã chọn'}</div>}
            </div>
            <div className={styles.actions}>
              {total.count > 0 && <button type="button" className={`${kit.btn} ${styles.drop}`}
                onClick={() => setPicked(new Set(locked?.keys()))}>Bỏ chọn tất cả</button>}
              {hasSaved && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={extending ? () => toggleExtension(false) : onCancel}>Hủy</button>}
              <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={extending ? !total.count || total.count > 20_000 : !dirty || !!blockedReason} onClick={confirm}>
                {extending ? 'Tiếp tục' : adding ? 'Lưu bổ sung' : hasSaved ? 'Lưu thay đổi' : 'Lưu danh sách'}
              </button>
            </div>
          </div>
        </>}
      </div>
      {active && panel === 'lookup' && <StudentLookup client={client} round={round} onClose={close} />}
      {active && current && <ClassStudents key={current.id} client={client} round={round} row={current}
        roster={roster} total={filtered.sizes.get(current.id) ?? 0} picked={choosing ? picked : undefined} extending={extending}
        onChoose={changeSelection} onClose={close} />}
      {deadlineIds && active && round.schedule && <BulkDeadlineDialog client={client} roundId={round.roundId}
        schedule={round.schedule} ballotIds={deadlineIds} onBusyChange={onBusyChange}
        onClose={done => done ? toggleExtension(false) : setDeadlineIds(undefined)} />}
      {review && active && <RosterConfirmDialog client={client} round={round} review={review} session={reviewSession}
        savedScope={roster.savedScope} onReloadRound={onReloadRound}
        onClose={() => setReview(undefined)} onCommitted={onCommitted} onBusyChange={onBusyChange}
        onWindowClosed={onWindowClosed} onReload={() => onReload(selectionDelta(roster.saved, picked))} />}
    </div>
  );
}
