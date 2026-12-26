import { collectPages } from '../shared/collectPages';
import { BackArrow } from '../shared/BackArrow';
import { useCallback, useEffect, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, SearchBox, SegmentedControl, SideInspector } from '../../../shared/ui/kit';
import { listSavedRoster, previewCandidates, type BallotItem, type CandidateItem } from '../api/roster';
import type { DeadlineItem, RoundDetail } from '../api/rounds';
import { StudentDeadline, useClassDeadlines } from './StudentDeadline';
import { useDrlRead } from '../shared/useDrlRead';
import { CURRICULA, type ClassRow, type Roster } from './selection';
import { formatVnDateTime } from '../shared/roundTime';
import { classView } from './classView';
import drl from '../shared/DrlChrome.module.css';
import styles from './RosterSections.module.css';
import panel from './ClassStudents.module.css';

interface Props {
  readOnly?: boolean;
  active: boolean;
  client: AuthClient;
  round: RoundDetail;
  onClose: () => void;
}

type Student = BallotItem | CandidateItem;

function useSavedDeadlines(active: boolean) {
  const [saved, setSaved] = useState(new Map<string, DeadlineItem>());
  // Another tab can change the common deadline. Retain the search, not stale individual limits.
  useEffect(() => {
    if (!active) setSaved(new Map());
  }, [active]);
  const onSaved = (item: DeadlineItem) => setSaved(prev => new Map(prev).set(item.ballotId, item));
  return { saved, onSaved };
}

type SharedFacts = { cohort?: string | null; curriculum?: keyof typeof CURRICULA };

function Person({ readOnly, client, student, round, roster, picked, extending, onChoose, initial, onSaved,
  common, compare, outside }: {
  client: AuthClient;
  readOnly?: boolean;
  initial?: DeadlineItem;
  onSaved: (item: DeadlineItem) => void;
  student: Student;
  round: RoundDetail;
  roster: Roster;
  common?: SharedFacts;
  compare?: boolean;
  outside?: boolean;
  picked?: Set<string>;
  extending?: boolean;
  onChoose?: (ids: Iterable<string>, select: boolean) => void;
}) {
  const id = student.studentId;
  const group = roster.students.get(id);
  const saved = 'ballotId' in student;
  const locked = !extending && picked && saved && round.status === 'OPEN';
  const combined = group?.classType === 'COMBINED' || (saved && student.classType === 'COMBINED');
  const curriculum = group?.curriculumType || (saved && student.curriculumType);
  const cohort = group?.cohortCode || (saved && student.cohortCode);
  const meta = [
    student.studentCode,
    combined && (!common || student.trainingClassName !== student.evaluationClassName) && student.trainingClassName,
    cohort && cohort !== common?.cohort && (common ? 'Khóa ' + cohort : cohort),
    curriculum && curriculum !== common?.curriculum && CURRICULA[curriculum],
    outside && 'Ngoài bộ lọc',
  ].filter(Boolean);
  const Wrapper = picked && !compare ? 'label' : 'div';
  const changed = round.status === 'DRAFT' && picked && !compare && !!roster.saved.size && saved !== picked.has(id);
  return <Wrapper className={styles.person}>
    {picked && compare && <span className={panel.mark}>
      {picked.has(id) && <span role="img" aria-label="Đã chọn">✓</span>}
    </span>}
    {picked && !compare && <input type="checkbox" disabled={locked} checked={picked.has(id)}
      onChange={e => onChoose?.([id], e.target.checked)} />}
    <span className={panel.identity}>
      <strong>{student.studentName || 'Chưa có họ tên'}</strong>
      <small>{meta.join(' · ')}</small>
      {extending && initial?.extendedSelfDeadline && <small>Hạn riêng · {formatVnDateTime(initial.extendedSelfDeadline)}</small>}
      {saved && (!picked || extending) && round.status === 'OPEN' && student.confirmed &&
        <small className={styles.confirmed}>Đã xác nhận</small>}
    </span>
    {!readOnly && saved && !picked && !compare && round.status === 'OPEN' && !student.confirmed &&
        <StudentDeadline client={client} student={student} roundId={round.roundId}
          classStartAt={round.schedule?.classStartAt} initial={initial} compact onSaved={onSaved} />}
    {changed && <span className={saved ? panel.removed : panel.added}>{saved ? 'Sẽ gỡ' : 'Thêm mới'}</span>}
  </Wrapper>;
}

// Each class is small. Page only this class and keep its member names in memory until the panel closes.
async function classNames(client: AuthClient, roundId: string, evaluationClassId: string, saved: boolean, signal: AbortSignal) {
  return collectPages<Student>(page => saved
      ? listSavedRoster(client, roundId, { page, size: 100, evaluationClassId }, signal)
      : previewCandidates(client, roundId, { page, size: 100, filter: { evaluationClassId } }, signal),
    { signal, key: row => row.studentId });
}

const collator = new Intl.Collator('vi', { numeric: true });
function commonFacts(roster: Roster, ids: string[]): SharedFacts {
  const first = roster.students.get(ids[0]);
  if (!first) return {};
  return {
    cohort: ids.every(id => roster.students.get(id)?.cohortCode === first.cohortCode) ? first.cohortCode : undefined,
    curriculum: ids.every(id => roster.students.get(id)?.curriculumType === first.curriculumType)
      ? first.curriculumType : undefined,
  };
}

export function ClassStudents({ readOnly, active, client, round, row, roster, total, picked, extending, onChoose, onClose, onSearch }: Props & {
  row: ClassRow;
  roster: Roster;
  total: number;
  picked?: Set<string>;
  extending?: boolean;
  onSearch?: (keyword: string) => void;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
}) {
  const [query, setQuery] = useState('');
  const [stage, setStage] = useState('all');
  const [comparing, setComparing] = useState(false);
  const showStatus = round.status === 'OPEN' && (!picked || extending);
  const limited = row.ids.length < total;
  const compare = limited && comparing;
  const scope = useMemo(() => new Set(row.ids), [row.ids]);
  // The round index, not the current source response, defines the entire class for comparison.
  const classIds = useMemo(() => limited
    ? roster.groups.filter(g => g.evaluationClassId === row.id).flatMap(g => g.studentIds)
    : row.ids, [limited, roster.groups, row.id, row.ids]);
  const common = useMemo(() => commonFacts(roster, compare ? classIds : row.ids),
    [roster, compare, classIds, row.ids]);
  const load = useCallback(async (signal: AbortSignal) => {
    const [saved, current] = await Promise.all([
      classIds.some(id => roster.saved.has(id)) ? classNames(client, round.roundId, row.id, true, signal) : [],
      classIds.some(id => !roster.saved.has(id)) ? classNames(client, round.roundId, row.id, false, signal) : [],
    ]);
    const names = new Map<string, Student>();
    for (const item of current) {
      if (!roster.saved.has(item.studentId) && 'reason' in item && item.reason === 'ELIGIBLE') names.set(item.studentId, item);
    }
    for (const item of saved) {
      if ('ballotId' in item && roster.saved.get(item.studentId) === item.ballotId) names.set(item.studentId, item);
    }
    return classIds.map(id => names.get(id)).filter((item): item is Student => !!item)
      .sort((a, b) => collator.compare(a.studentName || '', b.studentName || '')
        || collator.compare(a.studentCode || '', b.studentCode || ''));
  }, [client, round.roundId, classIds, row.id, roster.saved]);
  const { data, error, loading, retry } = useDrlRead(load, active);
  const deadlines = useSavedDeadlines(active);
  const first = data?.find((item): item is BallotItem => 'ballotId' in item && !item.confirmed);
  const limits = useClassDeadlines(client, round.roundId, showStatus && !readOnly ? first?.classRoundId : undefined);
  if (!active) return null;
  const lockedClass = !!(first && limits.data?.get(first.ballotId)?.classLockedAt);
  const { pending, count, selected, shown, missing } = classView(data ?? [], scope, picked, query, stage, compare);
  const incomplete = data && data.length !== classIds.length;
  function showClass(value: boolean) {
    setComparing(value);
    setStage('all');
  }
  const empty = !count ? limited && !compare ? `Không tìm thấy trong ${scope.size} SV phù hợp.` : 'Không tìm thấy sinh viên trong lớp.'
    : stage === 'pending' ? 'Không có sinh viên chưa xác nhận.' : stage === 'picked' ? 'Chưa chọn sinh viên nào trong kết quả.' : 'Đã chọn tất cả sinh viên phù hợp.';
  const classLabel = [row.facultyName, row.type === 'Lớp ghép' && row.type, common?.cohort && 'Khóa ' + common.cohort,
    common?.curriculum && CURRICULA[common.curriculum]].filter(Boolean).join(' · ');

  return <SideInspector title={'Lớp ' + row.name} ariaLabel={'Lớp ' + row.name} subtitle={classLabel}
    className={panel.inspector} focusKey={row.id}
    onClose={onClose} error={error} loading={loading} onRetry={retry}>
    <div className={`${styles.tools} ${drl.segmentedFilters}`}>
      <div className={panel.scope}>
        {compare ? <>
          <button type="button" className={styles.link} onClick={() => showClass(false)}>
            <BackArrow /> Về {scope.size} SV phù hợp
          </button>
          <span>{total} SV · <strong>Chỉ xem</strong></span>
        </> : <>
          <span>{limited ? `${scope.size} SV phù hợp` : `${total} sinh viên`}</span>
          {limited && <button type="button" className={styles.link} onClick={() => showClass(true)}>Xem cả {total} SV</button>}
          {missing && !incomplete && (missing.length
            ? <button type="button" className={styles.link} onClick={() => onChoose(missing, true)}>
              <span aria-hidden="true">+</span> {selected ? 'Chọn thêm' : 'Chọn'} {missing.length} SV
              {stage === 'pending' && ' chưa xác nhận'}
            </button>
            : <span className={panel.complete}>✓ Đã chọn đủ</span>)}
        </>}
      </div>
      {showStatus && round.schedule && <span className={styles.muted}>
        {lockedClass ? 'Lớp đã chốt điểm' : 'Hạn chung · ' + formatVnDateTime(round.schedule.commonSelfDeadline)}
      </span>}
      <SearchBox label="MSSV hoặc họ tên trong lớp"
        placeholder="Tìm MSSV, họ tên trong lớp…"
        maxLength={200} value={query} onChange={setQuery} />
      {showStatus && <SegmentedControl ariaLabel="Xác nhận tự đánh giá" value={stage} onChange={setStage} options={[
        { value: 'all', label: 'Tất cả ' + count },
        { value: 'pending', label: 'Chưa xác nhận ' + pending },
      ]} />}
      {!showStatus && picked && <SegmentedControl ariaLabel="Trạng thái chọn sinh viên" value={stage} onChange={setStage} options={[
        { value: 'all', label: 'Tất cả ' + count },
        { value: 'picked', label: 'Đã chọn ' + selected },
        { value: 'remaining', label: 'Chưa chọn ' + (count - selected) },
      ]} />}
    </div>
    {limits.error && <NoticeBanner tone="warn">
      Chưa tải được hạn tự đánh giá của lớp. <button type="button" className={styles.link} onClick={limits.retry}>Thử lại</button>
    </NoticeBanner>}
    {incomplete && <NoticeBanner tone="warn">
      Dữ liệu lớp đã thay đổi. Hãy kiểm tra lại danh sách trước khi lưu.
      <button type="button" className={styles.link} onClick={retry}>Thử lại</button>
    </NoticeBanner>}
    <div>
      {shown.map(student => <Person readOnly={readOnly} key={student.studentId} client={client} round={round} student={student} roster={roster}
        initial={'ballotId' in student ? deadlines.saved.get(student.ballotId) ?? limits.data?.get(student.ballotId) : undefined}
        onSaved={deadlines.onSaved} common={common} compare={compare} outside={compare && !scope.has(student.studentId)}
        picked={picked} extending={extending} onChoose={onChoose} />)}
      {!shown.length && <div className={styles.nil} role="status">
        {empty}
        {!count && query.trim() && onSearch ? <div className={panel.emptyActions}>
          {limited && !compare && <button type="button" className={styles.link} onClick={() => showClass(true)}>
            Tìm trong cả lớp
          </button>}
          <button type="button" className={styles.link} onClick={() => onSearch(query.trim())}>Tìm toàn trường</button>
        </div> : (query || stage !== 'all') && <button type="button" className={styles.link}
          onClick={() => { setQuery(''); setStage('all'); }}>Xem tất cả</button>}
      </div>}
    </div>
  </SideInspector>;
}
