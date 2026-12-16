import { useCallback, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import {
  getAssignment, getAssignments, openRound, saveClassAssignment, saveFacultyAssignment,
} from '../api/assignments';
import { getRound, listRounds, type RoundStatus } from '../api/rounds';
import { useDrlRead } from '../useDrlRead';
import { initialDraft, type Draft } from './AssignmentEditor';
import { assignmentError, scopeKey, scopeName, scopeRef, type Scope } from './assignmentLabels';

export interface AssignmentContext {
  client: AuthClient;
  roundId: string;
  page: number;
  size: number;
  status?: RoundStatus;
  semesterId?: string;
  onRefreshPermissions: () => void;
}

interface Feedback {
  message: string;
  fields?: Record<string, string>;
  reload?: boolean;
  saved?: boolean;
}

function forbidden(error: unknown) {
  return error instanceof ApiError && (error.status === 403 || error.status === 401);
}

function failure(error: unknown): Feedback {
  if (!(error instanceof ApiError) || error.status >= 500 || error.status === 408) {
    return { message: 'Chưa xác định được kết quả. Tải lại để đối chiếu trước khi tiếp tục.', reload: true };
  }
  if (error.status === 412 || error.status === 428 || error.code === 'INVALID_PRECONDITION_HEADER') {
    return { message: 'Dữ liệu đã thay đổi. Tải lại để đối chiếu với bản đang nhập.', reload: true };
  }
  const fields: Record<string, string> = {};
  for (const item of error.fieldErrors) {
    if (item.scope === 'FIELD' && item.field && item.message) fields[item.field] = item.message;
  }
  return { message: assignmentError(error), fields, reload: error.status === 409 || error.status === 404 };
}

function putAssignment(client: AuthClient, roundId: string, draft: Draft, tag: string) {
  const row = draft.original.data;
  const reason = row.status === 'OPEN' ? draft.reason : undefined;
  if ('classRoundId' in row) {
    return saveClassAssignment(client, roundId, row.classRoundId, tag, {
      leaderStudentId: draft.leaderStudentId?.id ?? null, advisorStaffId: draft.advisorStaffId?.id ?? null, reason,
    });
  }
  return saveFacultyAssignment(client, roundId, row.facultyRoundId, tag, {
    representativeStaffId: draft.representativeStaffId?.id ?? null, reason,
  });
}

export function useAssignments({ client, roundId, page, size, semesterId, status, onRefreshPermissions }: AssignmentContext) {
  const [selected, setSelected] = useState<Scope>();
  const [drafts, setDrafts] = useState<Record<string, Draft & { review?: boolean }>>({});
  const [feedback, setFeedback] = useState<Feedback>();
  const [refresh, setRefresh] = useState<{ savedScope?: Scope }>();
  const [busy, setBusy] = useState(false);
  const [denied, setDenied] = useState(false);
  const writing = useRef(false);
  const active = useRef(false);
  useLayoutEffect(() => {
    active.current = true;
    return () => { active.current = false; };
  }, []);

  const overview = useDrlRead(useCallback(async (signal: AbortSignal) => {
    const [snapshot, round] = await Promise.all([
      getAssignments(client, roundId, signal), getRound(client, roundId, signal),
      refresh && listRounds(client, page, size, { semesterId, status }, signal),
      refresh?.savedScope && getAssignment(client, roundId, scopeRef(refresh.savedScope), signal),
    ]);
    if (snapshot.data.status !== round.data.status) throw new Error('Trạng thái đợt đã thay đổi. Hãy tải lại.');
    return { ...snapshot, round: round.data };
  }, [client, roundId, page, size, semesterId, status, refresh]), !denied);

  const detail = useDrlRead(useCallback(async (signal: AbortSignal) => {
    if (!selected) throw new Error('Chưa chọn phạm vi.');
    return getAssignment(client, roundId, scopeRef(selected), signal);
  }, [client, roundId, selected]), !!selected && !denied && !!overview.data);

  const blocked = denied || forbidden(overview.error) || forbidden(detail.error);
  const dirty = Object.keys(drafts);
  const key = selected ? scopeKey(selected) : '';
  const savedDraft = drafts[key];
  const draft = savedDraft ?? (detail.data && initialDraft(detail.data));
  const stale = !!savedDraft && (savedDraft.review || savedDraft.original.etag !== detail.data?.etag);
  const mismatch = detail.data && detail.data.data.status !== overview.data?.data.status;
  useLayoutEffect(() => {
    if (mismatch) setFeedback({ message: 'Trạng thái đợt đã thay đổi. Tải lại để kiểm tra phân công.', reload: true });
  }, [mismatch]);
  const locked = !!feedback?.reload || !!stale || !detail.data || !!mismatch;
  const canOpen = !mismatch && !feedback?.reload && overview.data?.data.allowedActions.includes('open') && !!overview.data.etag;
  const paused = busy || !!feedback?.reload || !overview.data;
  useDirtyGuard(!blocked && (dirty.length > 0 || busy || !!feedback?.reload));

  function updateDraft(next?: Draft, review = false) {
    setDrafts(previous => {
      const copy = { ...previous };
      if (next) copy[key] = { ...next, review };
      else delete copy[key];
      return copy;
    });
  }

  function reload(savedScope?: Scope) {
    onRefreshPermissions();
    setFeedback(previous => previous?.saved ? previous : undefined);
    setRefresh({ savedScope });
  }

  function select(row?: Scope) {
    if (writing.current) return;
    if (!feedback?.reload) setFeedback(undefined);
    setSelected(row);
  }

  async function write(input?: Draft) {
    const tag = input ? input.original.etag : overview.data?.etag;
    if (writing.current || blocked || paused || !tag) return;
    if (input ? locked || input.original.etag !== detail.data?.etag : !canOpen || dirty.length) return;
    writing.current = true;
    setBusy(true);
    setFeedback(undefined);
    try {
      if (input) await putAssignment(client, roundId, input, tag);
      else await openRound(client, roundId, tag);
      if (!active.current) return;
      if (input) updateDraft();
      setSelected(undefined);
      setFeedback({ message: input ? 'Đã lưu phân công · ' + scopeName(input.original.data) : 'Đã mở đợt đánh giá.', saved: true });
      reload(input?.original.data);
    } catch (error) {
      if (!active.current) return;
      if (forbidden(error)) {
        setDenied(true);
        return;
      }
      const issue = failure(error);
      if (input) updateDraft(savedDraft ?? input, issue.reload);
      setFeedback(input ? issue : { ...issue, reload: true });
    } finally {
      writing.current = false;
      if (active.current) setBusy(false);
    }
  }

  return {
    overview, detail, selected, key, select, dirty, busy, blocked, paused, feedback, canOpen, draft, locked,
    reviewing: !!stale && !!detail.data && !feedback?.reload,
    retry: () => reload(refresh?.savedScope && feedback?.saved ? refresh.savedScope : undefined),
    onForbidden: useCallback(() => setDenied(true), []),
    onConflict: useCallback((error: Error) => setFeedback({ message: assignmentError(error), reload: true }), []),
    change: (next: Draft) => { setFeedback(undefined); updateDraft(next); },
    discard: () => { updateDraft(); select(); },
    write,
  };
}
