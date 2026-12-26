import type { Progress } from '../api/results';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, PaginationBar, SearchBox, SegmentedControl, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Conditions, type usePublication } from '../rounds/Publication';
import { readyForPublication } from '../api/publication';
import type { RoundDetail } from '../api/rounds';
import { RosterFilters } from '../roster/CandidateTables';
import { changeFilter, emptyFilters } from '../roster/selection';
import { RoundProgressTimeline } from './RoundProgressTimeline';
import { useDeadlinePassed } from '../rounds/useDeadlinePassed';
import { DRL_PAGE_SIZES, foldVietnamese } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import { loadProgress } from './loadProgress';
import { matchesStage, ratioCompare, stages, type Stage } from './progressView';
import { fmt } from '../shared/display';
import { byClass, ClassTable, FacultyTable, ProgressInspector, type FacultySort } from './ProgressTables';
import styles from './RoundProgress.module.css';

const modes = [{ value: 'faculty', label: 'Theo Khoa' }, { value: 'class', label: 'Theo lớp' }] as const;
type Props = {
  client: AuthClient; detail: RoundDetail; active: boolean; overlay: boolean;
  publication?: ReturnType<typeof usePublication>;
  jump?: { stage: Stage };
  onScores?: (id: string) => void;
  onInspector: (open: boolean) => void;
  onAssignments?: (classId: string) => void;
  onReview?: (target: string, rows: Progress[]) => void;
  onPublished: () => void;
};

export function RoundProgress({ publication, jump, onScores, client, detail, active, overlay, onInspector, onAssignments, onReview, onPublished }: Props) {
  const { roundId, schedule } = detail;
  const started = useDeadlinePassed(active && schedule ? Date.parse(schedule.selfStartAt) : 0);
  const classStarted = useDeadlinePassed(active && schedule ? Date.parse(schedule.classStartAt) : 0);
  const phase = !started ? 'Chưa bắt đầu' : !classStarted ? 'SV tự đánh giá' : undefined;
  const load = useCallback((signal: AbortSignal) => loadProgress(client, roundId, signal, publication?.data), [client, roundId, publication?.data]);
  const read = useDrlRead(load, active && (!publication || !!publication.data));
  const refresh = publication?.retry ?? read.retry;
  const data = read.data?.published ? undefined : read.data;
  const [mode, setMode] = useState<'faculty' | 'class'>('faculty');
  const [query, setQuery] = useState('');
  const [filters, setFilters] = useState(emptyFilters);
  const [stage, setStage] = useState<Stage>('all');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(50);
  const [order, setOrder] = useState(0);
  const [facultyOrder, setFacultyOrder] = useState<FacultySort>({ key: 'name', reverse: false });
  const [conditions, setConditions] = useState(false);
  const [selected, select] = useState<string>();
  const controls = useRef<HTMLDivElement>(null);
  const selectedRow = selected && data?.rows.find(row => row.classRoundId === selected);
  const inspect = !!selectedRow && active;
  useLayoutEffect(() => {
    if (!active) return;
    onInspector(inspect);
    return () => onInspector(false);
  }, [inspect, active, onInspector]);
  useEffect(() => {
    if (!active) { select(undefined); setConditions(false); }
    if (read.data?.published) onPublished();
  }, [active, read.data, onPublished]);

  const term = foldVietnamese(query.trim());
  const rows = useMemo(() => {
    if (!data || mode !== 'class') return [];
    const exact = (code: string) => Number(foldVietnamese(code) === term);
    return data.rows.filter(row => (!filters[1].size || filters[1].has(row.facultyRoundId)) && matchesStage(row,stage)
      && (!term || foldVietnamese(row.classCode).includes(term) || foldVietnamese(row.className).includes(term)))
      .sort((a,b) => (term && (exact(b.classCode) - exact(a.classCode))) ||
        order * ratioCompare(a.selfConfirmedCount,a.studentCount,b.selfConfirmedCount,b.studentCount) || byClass(a,b));
  }, [data, mode, filters, stage, term, order]);
  const pages = Math.ceil(rows.length / size);
  const index = Math.min(page, Math.max(0, pages - 1));
  useEffect(() => {
    if (jump) narrow(jump.stage);
  }, [jump]);
  if (!active) return null;
  if (publication && !publication.data) return <StatePanel loading={publication.loading} error={publication.error} onRetry={refresh}/>;
  if (!data) return <StatePanel loading={read.loading || read.data?.published} error={read.error} onRetry={refresh}/>;

  const pub = data.totals.publication;
  const pending = pub.signedCount - pub.confirmedCount;
  const ready = readyForPublication(pub);
  const filtered = !!filters[1].size || stage !== 'all';
  const stageOption = (key: Stage) => <option key={key} value={key}>{stages[key]}</option>;
  function resetPage() {
    select(undefined);
    setPage(0);
  }
  function scrollToList() {
    requestAnimationFrame(() => controls.current?.scrollIntoView({ block: 'start' }));
  }
  function narrow(value: Stage, faculty?: string) {
    setMode('class');
    setQuery('');
    setFilters(faculty ? changeFilter(emptyFilters(),1,faculty) : emptyFilters());
    setStage(value);
    setOrder(0);
    resetPage();
    scrollToList();
  }
  const viewConditions = () => { select(undefined); setConditions(true); };
  const review = onReview && ((target: string) => onReview(target, data.rows));
  return <div className={styles.workspace}>
    <div className={styles.main} inert={overlay && inspect}>
      <div className={styles.bar}>
        <h2>Tiến độ toàn đợt</h2>
        <span className={styles.updated}>Cập nhật lúc {data.updated}</span>
        <button className={kit.btn + ' ' + kit.btnSecondary} onClick={() => { select(undefined); refresh(); }}>
          <Icon name="refresh" size={15}/> Làm mới
        </button>
      </div>
      <RoundProgressTimeline totals={data.totals} />
      {pending > 0 ? <div className={styles.work}>
        <strong>{fmt(pending)} lớp chờ CTSV xác nhận</strong>
        {review && <button className={styles.link} onClick={() => review('pending')}>Xem hồ sơ lớp <Icon name="arrow" size={15}/></button>}
      </div> : ready && !publication && <div className={styles.done}>✓ Đã đủ điều kiện công bố. Chờ Phó trưởng phòng duyệt.</div>}
      <div className={styles.controls} ref={controls}>
        <SegmentedControl ariaLabel="Xem tiến độ" options={modes} value={mode} onChange={value => {
          select(undefined); setMode(value);
        }}/>
        {!publication && <button className={styles.link} onClick={viewConditions}>Xem điều kiện công bố <Icon name="chevron" size={14}/></button>}
      </div>
      {!data.rows.length ? <StatePanel empty emptyTitle="Chưa có lớp trong đợt này."/> : <>
        {mode === 'faculty' ? <FacultyTable groups={data.faculties} order={facultyOrder}
          onSort={setFacultyOrder} onSelect={id => narrow('all', id)}/> : <>
          <div className={styles.filters}>
            <SearchBox className={styles.search} label="Tìm mã, tên lớp" placeholder="Tìm mã, tên lớp..." value={query}
              onChange={value => { setQuery(value); resetPage(); }} maxLength={200}/>
            <RosterFilters filters={filters} columns={[1]} className={styles.faculty}
              options={[[],data.faculties.map(g => [g.id,g.name])]}
              onSelect={(i,value) => { setFilters(changeFilter(filters,i,value)); resetPage(); }}/>
            <select aria-label="Tình trạng" value={stage} onChange={e => { setStage(e.target.value as Stage); resetPage(); }}>
              {stageOption('all')}
              <optgroup label="Điều kiện công bố">{stageOption('unsent')}{stageOption('unsigned')}{stageOption('unconfirmed')}</optgroup>
              <optgroup label="Sinh viên và lớp">{stageOption('self')}{stageOption('unlocked')}{stageOption('handover')}</optgroup>
              <optgroup label="Bàn giao">{stageOption('faculty')}{stageOption('pending')}{stageOption('confirmed')}</optgroup>
            </select>
          </div>
          <div className={styles.bar}>
            <span role="status">{fmt(rows.length)} lớp · {fmt(rows.reduce((sum,row) => sum + row.studentCount,0))} sinh viên</span>
            {(filtered || term) && <button className={styles.link} onClick={() => narrow('all')}>Xóa bộ lọc</button>}
          </div>
          {!rows.length ? <div className={styles.empty}>
            Không tìm thấy lớp phù hợp{filtered && ' trong phạm vi đang lọc'}.
            {filtered && term && <button className={styles.link} onClick={() => {
              setStage('all'); setFilters(emptyFilters()); resetPage();
            }}>Tìm trong toàn đợt</button>}
            {term && <button className={styles.link} onClick={() => { setQuery(''); resetPage(); }}>Xóa tìm kiếm</button>}
          </div> : <>
            <ClassTable rows={rows.slice(index * size,(index + 1)*size)} phase={phase} onReview={review}
              selected={selected} onSelect={id => select(id === selected ? undefined : id)}
              order={order} onSort={() => { setOrder(order === 1 ? -1 : order === -1 ? 0 : 1); resetPage(); }}/>
            <PaginationBar page={{number:index, size, totalElements:rows.length, totalPages:pages}} pageSizeOptions={DRL_PAGE_SIZES}
              onPageSizeChange={value => { setSize(value); resetPage(); scrollToList(); }}
              onPageChange={value => { select(undefined); setPage(value); scrollToList(); }}/>
          </>}
        </>}
      </>}
    </div>
    {selectedRow && <ProgressInspector onAssignments={onAssignments} row={selectedRow} phase={phase} onScores={onScores} onReview={review} onClose={() => select(undefined)}/>}
    {conditions && <ModalDialog title="Điều kiện công bố" onClose={() => setConditions(false)}
      footer={<button className={kit.btn + ' ' + kit.btnSecondary} onClick={() => setConditions(false)}>Đóng</button>}>
      <Conditions data={pub} inspect={stage => { setConditions(false); narrow(stage); }}/>
    </ModalDialog>}
  </div>;
}
