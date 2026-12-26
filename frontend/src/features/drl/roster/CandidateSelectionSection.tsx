import { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import type { RosterEdit, RosterReceipt, RosterSelection } from '../api/roster';
import type { RoundDetail } from '../api/rounds';
import { BulkDeadlineDialog } from './BulkDeadlineDialog';
import { RosterConfirmDialog, type RosterReviewSession } from './RosterConfirmDialog';
import { pickStudents, reapplyEdit, selectionDelta, selectedScope, type Roster } from './selection';
import { RosterWorkspace } from './RosterWorkspace';

interface Props {
  readOnly?: boolean;
  client: AuthClient;
  round: RoundDetail;
  active: boolean;
  overlay: boolean;
  roster: Roster;
  editing: boolean;
  editLabel?: string;
  previous?: RosterEdit;
  blockedReason?: string;
  checking: boolean;
  canExtend: boolean;
  initialSearch?: string;
  onSearchChange?: (text: string) => void;
  onStartEdit: (keyword?: string) => void;
  onCancel: () => void;
  onWindowClosed: () => void;
  onReloadRound: () => void;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onInspectorOpenChange: (open: boolean) => void;
  onCommitted: (receipt: RosterReceipt, replayed: boolean, cleared?: boolean) => void;
  onReload: (changes: RosterEdit) => void;
}

export function CandidateSelectionSection(props: Props) {
  const { client, round, active, roster, editing, previous, onDirtyChange, onCommitted, onBusyChange,
    onReloadRound, onWindowClosed, onReload } = props;
  const [extending, setExtending] = useState(false);
  const adding = round.status === 'OPEN' && editing;
  const [deadlineIds, setDeadlineIds] = useState<string[]>();
  const mode = adding ? 'add' : extending ? 'extend' : editing ? 'draft' : 'view';
  const visible = useMemo(() => adding
    ? { ...roster, groups: roster.groups.filter(group => !group.ballotIds.length) }
    : roster, [adding, roster]);
  const [review, setReview] = useState<RosterEdit | RosterSelection>();
  const reviewSession = useRef<RosterReviewSession>({});
  const [picked, setPicked] = useState<Set<string>>(() => editing && !adding
    ? previous ? reapplyEdit(roster, previous) : new Set(roster.saved.keys()) : new Set());
  const [reloaded, setReloaded] = useState(!!previous);

  const dirty = useMemo(() => adding ? picked.size > 0 : editing && (picked.size !== roster.saved.size
    || Array.from(picked).some(id => !roster.saved.has(id))),
    [adding, editing, picked, roster.saved]);
  const pendingChanges = dirty || (extending && picked.size > 0);
  useLayoutEffect(() => onDirtyChange(pendingChanges), [pendingChanges, onDirtyChange]);
  const changeSelection = useCallback((ids: Iterable<string>, select: boolean) => {
    // Consume a faculty's single-use iterator once, outside React's replayable state updater.
    setPicked(pickStudents(picked, ids, select));
  }, [picked]);

  function reviewSelection() {
    if (extending) {
      setDeadlineIds([...picked].map(id => roster.saved.get(id)!));
      return;
    }
    const delta = adding
      ? { addStudentIds: [...picked], removeBallotIds: [] }
      : selectionDelta(roster.saved, picked);
    const adjusting = round.status === 'DRAFT' && roster.saved.size > 0;
    // Both lists come from unique IDs. A different order of clicks is still the same selection.
    const scope = JSON.stringify([round.roundId, adjusting ? 'EDIT_DRAFT' : 'ADD_STUDENTS',
      [...delta.addStudentIds].sort(), [...delta.removeBallotIds].sort()]);
    if (reviewSession.current.scope !== scope) reviewSession.current = { scope };
    setReview(adjusting ? delta : { mode: 'STUDENTS', studentIds: delta.addStudentIds });
  }

  function stopExtension() {
    setDeadlineIds(undefined);
    setExtending(false);
    setPicked(new Set());
  }

  return <>
    {reloaded && <NoticeBanner tone="warn" action={<button type="button" className={kit.btn} onClick={() => setReloaded(false)}>Đóng</button>}>
      Danh sách vừa được cập nhật. Các thay đổi còn phù hợp đã được giữ lại. Hãy kiểm tra trước khi lưu.
    </NoticeBanner>}
    <RosterWorkspace {...props} roster={visible} mode={mode} picked={picked} onChoose={changeSelection}
      onClear={() => setPicked(new Set())} onSave={reviewSelection}
      onExtend={() => setExtending(true)} onCancel={extending ? stopExtension : props.onCancel} />
    {deadlineIds && active && round.schedule && <BulkDeadlineDialog key={round.scheduleTag} client={client} roundId={round.roundId}
      schedule={round.schedule} ballotIds={deadlineIds} onBusyChange={onBusyChange}
      scope={selectedScope(roster, picked, false)} whole={picked.size === roster.saved.size}
      onClose={done => done ? stopExtension() : setDeadlineIds(undefined)} />}
    {review && active && <RosterConfirmDialog client={client} round={round} review={review} session={reviewSession}
      savedScope={roster.savedScope} onReloadRound={onReloadRound}
      onClose={() => setReview(undefined)} onCommitted={onCommitted} onBusyChange={onBusyChange}
      onWindowClosed={onWindowClosed} onReload={() => onReload(selectionDelta(roster.saved, picked))} />}
  </>;
}
