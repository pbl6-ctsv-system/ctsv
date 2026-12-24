import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  getCandidateRosterSummary, getSavedRosterSummary,
  type RosterEdit, type RosterGroup, type RosterReceipt,
} from '../api/roster';
import type { RoundDetail } from '../api/rounds';
import { useDrlRead } from '../shared/useDrlRead';
import { CandidateSelectionSection } from './CandidateSelectionSection';
import { buildRoster } from './selection';
import { isRosterWindowClosedError } from './rosterErrors';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  active: boolean;
  overlay: boolean;
  refreshTick: number;
  beginEdit: number;
  blockedReason?: string;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onReloadRound: () => void;
  onCommitted: (receipt: RosterReceipt, replayed: boolean) => void;
}

const NO_GROUPS: RosterGroup[] = [];

export function RosterTab(props: Props) {
  // Discard the old roster only after a confirmed write or a real change of state.
  return <RosterSession key={`${props.round.status}-${props.refreshTick}`} {...props} />;
}

function RosterSession(props: Props) {
  const { client, round, active, beginEdit, refreshTick, onDirtyChange } = props;
  const deadline = round.status === 'OPEN' && round.schedule ? Date.parse(round.schedule.commonSelfDeadline) : 0;
  const [now, setNow] = useState(Date.now);
  const checkDeadline = round.status === 'OPEN' && deadline <= now;
  const [entered, setEntered] = useState(active);
  const [editing, setEditing] = useState(Boolean(beginEdit && !refreshTick && !checkDeadline));
  const [reload, setReload] = useState(0);
  const [previous, setPrevious] = useState<RosterEdit>();
  const [closedDeadline, setClosedDeadline] = useState<number>();
  const lastEditRequest = useRef(beginEdit);
  const noSavedStudents = useRef(round.scope?.studentCount === 0 && !refreshTick);
  const closed = closedDeadline === deadline;
  const canEdit = !closed && (round.status === 'DRAFT' || deadline > 0);
  const editLabel = round.status === 'DRAFT' ? 'Điều chỉnh danh sách'
    : checkDeadline ? 'Kiểm tra hạn bổ sung' : 'Bổ sung sinh viên';

  useEffect(() => {
    if (active) setEntered(true);
    if (lastEditRequest.current !== beginEdit) {
      lastEditRequest.current = beginEdit;
      setEditing(true);
    }
  }, [active, beginEdit]);
  useEffect(() => {
    if (!deadline || deadline <= now) return;
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(2147483647, deadline - Date.now() + 1));
    return () => window.clearTimeout(timer);
  }, [deadline, now]);

  const readSaved = useCallback((signal: AbortSignal) =>
    getSavedRosterSummary(client, round.roundId, signal), [client, round.roundId]);
  const readCandidates = useCallback((signal: AbortSignal) =>
    getCandidateRosterSummary(client, round.roundId, signal), [client, round.roundId]);
  const skipSaved = noSavedStudents.current && !reload;
  const saved = useDrlRead(readSaved, entered && !skipSaved, reload);
  const isEmpty = skipSaved || saved.data?.groups.length === 0;
  // The browser clock only changes the entry action. Keep the selection until the server closes the window.
  const edit = canEdit && (editing || (isEmpty && round.status === 'DRAFT'));
  const candidates = useDrlRead(readCandidates, entered && edit, reload);
  const roster = useMemo(() => buildRoster(saved.data?.groups ?? NO_GROUPS,
    edit ? candidates.data?.groups ?? NO_GROUPS : NO_GROUPS), [saved.data, candidates.data, edit]);

  const cancel = useCallback(() => {
    setPrevious(undefined);
    setEditing(false);
    onDirtyChange(false);
  }, [onDirtyChange]);
  const closeWindow = useCallback(() => {
    setClosedDeadline(deadline);
    cancel();
  }, [deadline, cancel]);
  const windowClosed = isRosterWindowClosedError(candidates.error);
  useEffect(() => {
    if (windowClosed) closeWindow();
  }, [windowClosed, closeWindow]);

  if (!entered) return null;
  if (saved.error) return <StatePanel error={saved.error} onRetry={saved.retry} />;
  if (windowClosed) return <StatePanel loading />;
  if (candidates.error) {
    return <>
      <StatePanel error={candidates.error} onRetry={candidates.retry} />
      {!isEmpty && <button type="button" className={kit.btn} onClick={cancel}>Về danh sách đã lưu</button>}
    </>;
  }
  if (saved.loading || candidates.loading) return <StatePanel loading />;
  if (isEmpty && !edit) return <StatePanel empty emptyTitle="Chưa có sinh viên trong đợt" />;

  return <>
    {closed && (
      <NoticeBanner tone="warn">Đã hết thời gian bổ sung sinh viên. Danh sách đã lưu được giữ nguyên.</NoticeBanner>
    )}
    <CandidateSelectionSection
      key={edit ? 'changing' : 'saved'}
      {...props}
      roster={roster}
      editing={edit}
      editLabel={canEdit ? editLabel : undefined}
      previous={previous}
      onStartEdit={() => setEditing(true)}
      onCancel={cancel}
      onReload={changes => {
        setPrevious(changes);
        setEditing(true);
        setReload(tick => tick + 1);
      }}
      onWindowClosed={closeWindow}
    />
  </>;
}
