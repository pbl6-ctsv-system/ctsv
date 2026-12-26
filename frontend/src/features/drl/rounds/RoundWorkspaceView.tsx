import { BackArrow } from '../shared/BackArrow';
import type { Progress } from '../api/results';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { flushSync } from 'react-dom';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { EditorialTabs, ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  getAssignmentOverview, openRound, type AssignmentClassroom, type AssignmentFaculty,
  type TaggedAssignmentOverview,
} from '../api/assignments';
import { getRound, type TaggedRound, type RoundDetail } from '../api/rounds';
import type { RosterReceipt } from '../api/roster';
import { countAssignmentIssues, replaceScope } from '../assignments/assignmentView';
import { AssignmentsTab } from '../assignments/AssignmentsTab';
import { OpenRoundDialog } from '../assignments/OpenRoundDialog';
import { RosterTab } from '../roster/RosterTab';
import { rosterSavedMessage } from '../roster/draftReview';
import { assignmentErrorMessage } from '../shared/assignmentErrors';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { WorkspaceHeader } from './WorkspaceHeader';
import { OpeningIssuesDialog } from './OpeningIssuesDialog';
import { useWorkspaceNavigation } from './useWorkspaceNavigation';
import { normalizeNetworkError } from '../shared/useDrlRead';
import { SchedulePanel } from './SchedulePanel';
import { semesterLabel } from '../shared/semester';
import { ReviewTab } from './ReviewTab';
import { ProgressPanel } from '../results/ProgressPanel';
import { RoundProgress } from '../progress/RoundProgress';
import { PublicationAction, Conditions, usePublication } from './Publication';
import type { Stage } from '../progress/progressView';
import { ScoreLookup } from './ScoreLookup';
import type { WorkspaceTab } from './RoundsPage';
import { afterRosterSave, canConfirmOpening, openingIssues, workspaceLabels, canViewAssignments, workspaceTabs, type DirtyTabs, type OpeningIssue } from './roundWorkflow';
import styles from './RoundsPage.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
  defaultTab?: boolean;
  tab: WorkspaceTab;
  canManage: boolean;
  canReview?: boolean;
  canAdjust?: boolean;
  canReadRound?: boolean;
  canApprove?: boolean;
  basePath: string;
  buildRoundUrl: (roundId: string, tab?: WorkspaceTab) => string;
  initialNotice?: string;
  onConsumeInitialNotice: () => void;
  onNavigate: (path: string, replace?: boolean) => void;
  onRefreshAuthz?: () => void;
  onDeleted: (round: RoundDetail) => void;
  checkOnEntry: boolean;
  editOnEntry: boolean;
}

const cleanTabs: DirtyTabs = { lich: false, 'danh-sach-xet': false, 'phan-cong': false, 'ban-giao': false, 'dieu-chinh': false, 'cong-bo': false };
const id = 'drl-round-workspace';
type Notice = { tone: 'warn' | 'ok' | 'err'; text: string };

export function RoundWorkspaceView({
  client, roundId, defaultTab, tab: requestedTab, canManage, canReview = false, canAdjust = false, canReadRound = false, canApprove = false, basePath, buildRoundUrl, initialNotice, onConsumeInitialNotice,
  onNavigate, onRefreshAuthz, onDeleted, checkOnEntry, editOnEntry,
}: Props) {
  const [tagged, setTagged] = useState<TaggedRound>();
  const [readError, setReadError] = useState<Error>();
  const [notice, setNotice] = useState<Notice | undefined>(initialNotice ? { tone: 'ok', text: initialNotice } : undefined);
  const [assignments, setAssignments] = useState<TaggedAssignmentOverview>();
  const [assignmentError, setAssignmentError] = useState<Error>();
  const [assignmentLoading, setAssignmentLoading] = useState(false);
  const [rosterRevision, setRosterRevision] = useState(0);
  const [beginEdit, setBeginEdit] = useState(editOnEntry ? 1 : 0);
  const [focusIssues, setFocusIssues] = useState(0);
  const [assignmentClass, setAssignmentClass] = useState<string>();
  const clearAssignmentClass = useCallback(() => setAssignmentClass(undefined), []);
  const [reviewTarget, setReviewTarget] = useState<{target:string; rows:Progress[]}>();
  const [dirty, setDirty] = useState<DirtyTabs>(cleanTabs);
  const [internalMove, setInternalMove] = useState(false);
  const [exit, setExit] = useState(false);
  const [busy, setBusy] = useState(false);
  const [inspection, setInspection] = useState(false);
  const [overlay, setOverlay] = useState(() => window.matchMedia('(max-width: 1439px)').matches);
  const [checking, setChecking] = useState(checkOnEntry);
  const [problems, setProblems] = useState<OpeningIssue[]>([]);
  const [confirmation, setConfirmation] = useState<TaggedAssignmentOverview>();
  const [opening, setOpening] = useState(false);
  const [scopeChanged, setScopeChanged] = useState(false);
  const read = useRef<AbortController | null>(null);
  const overviewRead = useRef<AbortController | null>(null);
  const alive = useRef(true);
  const initialCheck = useRef(checkOnEntry);
  const writing = useRef(false);
  const detail = tagged?.detail;
  const rights = { canManage, canReview, canAdjust, canReadRound, canApprove };
  const available = workspaceTabs(detail?.status ?? 'OPEN', rights);
  const archived = detail?.status === 'PUBLISHED';
  const tab = (defaultTab && (archived || canApprove || (canReadRound && !canManage))) || !available.includes(requestedTab)
    ? available[0] : requestedTab;
  const publication = usePublication(client, roundId, canApprove && detail?.status === 'OPEN', tab === 'cong-bo');
  const accessError = publication.error && 'status' in publication.error &&
    [403, 404].includes(Number(publication.error.status)) ? publication.error : undefined;
  useEffect(() => {
    if (accessError) onRefreshAuthz?.();
  }, [accessError, onRefreshAuthz]);
  const [jump, setJump] = useState<{stage: Stage}>();
  const [scoreClass, setScoreClass] = useState<{id: string}>();
  useEffect(() => {
    if (tab !== 'ban-giao' || !(canReview || canApprove)) setReviewTarget(undefined);
  }, [tab, canReview, canApprove]);
  const denied = readError && 'status' in readError && [403, 404].includes(Number(readError.status));
  const navigation = useWorkspaceNavigation(tab, !!detail && !denied && !accessError);
  const anyDirty = Object.values(dirty).some(Boolean);
  const deputy = canReadRound && canApprove && !canManage;
  const canViewSaved = canViewAssignments(rights);
  const readonly = !canManage || detail?.status === 'PUBLISHED';
  const overview = assignments?.detail;
  const missing = overview ? countAssignmentIssues(overview) : detail?.scope?.missingCount ?? 0;
  const count = overview?.ballotCount ?? detail?.scope?.studentCount ?? detail?.totals?.studentCount;
  const blocked = busy || opening || checking;
  useDirtyGuard(!internalMove && (anyDirty || busy || opening));
  useDocumentTitle(detail ? `${detail.title} · Điểm rèn luyện` : 'Đợt đánh giá · Điểm rèn luyện');

  const scheduleDirty = useCallback((value: boolean) => setDirty(s => s.lich === value ? s : { ...s, lich: value }), []);
  const selectionDirty = useCallback((value: boolean) => setDirty(s => s['danh-sach-xet'] === value ? s : { ...s, 'danh-sach-xet': value }), []);
  const assignmentDirty = useCallback((value: boolean) => setDirty(s => s['phan-cong'] === value ? s : { ...s, 'phan-cong': value }), []);

  function navigate(url: string) {
    // The shared guard covers leaving this round (including Back). A tab switch keeps edits mounted.
    if (anyDirty || busy || writing.current) flushSync(() => setInternalMove(true));
    onNavigate(url, true);
    setInternalMove(false);
  }
  function go(next: WorkspaceTab) {
    if (next !== tab) navigation.remember();
    navigate(buildRoundUrl(roundId, next));
  }
  function resolveIssue(issue: OpeningIssue) {
    setProblems([]);
    if (issue.tab === 'phan-cong' && !dirty['phan-cong']) setFocusIssues(n => n + 1);
    if (issue.tab === 'danh-sach-xet' && !count && !dirty['danh-sach-xet']) setBeginEdit(n => n + 1);
    // Keep a server expiry warning when the workstation clock is behind.
    const shownInSettings = issue.tab === 'lich' && (dirty.lich ||
      (detail?.schedule && Date.parse(detail.schedule.commonSelfDeadline) <= Date.now()));
    setNotice(shownInSettings ? undefined : { tone: 'warn', text: issue.message });
    navigation.resetPosition(issue.tab);
    go(issue.tab);
    if (issue.tab === 'lich' && !dirty.lich) {
      requestAnimationFrame(() => navigation.workspace.current
        ?.querySelector<HTMLInputElement>('[role="tabpanel"]:not([hidden]) input[name="schedule.commonSelfDeadline"]')?.focus());
    }
  }

  const rosterQuery = useRef('');
  const previousStatus = useRef<string | undefined>(undefined);
  const reload = useCallback(async () => {
    read.current?.abort();
    setScopeChanged(false);
    const request = new AbortController();
    read.current = request;
    setReadError(undefined);
    try {
      const result = await getRound(client, roundId, request.signal);
      if (!request.signal.aborted) {
        if (result.detail.status === 'PUBLISHED' && previousStatus.current === 'OPEN') {
          clearOverview();
          setDirty(cleanTabs);
          if (!canApprove) setNotice({tone:'ok',text:'Đợt đánh giá đã được công bố. Bạn có thể tiếp tục tra cứu kết quả.'});
        }
        previousStatus.current = result.detail.status;
        setTagged(result);
        return result;
      }
    } catch (error) {
      if (!request.signal.aborted) {
        setReadError(normalizeNetworkError(error));
        setChecking(false);
      }
    }
  }, [client, roundId, canApprove]);

  useEffect(() => {
    alive.current = true;
    let disposed = false;
    const media = window.matchMedia('(max-width: 1439px)');
    const resize = () => setOverlay(media.matches);
    media.addEventListener('change', resize);
    // Skip a mount discarded by React before sending the first detail request.
    queueMicrotask(() => { if (!disposed) void reload(); });
    return () => {
      disposed = true;
      alive.current = false;
      media.removeEventListener('change', resize);
      read.current?.abort();
      overviewRead.current?.abort();
    };
  }, [reload]);
  useEffect(() => { if (initialNotice) onConsumeInitialNotice(); }, [initialNotice, onConsumeInitialNotice]);
  // Missing-position counts are part of the detail ETag. Refresh once on return, not after every edit.
  useEffect(() => {
    if (tab === 'lich' && scopeChanged) void reload();
  }, [tab, scopeChanged, reload]);
  useLayoutEffect(() => {
    if (detail && tab !== requestedTab) onNavigate(buildRoundUrl(roundId, tab), true);
  }, [tab, requestedTab, detail, onNavigate, buildRoundUrl, roundId]);

  const loadOverview = useCallback(async () => {
    overviewRead.current?.abort();
    const request = new AbortController();
    overviewRead.current = request;
    setAssignmentError(undefined);
    setAssignmentLoading(true);
    try {
      const result = await getAssignmentOverview(client, roundId, request.signal);
      if (request.signal.aborted) return;
      setAssignments(result);
      if (result.detail.status === 'PUBLISHED' && detail?.status !== 'PUBLISHED') {
        setAssignmentClass(undefined);
        void reload();
      }
      return result;
    } catch (error) {
      if (!request.signal.aborted) {
        setAssignmentError(normalizeNetworkError(error));
        setAssignments(undefined);
      }
    } finally {
      if (!request.signal.aborted) setAssignmentLoading(false);
    }
  }, [client, roundId, detail?.status, reload]);

  useEffect(() => {
    if (!detail || !canViewSaved || checking || initialCheck.current || tab !== 'phan-cong'
      || count === 0 || assignments || assignmentLoading || assignmentError) return;
    void loadOverview();
  }, [detail, canViewSaved, checking, tab, count, assignments, assignmentLoading, assignmentError, loadOverview]);

  function clearOverview() {
    overviewRead.current?.abort();
    setAssignmentLoading(false);
    setAssignments(undefined);
    setAssignmentError(undefined);
  }

  function denyWorkspace(error: Error) {
    read.current?.abort();
    setTagged(undefined);
    clearOverview();
    setDirty(cleanTabs);
    setChecking(false);
    setBusy(false);
    setConfirmation(undefined);
    setProblems([]);
    setReadError(error);
    onRefreshAuthz?.();
  }

  async function reloadRosterRound() {
    if (busy || writing.current) return;
    // This action explicitly leaves the pending selection. Never offer it as a new write on read failure.
    selectionDirty(false);
    if (!dirty['phan-cong']) clearOverview();
    setRosterRevision(n => n + 1);
    setNotice(undefined);
    setBusy(true);
    try {
      const result = await reload();
      if (!result || !alive.current) return;
      setNotice({ tone: 'ok', text: 'Đã tải lại thông tin đợt.' });
      if (result.detail.status !== detail?.status) onRefreshAuthz?.();
    } finally {
      if (alive.current) setBusy(false);
    }
  }

  async function check() {
    if (!detail || detail.status !== 'DRAFT' || !canManage || busy || writing.current) return;
    setNotice(undefined);
    if (anyDirty || count === 0) {
      const expired = !!detail.schedule && Date.parse(detail.schedule.commonSelfDeadline) <= Date.now();
      setChecking(false);
      setProblems(openingIssues(dirty, count ?? 1, expired, missing));
      return;
    }
    setChecking(true);
    const current = await loadOverview();
    if (!alive.current) return;
    setChecking(false);
    if (!current) {
      setNotice({ tone: 'err', text: 'Chưa kiểm tra được phân công. Hãy thử lại khi nguồn dữ liệu sẵn sàng.' });
      return;
    }
    const data = current.detail;
    if (data.status !== 'DRAFT') {
      setNotice({ tone: 'warn', text: 'Trạng thái đợt đã thay đổi. Đang cập nhật dữ liệu.' });
      void reload();
      return;
    }
    const issues = openingIssues(dirty, data.ballotCount, Boolean(data.opening?.expired), countAssignmentIssues(data));
    if (issues.length) setProblems(issues);
    else if (canConfirmOpening(current)) setConfirmation(current);
    else setNotice({ tone: 'warn', text: 'Chưa đủ điều kiện mở đợt. Hãy kiểm tra lại phân công và lịch.' });
  }

  useEffect(() => {
    if (!detail || !initialCheck.current) return;
    initialCheck.current = false;
    onNavigate(buildRoundUrl(roundId, tab), true);
    if (detail.status === 'DRAFT') void check();
    else setChecking(false);
  }, [detail]);

  async function confirmOpen() {
    if (!confirmation?.etag || writing.current || anyDirty || !canConfirmOpening(confirmation)) return;
    writing.current = true;
    setOpening(true);
    try {
      const result = await openRound(client, roundId, confirmation.etag);
      if (!alive.current) return;
      read.current?.abort();
      setTagged(result);
      setConfirmation(undefined);
      clearOverview();
      setRosterRevision(n => n + 1);
      setNotice({ tone: 'ok', text: 'Đã mở đợt đánh giá thành công.' });
      const landing = canReadRound ? 'cong-bo' : 'danh-sach-xet';
      navigation.resetPosition(landing);
      go(landing);
      onRefreshAuthz?.();
    } catch (error) {
      if (!alive.current) return;
      setConfirmation(undefined);
      setNotice({ tone: 'err', text: assignmentErrorMessage(error) });
      clearOverview();
      void reload();
    } finally {
      writing.current = false;
      if (alive.current) setOpening(false);
    }
  }

  function rosterSaved(receipt: RosterReceipt, replayed: boolean, cleared = false) {
    if (!detail || receipt.roundId !== roundId || !alive.current) return;
    const message = rosterSavedMessage(receipt, cleared);
    setNotice({ tone: receipt.skippedCount ? 'warn' : 'ok',
      text: message + (receipt.skippedCount ? ` Bỏ qua ${receipt.skippedCount} sinh viên.` : '')
        + (replayed ? ' Đã đối chiếu biên nhận.' : '') });
    selectionDirty(false);
    setRosterRevision(n => n + 1);
    // A receipt confirms the change, but only a fresh read can supply totals and a deletion tag.
    setTagged({ detail: { ...detail, scope: undefined }, etag: null });
    clearOverview();
    void reload();
    if (detail.status === 'OPEN') onRefreshAuthz?.();
    const next = afterRosterSave(detail.status, receipt);
    if (next !== tab) go(next);
  }

  function assignmentSaved(saved: AssignmentClassroom | AssignmentFaculty, message?: string) {
    if (!alive.current) return;
    if (detail?.status === 'DRAFT') setScopeChanged(true);
    setAssignments(previous => {
      if (!previous) return;
      return { detail: replaceScope(previous.detail, saved), etag: null };
    });
    setNotice({ tone: 'ok', text: message ?? 'Đã lưu phân công.' });
    if (detail?.status === 'OPEN') onRefreshAuthz?.();
  }

  const back = <a href={basePath} className={styles.back} onClick={event => {
    if (!isPlainClick(event)) return;
    event.preventDefault();
    if (busy || opening) return;
    if (anyDirty) setExit(true);
    else onNavigate(basePath, true);
  }}><BackArrow />Đợt đánh giá</a>;

  if (!tagged || !detail || denied || accessError) {
    return <div className={styles.workspace}>{back}
      {accessError ? <StatePanel error={accessError} onRetry={publication.retry}/> : readError ? <StatePanel error={readError} onRetry={reload} /> : <StatePanel loading />}
    </div>;
  }
  const labels = workspaceLabels(detail.status, rights);
  const tabs = available.map(key => ({
    id: key, label: labels[key], title: dirty[key] ? 'Có thay đổi chưa lưu' : undefined,
  }));
  function panel(key: WorkspaceTab, content: ReactNode) {
    return <div role="tabpanel" id={`${id}-panel-${key}`} aria-label={available.length === 1 ? labels[key] : undefined} aria-labelledby={available.length > 1 ? `${id}-tab-${key}` : undefined}
      className={styles.tabPanel} hidden={key !== tab} inert={checking || opening}>{content}</div>;
  }
  const isEmpty = count === 0;
  const showProgress = detail.status === 'OPEN' && canReadRound;
  function published() {
    if (detail?.status === 'PUBLISHED' || !detail) return;
    if (canApprove) {
      navigation.resetPosition('dieu-chinh');
      setScoreClass(undefined);
      setNotice({tone:'ok', text:'Đã công bố kết quả toàn đợt.'});
      setDirty(cleanTabs);
      go('dieu-chinh');
    }
    setTagged({ detail: { ...detail, status: 'PUBLISHED', allowedActions: [], scheduleTag: undefined }, etag: null });
    clearOverview();
    void reload();
    onRefreshAuthz?.();
  }
  return (
    <section ref={navigation.workspace} className={styles.workspace}>
      <div className={styles.workspaceTop} inert={inspection && overlay}>
        {back}
        <WorkspaceHeader showInfo={deputy} detail={detail} canManage={canManage}
          ready={!!count && !missing && !anyDirty && !assignmentError && !readError}
          blocked={blocked || assignmentLoading} checking={checking} opening={opening} onCheck={() => void check()}>
          {canApprove && detail.status === 'OPEN' && <PublicationAction client={client} detail={detail}
            status={publication} blocked={blocked || anyDirty || !!readError} onBusy={setBusy}
            onDenied={denyWorkspace} onPublished={published}
            inspect={canReadRound ? stage => { setJump({stage}); go('cong-bo'); } : undefined}/>}
          {archived && canReadRound && <a className={kit.btn + ' ' + kit.btnSecondary}
            href={'/quan-ly/drl/ket-qua?semesterId='+detail.semesterId+'&roundId='+roundId}>Xem thống kê</a>}
        </WorkspaceHeader>
        {notice && <NoticeBanner tone={notice.tone} action={
          <button type="button" className={`${kit.btn} ${kit.btnCompact}`} onClick={() => setNotice(undefined)}>Đóng</button>
        }>{notice.text}</NoticeBanner>}
        {readError && tab !== 'lich' && <NoticeBanner tone="err" action={<button type="button" className={kit.btn} onClick={reload}>Tải lại</button>}>
          Chưa cập nhật được thông tin đợt. Hãy tải lại trước khi tiếp tục.
        </NoticeBanner>}
      </div>
      {available.length > 1 && <div className={styles.tabs}
        inert={(inspection && overlay) || blocked}>
        <EditorialTabs baseId={id} ariaLabel="Quản lý đợt đánh giá" activeTab={tab} tabs={tabs}
          onSelect={next => {
            if (blocked) return;
            if (next !== tab) { setNotice(undefined); go(next); }
            else if (next === 'danh-sach-xet' && detail.status === 'DRAFT') navigation.resetPosition(next);
          }} />
      </div>}

      {available.includes('lich') && panel('lich', (dirty.lich || (detail.status === 'DRAFT' ? navigation.visited('lich') : tab === 'lich')) && (
        <SchedulePanel client={client} tagged={tagged} canManage={canManage} refreshFailed={!!readError}
          canDelete={!dirty['danh-sach-xet'] && !dirty['phan-cong']}
          onRoster={() => go('danh-sach-xet')} onDirtyChange={scheduleDirty} onBusyChange={setBusy}
          onSaved={result => {
            read.current?.abort();
            setReadError(undefined);
            setTagged(result);
            setNotice({ tone: 'ok', text: result.detail.status === 'OPEN' ? 'Đã cập nhật lịch đánh giá.' : 'Đã lưu thông tin và lịch.' });
          }}
          onDeleted={onDeleted} onReload={reload} />
      ))}
      {available.includes('danh-sach-xet') && panel('danh-sach-xet', navigation.visited('danh-sach-xet') && (
        <RosterTab readOnly={!canManage} onSearchChange={value=>{rosterQuery.current=value;}} overlay={overlay} client={client} round={detail} active={tab === 'danh-sach-xet'} refreshTick={rosterRevision}
          beginEdit={beginEdit} onDirtyChange={selectionDirty} onBusyChange={setBusy}
          blockedReason={dirty['phan-cong'] ? 'Hãy lưu hoặc hủy phân công đang chỉnh sửa trước khi lưu danh sách.' : undefined}
          onInspectorOpenChange={setInspection} onReloadRound={() => void reloadRosterRound()} onCommitted={rosterSaved} />
      ))}
      {canViewSaved && navigation.visited('phan-cong') && panel('phan-cong', isEmpty ? (
        <StatePanel empty emptyTitle={dirty['danh-sach-xet'] ? 'Chưa lưu danh sách xét' : 'Chưa có danh sách xét'}
          emptyMessage="Phân công sẽ được tạo khi lưu danh sách xét."
          emptyAction={!readonly ? <button className={`${kit.btn} ${kit.btnPrimary}`} onClick={() => go('danh-sach-xet')}>
            {dirty['danh-sach-xet'] ? 'Về danh sách xét' : 'Chọn sinh viên'}</button> : undefined} />
      ) : assignmentError ? <StatePanel error={assignmentError} onRetry={loadOverview} /> : overview ? (
        <>
        {detail.status === 'DRAFT' && dirty['danh-sach-xet'] && <NoticeBanner tone="info"
          action={<button type="button" className={kit.btn} onClick={() => go('danh-sach-xet')}>Về danh sách xét</button>}>
          Phân công đang áp dụng cho danh sách xét đã lưu.
        </NoticeBanner>}
        <AssignmentsTab readOnly={!canManage} focusClass={assignmentClass} onClassFocused={clearAssignmentClass}
          overlay={overlay} client={client} overview={overview} active={tab === 'phan-cong'} focusIssues={focusIssues}
          onDirtyChange={assignmentDirty} onBusyChange={setBusy} onInspectorOpenChange={setInspection}
          onUpdated={assignmentSaved} onReload={loadOverview} onForbidden={denyWorkspace} />
        </>
      ) : tab === 'phan-cong' && <StatePanel loading />)}
      {available.includes('cong-bo') && navigation.visited('cong-bo') && panel('cong-bo', showProgress ?
        <RoundProgress client={client} publication={canApprove ? publication : undefined} jump={jump}
          onScores={canApprove ? id => { navigation.resetPosition('dieu-chinh'); setScoreClass({id}); go('dieu-chinh'); } : undefined} detail={detail} active={tab === 'cong-bo'} overlay={overlay}
          onAssignments={canViewSaved && available.includes('phan-cong') && !dirty['phan-cong'] ? classId => {
            setAssignmentClass(classId);
            navigation.resetPosition('phan-cong');
            go('phan-cong');
          } : undefined}
          onInspector={setInspection} onPublished={published} onReview={canReview || canApprove ? (target, rows) => {
            setReviewTarget({target, rows});
            navigation.resetPosition('ban-giao');
            go('ban-giao');
          } : undefined} /> : <>
        {canApprove && (publication.data ? <Conditions data={publication.data}/> :
          <StatePanel loading={publication.loading} error={publication.error} onRetry={publication.retry}/>)}
        {canReadRound && <ProgressPanel client={client} round={roundId} active={tab === 'cong-bo'} />}
      </>)}
      {available.includes('ban-giao') && navigation.visited('ban-giao') && panel('ban-giao',
        <ReviewTab readOnly={!canReview} published={archived} root={navigation.workspace} semester={semesterLabel(detail)} key={archived ? 'archive' : reviewTarget?.target} initialTarget={archived ? undefined : reviewTarget?.target} source={archived ? undefined : reviewTarget?.rows}
          canReadRound={canReadRound} onProgress={showProgress ? message => {
            if (message) setNotice({tone:'ok', text:message});
            go('cong-bo');
          } : undefined} client={client} roundId={roundId}
          reloadRound={reload} active={tab === 'ban-giao'} />)}
      {available.includes('dieu-chinh') && navigation.visited('dieu-chinh') && panel('dieu-chinh',
        <ScoreLookup key={canApprove && archived ? 'official' : 'scores'} readOnly={!canAdjust} target={scoreClass} initialQuery={archived && requestedTab === 'danh-sach-xet' ? rosterQuery.current : ''}
          semesterId={canReadRound ? detail.semesterId : undefined} published={archived} client={client} roundId={roundId} active={tab === 'dieu-chinh'}
          reloadRound={reload} progress={showProgress ? () => go('cong-bo') : undefined}/>)}
      {problems.length > 0 && <OpeningIssuesDialog issues={problems} dirty={dirty} onResolve={resolveIssue}
        onClose={() => setProblems([])} />}
      {confirmation && <OpenRoundDialog overview={confirmation.detail} busy={opening}
        onCancel={() => setConfirmation(undefined)} onConfirm={confirmOpen} />}
      {exit && <ModalDialog title="Rời đợt đánh giá?" onClose={() => setExit(false)} footer={<>
        <button className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setExit(false)}>Tiếp tục chỉnh sửa</button>
        <button className={`${kit.btn} ${kit.btnDanger}`} onClick={() => navigate(basePath)}>Bỏ thay đổi và rời đợt</button>
      </>}>Các thay đổi chưa lưu sẽ bị bỏ.</ModalDialog>}
    </section>
  );
}
