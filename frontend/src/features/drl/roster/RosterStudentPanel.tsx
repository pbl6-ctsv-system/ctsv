import { useCallback, useEffect, useId, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SearchBox, SegmentedControl, SideInspector, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { listSavedRoster, previewCandidates, type BallotItem, type CandidateItem } from '../api/roster';
import type { DeadlineItem, RoundDetail } from '../api/rounds';
import { StudentDeadline, useClassDeadlines } from './StudentDeadline';
import { foldVietnamese } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import { CURRICULA, type ClassRow, type Roster } from './selection';
import drl from '../shared/DrlChrome.module.css';
import styles from './RosterSections.module.css';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  onClose: () => void;
}

type Student = BallotItem | CandidateItem;

function useSavedDeadlines() {
  const [saved, setSaved] = useState(new Map<string, DeadlineItem>());
  const onSaved = (item: DeadlineItem) => setSaved(prev => new Map(prev).set(item.ballotId, item));
  return { saved, onSaved };
}

function Person({ client, student, round, roster, picked, extending, onChoose, initial, single, onSaved }: {
  client: AuthClient;
  initial?: DeadlineItem;
  single?: boolean;
  onSaved: (item: DeadlineItem) => void;
  student: Student;
  round: RoundDetail;
  roster?: Roster;
  picked?: Set<string>;
  extending?: boolean;
  onChoose?: (ids: Iterable<string>, select: boolean) => void;
}) {
  const id = student.studentId;
  const group = roster?.students.get(id);
  const saved = 'ballotId' in student;
  const locked = !extending && picked && saved && round.status === 'OPEN';
  const combined = group?.classType === 'COMBINED' || (saved && student.classType === 'COMBINED');
  const curriculum = group?.curriculumType || (saved && student.curriculumType);
  const meta = [
    student.studentCode, !roster && student.evaluationClassName, combined && student.trainingClassName,
    group?.cohortCode || (saved && student.cohortCode), curriculum && CURRICULA[curriculum],
  ].filter(Boolean);
  const Wrapper = picked ? 'label' : 'div';
  return <Wrapper className={styles.person}>
    {picked && <input type="checkbox" disabled={locked} checked={picked.has(id)}
      onChange={e => onChoose?.([id], e.target.checked)} />}
    <span>
      <strong>{student.studentName || 'Chưa có họ tên'}</strong>
      <small>{meta.join(' · ')}</small>
      {!roster && <small>{student.facultyName}</small>}
      {locked && <small>Đã có trong đợt</small>}
      {saved && (!picked || extending) && round.status === 'OPEN' && student.confirmed &&
        <small className={styles.confirmed}>Đã xác nhận</small>}
      {saved && !picked && round.status === 'OPEN' && !student.confirmed &&
        <StudentDeadline client={client} student={student} roundId={round.roundId}
          initial={initial} single={single} onSaved={onSaved} />}
    </span>
  </Wrapper>;
}

export function StudentLookup({ client, round, onClose }: Props) {
  const deadlines = useSavedDeadlines();
  const [query, setQuery] = useState('');
  const [submitted, setSubmitted] = useState('');
  const [page, setPage] = useState(0);
  const input = useId();
  useEffect(() => document.getElementById(input)?.focus(), [input]);
  const load = useCallback((signal: AbortSignal) => listSavedRoster(client, round.roundId,
    { keyword: submitted, studentOnly: true, page, size: 15 }, signal), [client, round.roundId, page, submitted]);
  const { data, error, loading, retry } = useDrlRead(load, !!submitted);
  const pages = data?.page.totalPages ?? 0;

  return <SideInspector title="Tra cứu sinh viên" ariaLabel="Tra cứu sinh viên" onClose={onClose}
    footer={pages > 1 && <div className={styles.bar}>
      <button type="button" className={kit.btn} aria-label="Trang trước" disabled={!page} onClick={() => setPage(page - 1)}>
        <Icon name="chevron-left" size={16} />
      </button>
      Trang {page + 1} / {pages}
      <button type="button" className={kit.btn} aria-label="Trang sau" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
        <Icon name="chevron" size={16} />
      </button>
    </div>}>
    <form className={styles.tools} onSubmit={event => {
      event.preventDefault();
      setPage(0);
      if (submitted === query.trim() && error) retry();
      setSubmitted(query.trim());
    }}>
      <SearchBox id={input} label="MSSV hoặc họ tên" placeholder="MSSV hoặc họ tên" maxLength={200} value={query}
        onChange={value => { setQuery(value); setSubmitted(''); }} />
      <button type="submit" className={`${kit.btn} ${kit.btnPrimary}`} aria-label="Tìm kiếm"
        disabled={!query.trim() || loading}><Icon name="arrow" size={16} /></button>
    </form>
    {!submitted && <p className={styles.nil}>Nhập mã số sinh viên hoặc họ tên để tra cứu trong danh sách đã lưu.
      {round.status === 'OPEN' && ' Có thể gia hạn tự đánh giá cho sinh viên chưa xác nhận nếu lớp chưa chốt điểm.'}
    </p>}
    {(loading || error) && <StatePanel loading={loading} error={error} onRetry={retry} />}
    {data && <div>
      <div className={data.items.length ? styles.muted : styles.nil} role="status">
        {data.items.length ? `Tìm thấy ${data.page.totalElements.toLocaleString('vi-VN')} sinh viên`
          : 'Không tìm thấy sinh viên trong danh sách xét của đợt này.'}
      </div>
      {data.items.map(student => <Person key={student.ballotId} client={client} round={round} student={student}
        single={data.items.length === 1} initial={deadlines.saved.get(student.ballotId)} onSaved={deadlines.onSaved} />)}
    </div>}
  </SideInspector>;
}

// Each class is small. Page only this class and keep its member names in memory until the panel closes.
async function classNames(client: AuthClient, roundId: string, evaluationClassId: string, saved: boolean, signal: AbortSignal) {
  const rows: Student[] = [];
  let page = 0;
  do {
    const result = saved
      ? await listSavedRoster(client, roundId, { page, size: 100, evaluationClassId }, signal)
      : await previewCandidates(client, roundId, { page, size: 100, filter: { evaluationClassId } }, signal);
    rows.push(...result.items);
    if (++page >= result.page.totalPages || !result.items.length) break;
  } while (!signal.aborted);
  return rows;
}

const collator = new Intl.Collator('vi', { numeric: true });
export function ClassStudents({ client, round, row, roster, total, picked, extending, onChoose, onClose }: Props & {
  row: ClassRow;
  roster: Roster;
  total: number;
  picked?: Set<string>;
  extending?: boolean;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
}) {
  const [query, setQuery] = useState('');
  const [stage, setStage] = useState('all');
  const load = useCallback(async (signal: AbortSignal) => {
    const [saved, current] = await Promise.all([
      row.ids.some(id => roster.saved.has(id)) ? classNames(client, round.roundId, row.id, true, signal) : [],
      row.ids.some(id => !roster.saved.has(id)) ? classNames(client, round.roundId, row.id, false, signal) : [],
    ]);
    const names = new Map<string, Student>();
    for (const item of current) {
      if (!roster.saved.has(item.studentId) && 'reason' in item && item.reason === 'ELIGIBLE') names.set(item.studentId, item);
    }
    for (const item of saved) {
      if ('ballotId' in item && roster.saved.get(item.studentId) === item.ballotId) names.set(item.studentId, item);
    }
    return row.ids.map(id => names.get(id)).filter((item): item is Student => !!item)
      .sort((a, b) => collator.compare(a.studentName || '', b.studentName || '')
        || collator.compare(a.studentCode || '', b.studentCode || ''));
  }, [client, round.roundId, row, roster]);
  const { data, error, loading, retry } = useDrlRead(load);
  const deadlines = useSavedDeadlines();
  const first = data?.find((item): item is BallotItem => 'ballotId' in item && !item.confirmed);
  const limits = useClassDeadlines(client, round.roundId, !picked && round.status === 'OPEN' ? first?.classRoundId : undefined);
  const matches = useMemo(() => {
    const text = foldVietnamese(query.trim());
    return data?.filter(item => !text || foldVietnamese(item.studentCode).includes(text)
      || foldVietnamese(item.studentName).includes(text)) ?? [];
  }, [data, query]);
  const selected = picked ? matches.filter(item => picked.has(item.studentId)).length : 0;
  const shown = picked && stage !== 'all'
    ? matches.filter(item => picked.has(item.studentId) === (stage === 'picked')) : matches;
  const caption = row.ids.length === total ? `${total} sinh viên` : `${row.ids.length}/${total} sinh viên phù hợp với bộ lọc`;
  const empty = !matches.length ? 'Không tìm thấy sinh viên trong lớp.'
    : stage === 'picked' ? 'Chưa chọn sinh viên nào trong kết quả.' : 'Đã chọn tất cả sinh viên phù hợp.';

  return <SideInspector title={'Lớp ' + row.name} ariaLabel={'Lớp ' + row.name} subtitle={caption} focusKey={row.id}
    onClose={onClose} error={error} loading={loading} onRetry={retry}>
    <div className={`${styles.tools} ${drl.segmentedFilters}`}>
      <SearchBox label="MSSV hoặc họ tên" placeholder="MSSV hoặc họ tên" maxLength={200} value={query} onChange={setQuery} />
      {picked && <SegmentedControl ariaLabel="Trạng thái chọn sinh viên" value={stage} onChange={setStage} options={[
        { value: 'all', label: 'Tất cả ' + matches.length },
        { value: 'picked', label: 'Đã chọn ' + selected },
        { value: 'remaining', label: 'Chưa chọn ' + (matches.length - selected) },
      ]} />}
    </div>
    {limits.error && <NoticeBanner tone="warn">
      Chưa tải được hạn tự đánh giá của lớp. <button type="button" className={styles.link} onClick={limits.retry}>Thử lại</button>
    </NoticeBanner>}
    {data && data.length !== row.ids.length && <NoticeBanner tone="warn">
      Dữ liệu lớp đã thay đổi. Hãy kiểm tra lại danh sách trước khi lưu.
    </NoticeBanner>}
    <div>
      {shown.map(student => <Person key={student.studentId} client={client} round={round} student={student} roster={roster}
        initial={'ballotId' in student ? deadlines.saved.get(student.ballotId) ?? limits.data?.get(student.ballotId) : undefined}
        onSaved={deadlines.onSaved}
        picked={picked} extending={extending} onChoose={onChoose} />)}
      {!shown.length && <div className={styles.nil} role="status">
        {empty}
        {(query || stage !== 'all') && <button type="button" className={styles.link}
          onClick={() => { setQuery(''); setStage('all'); }}>Xem tất cả</button>}
      </div>}
    </div>
  </SideInspector>;
}
