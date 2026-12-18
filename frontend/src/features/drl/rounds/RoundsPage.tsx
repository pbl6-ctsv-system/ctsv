import {
  Suspense, lazy, useCallback, useEffect, useLayoutEffect, useRef, useState, type FormEvent,
} from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, NoticeBanner, PaginationBar, SideInspector, SplitWorkspace, StatePanel,
  StatusTag, kitStyles as kit,
} from '../../../shared/ui/kit';
import { getAssignments, type ClassScope } from '../api/assignments';
import {
  getDeadline, getRound, isRoundId, listDeadlines, listRounds, listSemesters,
  type DeadlineDetail, type RoundDetail, type RoundItem, type RoundStatus,
} from '../api/rounds';
import { ROUND_STATUS, RoundStatusTag } from '../shared/roundStatus';
import { DrlChunkErrorBoundary } from '../shared/DrlChunkErrorBoundary';
import { displayVietnamTime } from '../shared/roundTime';
import { useDrlRead as useRead } from '../shared/useDrlRead';
import { primary as PRIMARY, scheduleFields, scheduleKeys, secondary as SECONDARY } from './RoundEditorFields';
import { CreateRoundEditor, DeadlineEditor, ScheduleEditor } from './RoundEditors';
import { RoundNav, RouteLink } from './RoundNav';
import styles from './RoundsPage.module.css';

const RosterPage = lazy(() => import('../roster/RosterPage').then(module => ({ default: module.RosterPage })));
const AssignmentsPage = lazy(() =>
  import('../assignments/AssignmentsPage').then(module => ({ default: module.AssignmentsPage })));

const PATH = '/quan-ly/drl/dot';
const PAGE_SIZES = [20, 50, 100];

const DEADLINE_ACTIONS = {
  grantDeadline: 'Cấp hạn',
  updateDeadline: 'Sửa hạn',
  revokeDeadline: 'Hủy hạn',
};

type DeadlineAction = keyof typeof DEADLINE_ACTIONS;
type Editor = { location: string; kind: 'create' | 'schedule' | DeadlineAction };
type Saved = { location: string; message: string };

interface Props {
  client: AuthClient;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
  canManage: boolean;
  onRefreshPermissions: () => void;
}

interface Route {
  roundId?: string;
  ballotId?: string;
  deadlines: boolean;
  page: number;
  size: number;
  ballotPage: number;
  status?: RoundStatus;
  semesterId?: string;
  classRoundId?: string;
  studentId?: string;
}

function pageNumber(value: string | null): number {
  if (!value || !/^[0-9]{1,10}$/.test(value)) {
    return 0;
  }
  const page = Number(value);
  return page <= 2147483647 ? page : 0;
}

function queryId(params: URLSearchParams, name: string): string | undefined {
  const value = params.get(name);
  return isRoundId(value) ? value : undefined;
}

function readRoute(currentUrl: string): Route {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const roundId = queryId(params, 'roundId');
  const deadlines = !!roundId && (params.get('view') === 'han' || params.has('ballotId'));
  const status = params.get('status');
  return {
    roundId, deadlines,
    ballotId: deadlines ? queryId(params, 'ballotId') : undefined,
    page: pageNumber(params.get('page')),
    size: PAGE_SIZES.find(size => String(size) === params.get('size')) ?? 20,
    ballotPage: pageNumber(params.get('ballotPage')),
    status: status === 'DRAFT' || status === 'OPEN' || status === 'PUBLISHED' ? status : undefined,
    semesterId: queryId(params, 'semesterId'),
    classRoundId: queryId(params, 'classRoundId'),
    studentId: queryId(params, 'studentId'),
  };
}

function href(route: Route): string {
  const params = new URLSearchParams();
  if (route.status) params.set('status', route.status);
  if (route.semesterId) params.set('semesterId', route.semesterId);
  if (route.page) params.set('page', String(route.page));
  if (route.size !== 20) params.set('size', String(route.size));
  if (route.roundId) params.set('roundId', route.roundId);
  if (route.deadlines && route.roundId) {
    params.set('view', 'han');
    if (route.ballotPage) params.set('ballotPage', String(route.ballotPage));
    if (route.classRoundId) params.set('classRoundId', route.classRoundId);
    if (route.studentId) params.set('studentId', route.studentId);
    if (route.ballotId) params.set('ballotId', route.ballotId);
  }
  return params.size ? `${PATH}?${params}` : PATH;
}

function semesterLabel(round: RoundItem): string {
  if (round.semesterCode && round.semesterName) {
    return `${round.semesterCode} · ${round.semesterName}`;
  }
  return round.semesterName || round.semesterCode || `Học kỳ ${round.semesterId}`;
}

function formLabel(round: RoundItem): string {
  if (round.formCode && round.formVersion) {
    const version = `${round.formCode} · Phiên bản ${round.formVersion}`;
    return round.formTitle ? `${version} · ${round.formTitle}` : version;
  }
  return `Phiên bản ${round.formVersionId}`;
}

function VietnamTime({ value }: { value: string | null }) {
  return value
    ? <time dateTime={value}>{displayVietnamTime(value)}</time>
    : <span className={styles.secondaryText}>Chưa cấp</span>;
}

function RoundSummary({ round, mayEdit, manage }: { round: RoundDetail; mayEdit: boolean; manage: boolean }) {
  return (
    <div className={styles.inspectorContent}>
      <dl className={styles.facts}>
        <div><dt>Mã đợt</dt><dd translate="no">{round.roundCode}</dd></div>
        <div><dt>Học kỳ</dt><dd>{semesterLabel(round)}</dd></div>
        <div><dt>Biểu mẫu</dt><dd>{formLabel(round)}</dd></div>
      </dl>
      {round.schedule ? (
        <section aria-label="Lịch đánh giá">
          <div className={styles.sectionTitle}>
            <h3>Lịch đánh giá</h3>
            <span>Giờ Việt Nam</span>
          </div>
          <dl className={styles.schedule}>
            {scheduleKeys.map(name => (
              <div key={name}>
                <dt>{scheduleFields[name]}</dt><dd><VietnamTime value={round.schedule?.[name] ?? null} /></dd>
              </div>
            ))}
          </dl>
        </section>
      ) : (
        <p className={styles.secondaryText}>Quyền hiện tại cho phép xem thông tin đợt.</p>
      )}
      {round.status === 'PUBLISHED' && <p className={styles.secondaryText}>Đợt đã công bố nên lịch đánh giá đã khóa.</p>}
      {round.schedule && round.status !== 'PUBLISHED' && !mayEdit &&
        <p className={styles.secondaryText}>{manage ? 'Lịch đánh giá hiện đang khóa chỉnh sửa.' : 'Bạn có quyền xem lịch đánh giá.'}</p>}
    </div>
  );
}

function DeadlineSummary({ deadline, round, mayEdit }: {
  deadline: DeadlineDetail; round?: RoundDetail; mayEdit: boolean;
}) {
  let blocked = 'Không còn thao tác đổi hạn cho phiếu ở thời điểm hiện tại.';
  if (round?.status === 'PUBLISHED') {
    blocked = 'Đợt đã công bố nên hạn tự đánh giá đã khóa.';
  } else if (deadline.classLockedAt) {
    blocked = 'Lớp đã chốt điểm nên hạn tự đánh giá đã khóa.';
  } else if (deadline.selfConfirmed) {
    blocked = 'Sinh viên đã xác nhận tự đánh giá nên hạn đã khóa.';
  }
  const className = deadline.evaluationClassName
    || (deadline.evaluationClassId ? `Lớp ${deadline.evaluationClassId}` : `Lớp–đợt ${deadline.classRoundId}`);
  const studentDisplay = deadline.studentName
    ? (deadline.studentCode ? `${deadline.studentName} (${deadline.studentCode})` : deadline.studentName)
    : (deadline.studentCode || `Sinh viên ${deadline.studentId}`);
  return (
    <div className={styles.inspectorContent}>
      <div className={styles.tagRow}>
        <StatusTag tone={deadline.selfConfirmed ? 'ok' : 'muted'}
          label={deadline.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'} />
        {deadline.extendedSelfDeadline && <StatusTag tone="info" label="Có hạn riêng" />}
      </div>
      <dl className={styles.facts}>
        <div><dt>Sinh viên</dt><dd>{studentDisplay}</dd></div>
        <div><dt>Lớp đánh giá</dt><dd>{className}</dd></div>
      </dl>
      <section aria-label="Mốc hạn tự đánh giá">
        <div className={styles.sectionTitle}><h3>Mốc thời gian</h3><span>Giờ Việt Nam</span></div>
        <dl className={styles.schedule}>
          <div><dt>Hạn hiệu lực</dt><dd><strong><VietnamTime value={deadline.effectiveSelfDeadline} /></strong></dd></div>
          <div><dt>Hạn tự đánh giá chung</dt><dd><VietnamTime value={deadline.commonSelfDeadline} /></dd></div>
          <div><dt>Hạn riêng</dt><dd><VietnamTime value={deadline.extendedSelfDeadline} /></dd></div>
          <div><dt>Hạn chấm cấp lớp</dt><dd><VietnamTime value={deadline.classDeadline} /></dd></div>
        </dl>
      </section>
      {!mayEdit && <p className={styles.secondaryText}>{blocked}</p>}
    </div>
  );
}

function ReadNotice({ name, request }: { name: string; request: ReturnType<typeof useRead> }) {
  const { error, loading, retry } = request;
  if (loading) return <span role="status">Đang tải {name}…</span>;
  if (!error) return null;
  if (error instanceof ApiError && [401, 403, 404].includes(error.status)) {
    return <StatePanel error={error} />;
  }
  return (
    <NoticeBanner tone="err" action={
      <button type="button" className={SECONDARY} onClick={retry}>Tải lại {name}</button>
    }>
      Chưa tải được {name}.
    </NoticeBanner>
  );
}

function DeadlineFilters({ route, classes, navigate }: {
  route: Route; classes?: ClassScope[]; navigate: Props['onNavigate'];
}) {
  const classId = route.classRoundId ?? '';
  const [studentId, setStudentId] = useState(route.studentId ?? '');
  const [issue, setIssue] = useState<'student'>();
  const studentInput = useRef<HTMLInputElement>(null);
  const filtered = route.classRoundId || route.studentId;
  const hasSelectedClass = !classId || classes?.some(row => row.classRoundId === classId);

  useEffect(() => {
    setStudentId(route.studentId ?? '');
  }, [route.studentId]);

  function filter(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const student = studentId.trim();
    if (student && !isRoundId(student)) {
      setIssue('student');
      studentInput.current?.focus();
      return;
    }
    setIssue(undefined);
    navigate(href({ ...route, studentId: student || undefined,
      ballotPage: 0, ballotId: undefined }), true);
  }

  return (
    <form className={styles.filters} onSubmit={filter} aria-label="Lọc phiếu hạn tự đánh giá">
      <label htmlFor="drl-deadline-class">
        Lớp đánh giá
        <select id="drl-deadline-class" name="classRoundId" value={classId} disabled={!classes}
          onChange={event => navigate(href({ ...route, classRoundId: event.currentTarget.value || undefined,
            ballotPage: 0, ballotId: undefined }), true)}>
          <option value="">Tất cả lớp</option>
          {!hasSelectedClass && <option value={classId}>Lớp–đợt #{classId}</option>}
          {classes?.map(row => (
            <option key={row.classRoundId} value={row.classRoundId}>
              {row.name || `Lớp ${row.evaluationClassId}`} ({row.ballotCount} SV)
            </option>
          ))}
        </select>
      </label>
      <label htmlFor="drl-deadline-student">
        ID sinh viên
        <input id="drl-deadline-student" ref={studentInput} inputMode="numeric" name="studentId" maxLength={19}
          autoComplete="off" value={studentId} placeholder="Nhập ID sinh viên"
          aria-invalid={issue === 'student' || undefined}
          aria-describedby={issue === 'student' ? 'drl-deadline-filter-error' : undefined}
          onChange={event => { setStudentId(event.currentTarget.value); setIssue(undefined); }} />
      </label>
      <button type="submit" className={SECONDARY}>Lọc phiếu</button>
      {filtered && (
        <RouteLink to={href({ ...route, classRoundId: undefined, studentId: undefined, ballotPage: 0, ballotId: undefined })}
          navigate={navigate} replace className={`${SECONDARY} ${styles.buttonLink}`}>Xóa bộ lọc</RouteLink>
      )}
      {issue && <p id="drl-deadline-filter-error" className={styles.filterError} role="alert">
        Nhập ID sinh viên là số nguyên dương hợp lệ.
      </p>}
    </form>
  );
}

function RoundTable({ items, route, quickId, navigate, preview }: {
  items: RoundItem[]; route: Route; quickId?: string; navigate: Props['onNavigate']; preview: (id: string) => void;
}) {
  return (
    <DataTable ariaLabel="Danh sách đợt đánh giá">
      <thead>
        <tr><th scope="col">Tên đợt</th><th scope="col">Mã đợt</th>
          <th scope="col">Học kỳ</th><th scope="col">Trạng thái</th><th scope="col">Thao tác</th></tr>
      </thead>
      <tbody>
        {items.map(item => {
          const highlighted = item.roundId === route.roundId || item.roundId === quickId;
          return (
            <tr key={item.roundId} className={highlighted ? kit.tableRowSelected : undefined}>
              <td data-label="Tên đợt">
                <RouteLink to={href({ ...route, roundId: item.roundId })} navigate={navigate}
                  selected={item.roundId === route.roundId} className={kit.rowTriggerBtn}>{item.title}</RouteLink>
              </td>
              <td data-label="Mã đợt"><span translate="no">{item.roundCode}</span></td>
              <td data-label="Học kỳ">{semesterLabel(item)}</td>
              <td data-label="Trạng thái"><RoundStatusTag status={item.status} /></td>
              <td data-label="Thao tác">
                <button type="button" className={kit.rowTriggerBtn} onClick={() => preview(item.roundId)}
                  aria-label={`Xem nhanh ${item.title}`}>Xem nhanh</button>
              </td>
            </tr>
          );
        })}
      </tbody>
    </DataTable>
  );
}

function DeadlineTable({ items, route, navigate }: {
  items: DeadlineDetail[]; route: Route; navigate: Props['onNavigate'];
}) {
  return (
    <DataTable ariaLabel="Danh sách hạn tự đánh giá">
      <thead>
        <tr>
          <th scope="col">Sinh viên</th>
          <th scope="col">Lớp đánh giá</th>
          <th scope="col">Hạn hiệu lực (giờ Việt Nam)</th>
          <th scope="col">Xác nhận tự đánh giá</th>
        </tr>
      </thead>
      <tbody>
        {items.map(item => {
          const selected = item.ballotId === route.ballotId;
          const classroom = item.evaluationClassName
            || (item.evaluationClassId ? `Lớp ${item.evaluationClassId}` : '—');
          return (
            <tr key={item.ballotId} className={selected ? kit.tableRowSelected : undefined}>
              <td data-label="Sinh viên">
                <div className={styles.student}>
                  <RouteLink to={href({ ...route, ballotId: item.ballotId })} navigate={navigate}
                    selected={selected} className={kit.rowTriggerBtn}>
                    {item.studentName || `Sinh viên ${item.studentId}`}
                  </RouteLink>
                  {item.studentCode && <span translate="no">{item.studentCode}</span>}
                </div>
              </td>
              <td data-label="Lớp đánh giá">{classroom}</td>
              <td data-label="Hạn hiệu lực">
                <div className={styles.deadlineCell}>
                  <VietnamTime value={item.effectiveSelfDeadline} />
                  {item.extendedSelfDeadline && <StatusTag tone="info" label="Hạn riêng" />}
                </div>
              </td>
              <td data-label="Xác nhận tự đánh giá">
                <StatusTag tone={item.selfConfirmed ? 'ok' : 'muted'}
                  label={item.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'} />
              </td>
            </tr>
          );
        })}
      </tbody>
    </DataTable>
  );
}

function SaveFeedback({ message, loading, failed, onRetry }: {
  message: string; loading: boolean; failed: boolean; onRetry: () => void;
}) {
  if (failed) {
    return (
      <NoticeBanner tone="warn" action={<button type="button" className={SECONDARY} onClick={onRetry}>Tải lại</button>}>
        {message} Chưa tải được dữ liệu mới.
      </NoticeBanner>
    );
  }
  return <NoticeBanner tone={loading ? 'info' : 'ok'}>{message}{loading ? ' Đang tải dữ liệu mới…' : ''}</NoticeBanner>;
}

const subViewFallback = (
  <SplitWorkspace wide="full">
    <StatePanel loading />
  </SplitWorkspace>
);

export function RoundsPage(props: Props) {
  const route = readRoute(props.currentUrl);
  const params = new URL(props.currentUrl, window.location.origin).searchParams;
  const assignments = params.get('view') === 'phan-cong';
  if (!assignments && params.get('view') !== 'danh-sach-xet') return <RoundsWorkspace {...props} />;
  const back = href({ ...route, deadlines: false, ballotId: undefined });
  const listHref = href({ ...route, deadlines: false, roundId: undefined, ballotId: undefined });
  if (!props.canManage || !route.roundId) {
    return (
      <SplitWorkspace>
        <RouteLink to={listHref} navigate={props.onNavigate} className={styles.backLink}>
          <Icon name="chevron-left" size={16} /> Danh sách đợt
        </RouteLink>
        <NoticeBanner tone="warn" title={props.canManage ? 'Đợt không hợp lệ' : 'Không đủ quyền truy cập'}>
          {props.canManage ? 'Chọn lại đợt cần xem.' : assignments
            ? 'Tài khoản chưa có quyền phân công.' : 'Tài khoản chưa có quyền quản lý danh sách xét.'}
        </NoticeBanner>
      </SplitWorkspace>
    );
  }
  if (assignments) {
    return (
      <DrlChunkErrorBoundary resetKey={props.currentUrl}>
        <Suspense fallback={subViewFallback}>
          <AssignmentsPage key={route.roundId} client={props.client} roundId={route.roundId}
            back={back} listHref={listHref} onNavigate={props.onNavigate}
            onRefreshPermissions={props.onRefreshPermissions}
            page={route.page} size={route.size} status={route.status} semesterId={route.semesterId} />
        </Suspense>
      </DrlChunkErrorBoundary>
    );
  }
  return (
    <DrlChunkErrorBoundary resetKey={props.currentUrl}>
      <Suspense fallback={subViewFallback}>
        <RosterPage key={route.roundId} client={props.client} roundId={route.roundId}
          currentUrl={props.currentUrl} onNavigate={props.onNavigate} back={back} listHref={listHref} />
      </Suspense>
    </DrlChunkErrorBoundary>
  );
}

function RoundsWorkspace({ client, currentUrl, onNavigate, canManage }: Props) {
  const route = readRoute(currentUrl);
  const { roundId, ballotId, deadlines, page, size, status, semesterId, ballotPage, classRoundId, studentId } = route;
  const [preview, setPreview] = useState<string>();
  const quickId = !roundId && !deadlines ? preview : undefined;
  const detailId = roundId ?? quickId;
  const [editor, setEditor] = useState<Editor>();
  const [saved, setSaved] = useState<Saved>();
  const [pendingLocation, setPendingLocation] = useState<{ from: string; to: string }>();
  const [refresh, setRefresh] = useState(0);
  const activeLocation = useRef(currentUrl);
  const previousView = useRef(`${roundId ?? ''}:${deadlines}`);
  const focusAfterEditor = useRef<{ location: string; target: 'create' | 'detail' }>(null);
  const createButton = useRef<HTMLButtonElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const inspectorBody = useRef<HTMLDivElement>(null);
  const reload = () => setRefresh(generation => generation + 1);
  const mode = canManage && editor?.location === currentUrl ? editor.kind : undefined;

  useLayoutEffect(() => {
    activeLocation.current = currentUrl;
    const focus = focusAfterEditor.current;
    if (!mode && focus?.location === currentUrl) {
      focusAfterEditor.current = null;
      const target = focus.target === 'create' ? createButton.current : inspectorBody.current;
      (target ?? heading.current)?.focus();
      return;
    }
    const nextView = `${roundId ?? ''}:${deadlines}`;
    if (!mode && previousView.current !== nextView) {
      previousView.current = nextView;
      heading.current?.focus();
    }
  }, [currentUrl, mode, roundId, deadlines]);

  useEffect(() => {
    setEditor(undefined);
    setPreview(undefined);
  }, [currentUrl]);
  useEffect(() => {
    if (pendingLocation?.from === currentUrl) {
      // Navigate after unmounting the successful form and releasing its dirty guard.
      onNavigate(pendingLocation.to);
    }
    if (pendingLocation) {
      setPendingLocation(undefined);
    }
  }, [currentUrl, onNavigate, pendingLocation]);
  useEffect(() => {
    const previous = document.title;
    document.title = deadlines ? 'Hạn tự đánh giá · Điểm rèn luyện' : 'Đợt đánh giá ĐRL';
    return () => { document.title = previous; };
  }, [deadlines]);

  const roundList = useRead(useCallback(
    signal => listRounds(client, page, size, { status, semesterId }, signal),
    [client, page, size, status, semesterId]), !deadlines, refresh);
  const semesterList = useRead(useCallback(
    signal => listSemesters(client, '', 0, signal), [client]), !deadlines && !roundId && canManage);
  const selectedRound = useRead(useCallback(signal => getRound(client, detailId ?? '', signal),
    [client, detailId]), !!detailId && (!deadlines || canManage), refresh);
  const deadlineList = useRead(useCallback(
    signal => listDeadlines(client, roundId ?? '', ballotPage, signal, { classRoundId, studentId }),
    [client, roundId, ballotPage, classRoundId, studentId]), deadlines && canManage, refresh);
  const deadlineClasses = useRead(useCallback(
    signal => getAssignments(client, roundId ?? '', signal),
    [client, roundId]), deadlines && canManage, refresh);
  const selectedDeadline = useRead(useCallback(signal => getDeadline(client, roundId ?? '', ballotId ?? '', signal),
    [client, roundId, ballotId]), !!ballotId && canManage, refresh);

  function openEditor(kind: Editor['kind']) {
    setSaved(undefined);
    setEditor({ location: currentUrl, kind });
  }

  function editSaved(message: string) {
    if (activeLocation.current !== currentUrl) {
      return;
    }
    cancelEditor('detail');
    setSaved({ location: currentUrl, message });
    reload();
  }

  function cancelEditor(target: 'create' | 'detail') {
    focusAfterEditor.current = { location: currentUrl, target };
    setEditor(undefined);
  }

  if (mode === 'create') {
    return (
      <SplitWorkspace>
        <CreateRoundEditor client={client} onCancel={() => cancelEditor('create')} onSaved={id => {
          if (activeLocation.current !== currentUrl) {
            return;
          }
          const to = href({ ...route, roundId: id, ballotId: undefined, deadlines: false,
            page: 0, status: undefined, semesterId: undefined });
          focusAfterEditor.current = { location: to, target: 'detail' };
          setSaved({ location: to, message: 'Đã tạo đợt đánh giá.' });
          setEditor(undefined);
          setPendingLocation({ from: currentUrl, to });
          reload();
        }} />
      </SplitWorkspace>
    );
  }

  const round = selectedRound.data;
  const deadline = selectedDeadline.data;
  const list = deadlines ? deadlineList : roundList;
  const detail = deadlines ? selectedDeadline : selectedRound;
  const displaySave = saved?.location === currentUrl;
  const selectedStudent = deadlineList.data?.items.find(item => item.ballotId === ballotId);
  const scheduleEditable = canManage && !!round?.etag && round.data.allowedActions.includes('update');
  const actions = canManage && deadline?.etag
    ? (Object.keys(DEADLINE_ACTIONS) as DeadlineAction[]).filter(action => deadline.data.allowedActions.includes(action)) : [];
  const editingDeadline = mode && mode !== 'schedule' ? mode : undefined;
  const inspectorOpen = deadlines ? canManage && !!ballotId : !!quickId;
  const closeInspector = () => {
    if (deadlines) onNavigate(href({ ...route, ballotId: undefined }));
    else setPreview(undefined);
  };
  const backToRounds = href({ ...route, deadlines: false, ballotId: undefined });
  const listHref = href({ ...route, deadlines: false, roundId: undefined, ballotId: undefined });
  const feedback = displaySave ? (
    <SaveFeedback message={saved.message} loading={list.loading || detail.loading}
      failed={!!list.error || !!detail.error} onRetry={reload} />
  ) : null;
  const semesterOptions = semesterList.data?.items ?? [];

  // Keep the round list accessible while a new detail request is pending.
  if (roundId && !deadlines && (!detail.loading || displaySave)) {
    return (
      <SplitWorkspace wide>
        <section className={styles.workspace} aria-label="Chi tiết đợt đánh giá">
          <header className={styles.header}>
            <div>
              <RouteLink to={listHref} navigate={onNavigate} className={styles.backLink}>
                <Icon name="chevron-left" size={16} /> Danh sách đợt
              </RouteLink>
              <div className={styles.roundContext}>
                <h1 ref={heading} tabIndex={-1}>
                  {round ? <RouteLink to={backToRounds} navigate={onNavigate} className={styles.permalink}>
                    {round.data.title}
                  </RouteLink> : 'Chi tiết đợt đánh giá'}
                </h1>
                {round && <RoundStatusTag status={round.data.status} />}
              </div>
            </div>
            {scheduleEditable && !mode &&
              <button type="button" className={SECONDARY} onClick={() => openEditor('schedule')}>Chỉnh lịch</button>}
          </header>
          {round && canManage && <RoundNav active="setup" back={backToRounds} onNavigate={onNavigate} />}
          {feedback}
          {!displaySave && <StatePanel error={detail.error} onRetry={detail.retry} />}
          <div className={styles.setupBody} ref={inspectorBody} tabIndex={-1}>
            {round && (mode === 'schedule' && scheduleEditable
              ? <ScheduleEditor key={roundId} client={client} snapshot={round} onReadback={roundList.retry}
                  onCancel={() => { cancelEditor('detail'); selectedRound.retry(); }}
                  onSaved={() => editSaved('Đã lưu lịch đánh giá.')} />
              : <RoundSummary round={round.data} mayEdit={scheduleEditable} manage={canManage} />)}
          </div>
          {round && canManage && !mode && round.data.status === 'DRAFT' &&
            <div className={styles.continueRow}>
              <RouteLink to={backToRounds + '&view=danh-sach-xet&chon=1'} navigate={onNavigate}
                className={`${PRIMARY} ${styles.buttonLink}`}>
                Chọn sinh viên <Icon name="arrow" size={16} />
              </RouteLink>
            </div>}
        </section>
      </SplitWorkspace>
    );
  }
  const deadlineTitle = deadline?.data.studentName || selectedStudent?.studentName || 'Chi tiết hạn tự đánh giá';
  const deadlineSubtitle = deadline?.data.studentCode || selectedStudent?.studentCode || undefined;
  return (
    <SplitWorkspace wide="full" inspectorOpen={inspectorOpen} inspector={
      <SideInspector
        ariaLabel={deadlines ? 'Chi tiết hạn tự đánh giá' : 'Xem nhanh đợt đánh giá'}
        focusKey={deadlines ? ballotId : quickId}
        title={deadlines ? deadlineTitle : round?.data.title ?? 'Chi tiết đợt đánh giá'}
        subtitle={deadlines ? deadlineSubtitle : undefined}
        statusBadge={!deadlines && round ? <RoundStatusTag status={round.data.status} /> : undefined}
        onClose={closeInspector}
        footer={!mode && !detail.loading && !detail.error && (deadlines
          ? actions.length > 0 && (
            <div className={styles.actionRow}>
              {actions.map(action => (
                <button key={action} type="button" className={action === 'revokeDeadline' ? SECONDARY : PRIMARY}
                  onClick={() => openEditor(action)}>{DEADLINE_ACTIONS[action]}</button>
              ))}
            </div>
          )
          : round && quickId && (
            <RouteLink to={href({ ...route, roundId: quickId })} navigate={onNavigate}
              className={`${PRIMARY} ${styles.buttonLink}`}>
              Xem chi tiết đợt
            </RouteLink>
          ))}
      >
        <div className={styles.detailBody} ref={inspectorBody} tabIndex={-1} role="group" aria-label="Nội dung chi tiết">
          {feedback}
          <StatePanel loading={detail.loading} error={detail.error} onRetry={detail.retry} />
          {!deadlines && round && <RoundSummary round={round.data} mayEdit={scheduleEditable} manage={canManage} />}
          {deadlines && deadline && (editingDeadline && actions.includes(editingDeadline)
            ? <DeadlineEditor key={ballotId} client={client} snapshot={deadline} mode={editingDeadline}
                onReadback={deadlineList.retry}
                onCancel={() => { cancelEditor('detail'); selectedDeadline.retry(); }}
                onSaved={() => editSaved('Đã lưu thay đổi hạn tự đánh giá.')} />
            : <DeadlineSummary deadline={deadline.data} round={round?.data} mayEdit={actions.length > 0} />)}
        </div>
      </SideInspector>
    }>
      <div className={styles.workspace}>
        <header className={styles.header}>
          <div>
            {deadlines && (
              <RouteLink to={listHref} navigate={onNavigate} className={styles.backLink}>
                <Icon name="chevron-left" size={16} /> Danh sách đợt
              </RouteLink>
            )}
            <h1 ref={heading} tabIndex={-1}>{deadlines ? 'Hạn tự đánh giá' : 'Đợt đánh giá ĐRL'}</h1>
            {deadlines && round && (
              <div className={styles.roundContext}>
                <span translate="no">{round.data.roundCode}</span>
                <span>{round.data.title}</span>
                <RoundStatusTag status={round.data.status} />
              </div>
            )}
          </div>
          {!deadlines && canManage && roundList.data?.allowedActions.includes('create') && (
            <button type="button" className={PRIMARY} ref={createButton} onClick={() => openEditor('create')}>
              <Icon name="plus" size={16} /> Tạo đợt
            </button>
          )}
        </header>
        {deadlines && canManage && round && <RoundNav active="deadlines" back={backToRounds} onNavigate={onNavigate} />}
        {!deadlines && roundId && <StatePanel loading={detail.loading} />}
        {!inspectorOpen && feedback}
        {deadlines && !canManage ? (
          <NoticeBanner tone="warn" title="Không đủ quyền truy cập">Tài khoản chưa có quyền quản lý hạn tự đánh giá.</NoticeBanner>
        ) : deadlines ? (
          <>
            <ReadNotice name="thông tin đợt" request={selectedRound} />
            <ReadNotice name="lớp" request={deadlineClasses} />
            <DeadlineFilters key={roundId} route={route}
              classes={deadlineClasses.data?.data.classScopes} navigate={onNavigate} />
            <StatePanel loading={deadlineList.loading} error={deadlineList.error} onRetry={deadlineList.retry}
              empty={deadlineList.data?.items.length === 0}
              emptyTitle={classRoundId || studentId ? 'Không tìm thấy phiếu' : 'Chưa có phiếu trong đợt'}
              emptyAction={ballotPage ? (
                <RouteLink to={href({ ...route, ballotPage: 0, ballotId: undefined })}
                  navigate={onNavigate} className={`${SECONDARY} ${styles.buttonLink}`}>Về trang đầu</RouteLink>
              ) : (classRoundId || studentId) ? (
                <RouteLink to={href({ ...route, classRoundId: undefined, studentId: undefined, ballotPage: 0, ballotId: undefined })}
                  navigate={onNavigate} replace className={`${SECONDARY} ${styles.buttonLink}`}>Xóa bộ lọc</RouteLink>
              ) : undefined} />
            {deadlineList.data && deadlineList.data.items.length > 0 && (
              <div className={styles.tableArea}>
                <DeadlineTable items={deadlineList.data.items} route={route} navigate={onNavigate} />
                <PaginationBar page={deadlineList.data.page}
                  onPageChange={n => onNavigate(href({ ...route, ballotPage: n, ballotId: undefined }))} />
              </div>
            )}
          </>
        ) : (
          <>
            <ReadNotice name="học kỳ" request={semesterList} />
            <div className={styles.filters}>
              <label className={styles.statusFilter} htmlFor="drl-round-status">
                <span>Trạng thái</span>
                <select id="drl-round-status" value={status ?? ''}
                  onChange={event => onNavigate(href({ ...route, page: 0, roundId: undefined,
                    status: (event.currentTarget.value || undefined) as RoundStatus | undefined }), true)}>
                  <option value="">Tất cả trạng thái</option>
                  {(Object.keys(ROUND_STATUS) as RoundStatus[]).map(key => (
                    <option key={key} value={key}>{ROUND_STATUS[key].label}</option>
                  ))}
                </select>
              </label>
              {canManage && (semesterOptions.length > 0 || semesterId) && (
                <label className={styles.statusFilter} htmlFor="drl-round-semester">
                  <span>Học kỳ</span>
                  <select id="drl-round-semester" value={semesterId ?? ''}
                    onChange={event => onNavigate(href({ ...route, page: 0, roundId: undefined,
                      semesterId: event.currentTarget.value || undefined }), true)}>
                    <option value="">Tất cả học kỳ</option>
                    {semesterId && !semesterOptions.some(item => item.semesterId === semesterId) && (
                      <option value={semesterId}>Học kỳ #{semesterId}</option>
                    )}
                    {semesterOptions.map(item => (
                      <option key={item.semesterId} value={item.semesterId}>
                        {item.semesterName ? `${item.semesterCode} · ${item.semesterName}` : item.semesterCode}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              {(status || semesterId) && (
                <RouteLink to={href({ ...route, status: undefined, semesterId: undefined, page: 0, roundId: undefined })}
                  navigate={onNavigate} replace className={`${SECONDARY} ${styles.buttonLink}`}>Xóa bộ lọc</RouteLink>
              )}
            </div>
            <StatePanel loading={roundList.loading} error={roundList.error} onRetry={roundList.retry}
              empty={roundList.data?.items.length === 0}
              emptyTitle={status || semesterId ? 'Không tìm thấy đợt' : 'Chưa có đợt đánh giá'}
              emptyAction={page && !status && !semesterId ? (
                <RouteLink to={href({ ...route, page: 0, roundId: undefined })}
                  navigate={onNavigate} className={`${SECONDARY} ${styles.buttonLink}`}>Về trang đầu</RouteLink>
              ) : (status || semesterId) ? (
                <RouteLink to={href({ ...route, status: undefined, semesterId: undefined, page: 0, roundId: undefined })}
                  navigate={onNavigate} replace className={`${SECONDARY} ${styles.buttonLink}`}>Xóa bộ lọc</RouteLink>
              ) : undefined} />
            {roundList.data && roundList.data.items.length > 0 && (
              <div className={styles.tableArea}>
                <RoundTable items={roundList.data.items} route={route} quickId={quickId}
                  navigate={onNavigate} preview={setPreview} />
                <PaginationBar page={roundList.data.page} pageSizeOptions={PAGE_SIZES}
                  onPageChange={n => onNavigate(href({ ...route, page: n, roundId: undefined }))}
                  onPageSizeChange={n => onNavigate(href({ ...route, page: 0, size: n, roundId: undefined }))} />
              </div>
            )}
          </>
        )}
      </div>
    </SplitWorkspace>
  );
}
