import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { flushSync } from 'react-dom';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { EditorialTabs, ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  getAssignmentOverview, openRound, type AssignmentClassroom, type AssignmentFaculty,
  type TaggedAssignmentOverview,
} from '../api/assignments';
import { getRound, type TaggedRound, type RoundDetail } from '../api/rounds';
import type { RosterReceipt } from '../api/roster';
import { countAssignmentIssues } from '../assignments/assignmentView';
import { AssignmentsTab } from '../assignments/AssignmentsTab';
import { OpenRoundDialog } from '../assignments/OpenRoundDialog';
import { RosterTab } from '../roster/RosterTab';
import { assignmentErrorMessage } from '../shared/assignmentErrors';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { RoundStatusBadge } from '../shared/roundStatus';
import { formatVnDateTime } from '../shared/roundTime';
import { normalizeNetworkError } from '../shared/useDrlRead';
import { SchedulePanel } from './SchedulePanel';
import { ReviewTab } from './ReviewTab';
import { ProgressPanel } from '../results/ProgressPanel';
import { PublicationTab } from './PublicationTab';
import { AdjustmentTab } from './AdjustmentTab';
import type { WorkspaceTab } from './RoundsPage';
import { afterRosterSave, canConfirmOpening, openingIssues, type DirtyTabs, type OpeningIssue } from './roundWorkflow';
import drl from '../shared/DrlChrome.module.css';
import styles from './RoundsPage.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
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

const labels = {
  lich: 'Thông tin & Lịch', 'danh-sach-xet': 'Danh sách xét', 'phan-cong': 'Phân công',
  'ban-giao': 'Hồ sơ bàn giao', 'dieu-chinh': 'Điều chỉnh điểm', 'cong-bo': 'Tiến độ công bố',
};
const cleanTabs: DirtyTabs = { lich: false, 'danh-sach-xet': false, 'phan-cong': false, 'ban-giao': false, 'dieu-chinh': false, 'cong-bo': false };
const tabIds = Object.keys(labels) as WorkspaceTab[];
const id = 'drl-round-workspace';
type Notice = { tone: 'warn' | 'ok' | 'err'; text: string };

function NextMilestone({ round }: { round: RoundDetail }) {
  const [now, setNow] = useState(Date.now);
  const s = round.schedule;
  const next = s && [
    ['SV bắt đầu', s.selfStartAt], ['SV kết thúc', s.commonSelfDeadline],
    ['Lớp bắt đầu', s.classStartAt], ['Lớp kết thúc', s.classDeadline],
  ].find(([, time]) => Date.parse(time) > now);
  const at = next?.[1];
  useEffect(() => {
    if (!at) return;
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(2147483647, Date.parse(at) - Date.now() + 1));
    return () => window.clearTimeout(timer);
  }, [at, now]);
  return <span className={styles.milestone}>
    <Icon name="calendar" size={15} />{next ? `${next[0]} · ${formatVnDateTime(next[1])}` : 'Đã hết khung lớp'}
  </span>;
}

export function RoundWorkspaceView({
  client, roundId, tab, canManage, canReview = false, canAdjust = false, canReadRound = false, canApprove = false, basePath, buildRoundUrl, initialNotice, onConsumeInitialNotice,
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
  const [rosterVisited, setRosterVisited] = useState(tab === 'danh-sach-xet');
  const [scopeChanged, setScopeChanged] = useState(false);
  const read = useRef<AbortController | null>(null);
  const overviewRead = useRef<AbortController | null>(null);
  const alive = useRef(true);
  const initialCheck = useRef(checkOnEntry);
  const writing = useRef(false);
  const detail = tagged?.detail;
  const anyDirty = Object.values(dirty).some(Boolean);
  const readonly = !canManage || detail?.status === 'PUBLISHED';
  const overview = assignments?.detail;
  const missing = overview ? countAssignmentIssues(overview) : detail?.scope?.missingCount ?? 0;
  const count = overview?.ballotCount ?? detail?.scope?.studentCount;
  const blocked = busy || opening || checking;
  useDirtyGuard(!internalMove && (anyDirty || busy || opening));
  useDocumentTitle(detail ? `${detail.title} · Điểm rèn luyện` : 'Đợt đánh giá · Điểm rèn luyện');

  const scheduleDirty = useCallback((value: boolean) => setDirty(s => s.lich === value ? s : { ...s, lich: value }), []);
  const selectionDirty = useCallback((value: boolean) => setDirty(s => s['danh-sach-xet'] === value ? s : { ...s, 'danh-sach-xet': value }), []);
  const assignmentDirty = useCallback((value: boolean) => setDirty(s => s['phan-cong'] === value ? s : { ...s, 'phan-cong': value }), []);

  function navigate(url: string) {
    // The shared guard covers leaving this round (including Back). A tab switch keeps edits mounted.
    if (anyDirty || busy) flushSync(() => setInternalMove(true));
    onNavigate(url, true);
    setInternalMove(false);
  }
  function go(next: WorkspaceTab) {
    navigate(buildRoundUrl(roundId, next));
  }
  function resolveIssue(issue: OpeningIssue) {
    setProblems([]);
    if (issue.tab === 'phan-cong' && !dirty['phan-cong']) setFocusIssues(n => n + 1);
    if (issue.tab === 'danh-sach-xet' && !count && !dirty['danh-sach-xet']) setBeginEdit(n => n + 1);
    setNotice({ tone: 'warn', text: issue.message });
    go(issue.tab);
  }
  function showProblems(issues: OpeningIssue[]) {
    if (issues.length === 1) resolveIssue(issues[0]);
    else setProblems(issues);
  }

  const reload = useCallback(async () => {
    read.current?.abort();
    setScopeChanged(false);
    const request = new AbortController();
    read.current = request;
    setReadError(undefined);
    try {
      const result = await getRound(client, roundId, request.signal);
      if (!request.signal.aborted) {
        setTagged(result);
        return result;
      }
    } catch (error) {
      if (!request.signal.aborted) {
        setReadError(normalizeNetworkError(error));
        setChecking(false);
      }
    }
  }, [client, roundId]);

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
    setInspection(false);
    if (tab === 'danh-sach-xet') setRosterVisited(true);
  }, [tab]);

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
      return result;
    } catch (error) {
      if (!request.signal.aborted) {
        setAssignmentError(normalizeNetworkError(error));
        setAssignments(undefined);
      }
    } finally {
      if (!request.signal.aborted) setAssignmentLoading(false);
    }
  }, [client, roundId]);

  useEffect(() => {
    if (!detail || !canManage || checking || initialCheck.current || tab !== 'phan-cong'
      || count === 0 || assignments || assignmentLoading || assignmentError) return;
    void loadOverview();
  }, [detail, canManage, checking, tab, count, assignments, assignmentLoading, assignmentError, loadOverview]);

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
      showProblems(openingIssues(dirty, count ?? 1, expired, missing));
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
    if (issues.length) showProblems(issues);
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
      setNotice({ tone: 'ok', text: 'Đã mở đợt đánh giá.' });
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

  function rosterSaved(receipt: RosterReceipt, replayed: boolean) {
    if (!detail || receipt.roundId !== roundId || !alive.current) return;
    const added = receipt.addedCount.toLocaleString('vi-VN');
    const removed = (receipt.removedCount ?? 0).toLocaleString('vi-VN');
    const message = receipt.removedCount ? `Đã thêm ${added} và gỡ ${removed} sinh viên.`
      : `Đã lưu danh sách xét. Thêm ${added} sinh viên.`;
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

  function assignmentSaved(saved: AssignmentClassroom | AssignmentFaculty) {
    if (!alive.current) return;
    if (detail?.status === 'DRAFT') setScopeChanged(true);
    setAssignments(previous => {
      if (!previous) return;
      const current = previous.detail;
      const updated = 'classRoundId' in saved
        ? { ...current, classScopes: current.classScopes.map(c => c.classRoundId === saved.classRoundId ? saved : c) }
        : { ...current, facultyScopes: current.facultyScopes.map(f => f.facultyRoundId === saved.facultyRoundId ? saved : f) };
      return { detail: updated, etag: null };
    });
    setNotice({ tone: 'ok', text: 'Đã lưu phân công.' });
    if (detail?.status === 'OPEN') onRefreshAuthz?.();
  }

  const back = <a href={basePath} className={styles.back} onClick={event => {
    if (!isPlainClick(event)) return;
    event.preventDefault();
    if (busy || opening) return;
    if (anyDirty) setExit(true);
    else onNavigate(basePath, true);
  }}><Icon name="chevron-left" size={16} />Đợt đánh giá</a>;

  if (!tagged || !detail || (readError && 'status' in readError && [403, 404].includes(Number(readError.status)))) {
    return <div className={styles.workspace}>{back}
      {readError ? <StatePanel error={readError} onRetry={reload} /> : <StatePanel loading />}
    </div>;
  }
  const tabs = tabIds.filter(key => {
    if (key === 'cong-bo') return canApprove || canReadRound;
    if (key === 'ban-giao') return canReview;
    if (key === 'dieu-chinh') return canAdjust;
    return key === 'lich' || canManage;
  }).map(key => ({
    id: key, label: labels[key] + (key !== 'ban-giao' && dirty[key] ? ' •' : ''),
    count: key === 'phan-cong' && missing ? missing : undefined,
    title: dirty[key] ? 'Có thay đổi chưa lưu' : undefined,
  }));
  function panel(key: WorkspaceTab, content: ReactNode) {
    return <div role="tabpanel" id={`${id}-panel-${key}`} aria-labelledby={`${id}-tab-${key}`}
      className={styles.tabPanel} hidden={key !== tab} inert={checking || opening}>{content}</div>;
  }
  const isEmpty = count === 0;
  return (
    <section className={styles.workspace}>
      <div className={styles.workspaceTop} inert={inspection && overlay}>
        {back}
        <div className={drl.pageHeader}>
          <div className={styles.workspaceTitleRow}>
            <h1 className={drl.pageTitle}>{detail.title}</h1>
            <RoundStatusBadge status={detail.status} />
          </div>
          {!readonly && detail.status === 'DRAFT' && (
            <button type="button" disabled={blocked || assignmentLoading}
              className={`${kit.btn} ${!missing && count && !anyDirty ? kit.btnPrimary : kit.btnSecondary}`}
              onClick={() => void check()}>
              <Icon name="check" size={16} />{checking ? 'Đang kiểm tra…' : 'Kiểm tra và mở đợt'}
            </button>
          )}
          {detail.status === 'OPEN' && detail.schedule && <NextMilestone round={detail} />}
        </div>
        {notice && <NoticeBanner tone={notice.tone} action={
          <button type="button" className={`${kit.btn} ${kit.btnCompact}`} onClick={() => setNotice(undefined)}>Đóng</button>
        }>{notice.text}</NoticeBanner>}
        {readError && tab !== 'lich' && <NoticeBanner tone="err" action={<button type="button" className={kit.btn} onClick={reload}>Tải lại</button>}>
          Chưa cập nhật được thông tin đợt. Hãy tải lại trước khi tiếp tục.
        </NoticeBanner>}
        <EditorialTabs baseId={id} ariaLabel="Quản lý đợt đánh giá" activeTab={tab} tabs={tabs}
          onSelect={next => { if (!blocked && next !== tab) { setNotice(undefined); go(next); } }} />
      </div>

      {panel('lich', (tab === 'lich' || dirty.lich) && (
        <SchedulePanel client={client} tagged={tagged} canManage={canManage} refreshFailed={!!readError}
          canDelete={!dirty['danh-sach-xet'] && !dirty['phan-cong']}
          onDirtyChange={scheduleDirty} onBusyChange={setBusy}
          onSaved={result => {
            read.current?.abort();
            setReadError(undefined);
            setTagged(result);
            setNotice({ tone: 'ok', text: 'Đã lưu thông tin và lịch.' });
          }}
          onDeleted={onDeleted} onReload={reload} />
      ))}
      {canManage && panel('danh-sach-xet', (tab === 'danh-sach-xet' || rosterVisited) && (
        <RosterTab overlay={overlay} client={client} round={detail} active={tab === 'danh-sach-xet'} refreshTick={rosterRevision}
          beginEdit={beginEdit} onDirtyChange={selectionDirty} onBusyChange={setBusy}
          blockedReason={dirty['phan-cong'] ? 'Hãy lưu hoặc hủy phân công đang chỉnh sửa trước khi lưu danh sách.' : undefined}
          onInspectorOpenChange={setInspection} onReloadRound={() => void reloadRosterRound()} onCommitted={rosterSaved} />
      ))}
      {canManage && panel('phan-cong', isEmpty ? (
        <StatePanel empty emptyTitle="Chưa có danh sách xét"
          emptyMessage="Phân công sẽ xuất hiện sau khi lưu danh sách xét."
          emptyAction={!readonly ? <button className={`${kit.btn} ${kit.btnPrimary}`} onClick={() => go('danh-sach-xet')}>
            {dirty['danh-sach-xet'] ? 'Xem lựa chọn' : 'Chọn sinh viên'}</button> : undefined} />
      ) : assignmentError ? <StatePanel error={assignmentError} onRetry={loadOverview} /> : overview ? (
        <AssignmentsTab overlay={overlay} client={client} overview={overview} active={tab === 'phan-cong'} focusIssues={focusIssues}
          onDirtyChange={assignmentDirty} onBusyChange={setBusy} onInspectorOpenChange={setInspection}
          onUpdated={assignmentSaved} onReload={loadOverview} onForbidden={denyWorkspace} />
      ) : tab === 'phan-cong' && <StatePanel loading />)}
      {(canApprove || canReadRound) && panel('cong-bo', tab === 'cong-bo' && (detail.status === 'DRAFT'
        ? <NoticeBanner tone="info">Đợt chưa mở.</NoticeBanner>
        : <><PublicationTab key={roundId} client={client} roundId={roundId} reloadRound={reload} canApprove={canApprove} onPublished={() => {
            if (detail.status === 'PUBLISHED') return;
            setTagged({ detail: { ...detail, status: 'PUBLISHED', allowedActions: [], scheduleTag: undefined }, etag: null });
            clearOverview();
            void reload();
            onRefreshAuthz?.();
          }} />
          {canReadRound && <ProgressPanel key={'progress-' + roundId} client={client} round={roundId} />}</>))}
      {canReview && panel('ban-giao', <ReviewTab client={client} roundId={roundId} reloadRound={reload} active={tab === 'ban-giao'} />)}
      {canAdjust && panel('dieu-chinh', tab === 'dieu-chinh' && <AdjustmentTab client={client} roundId={roundId} reloadRound={reload} />)}
      {problems.length > 0 && (
        <ModalDialog title="Cần hoàn tất trước khi mở đợt" onClose={() => setProblems([])}
          footer={<button className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setProblems([])}>Đóng</button>}>
          {problems.map(issue => <div className={styles.issue} key={issue.tab}>
            <div><strong>{labels[issue.tab]}</strong><p>{issue.message}</p></div>
            <button className={kit.btn} onClick={() => resolveIssue(issue)}>Xử lý <Icon name="chevron" size={15} /></button>
          </div>)}
        </ModalDialog>
      )}
      {confirmation && <OpenRoundDialog overview={confirmation.detail} busy={opening}
        onCancel={() => setConfirmation(undefined)} onConfirm={confirmOpen} />}
      {exit && <ModalDialog title="Rời đợt đánh giá?" onClose={() => setExit(false)} footer={<>
        <button className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setExit(false)}>Tiếp tục chỉnh sửa</button>
        <button className={`${kit.btn} ${kit.btnDanger}`} onClick={() => navigate(basePath)}>Bỏ thay đổi và rời đợt</button>
      </>}>Các thay đổi chưa lưu sẽ bị bỏ.</ModalDialog>}
    </section>
  );
}
