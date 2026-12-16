import { useCallback, useEffect, useLayoutEffect, useRef, useState, type RefObject } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, StatePanel } from '../../../shared/ui/kit';
import {
  addRoster, checkRoster, getRosterReceipt, type RosterInput, type RosterOption, type RosterReceipt, type RosterSelection,
} from '../api/roster';
import type { RoundDetail } from '../api/rounds';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { useDrlRead } from '../useDrlRead';
import { AssignmentFields } from './AssignmentFields';
import { ReasonCounts } from './RosterSummary';
import { prepareRoster } from './selection';
import styles from './Roster.module.css';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  selection: RosterSelection;
  lastCommand: RefObject<RosterCommand | null>;
  people: Record<string, RosterOption>;
  onChange: (field: string, person?: RosterOption) => void;
  onSaved: (receipt: RosterReceipt) => void;
  onForbidden: () => void;
  onBack: () => void;
}
export type RosterCommand = { key: string; input: RosterInput; expires: number };
type Issue = { message: string; fields: Record<string, string>; recheck?: boolean; blocked?: boolean };
type Uncertain = { command: RosterCommand; missing: boolean; mismatch: boolean };

const pendingCodes = ['IDEMPOTENCY_IN_PROGRESS', 'DRL_ROSTER_BUSY', 'IDEMPOTENCY_KEY_REUSED'];
const closedCodes = ['DRL_PUBLISHED_ROSTER_LOCKED', 'DRL_ROSTER_WINDOW_CLOSED', 'DRL_SEMESTER_NOT_PRESENT'];

function rejected(error: ApiError): Issue {
  const fields: Record<string, string> = {};
  for (const item of error.fieldErrors) {
    if (item.scope === 'FIELD' && item.field && item.message) fields[item.field] = item.message;
  }
  if (error.code.startsWith('SYNC_')) {
    return { message: 'Dữ liệu đào tạo chưa sẵn sàng. Hãy kiểm tra lại sau khi đồng bộ.', fields, recheck: true };
  }
  const recheck = error.status === 422 || error.code === 'DRL_ROSTER_SCOPE_CHANGED';
  const blocked = closedCodes.includes(error.code) || error.status === 404;
  const message = error.code.startsWith('DRL_') && error.detail ? error.detail : errorMessage(error);
  return { message, fields, recheck, blocked };
}

export function RosterReview({ client, round, selection, people, lastCommand, onChange, onBack, onSaved, onForbidden }: Props) {
  const { roundId } = round;
  const required = round.status === 'OPEN';
  const [showPeople, setShowPeople] = useState(false);
  const { data, error, loading, retry } = useDrlRead(useCallback((signal: AbortSignal) =>
    checkRoster(client, roundId, selection, signal), [client, roundId, selection]));
  const [issue, setIssue] = useState<Issue>();
  const [uncertain, setUncertain] = useState<Uncertain>();
  const [pending, setPending] = useState<'save' | 'receipt'>();
  const operation = useRef<AbortController | null>(null);
  const section = useRef<HTMLElement>(null);
  const notice = useRef<HTMLDivElement>(null);
  const [expired, setExpired] = useState(false);
  useDirtyGuard(true);
  useLayoutEffect(() => {
    section.current?.focus();
    return () => operation.current?.abort();
  }, []);
  useEffect(() => {
    if (error instanceof ApiError && error.status === 403) onForbidden();
  }, [error, onForbidden]);
  useEffect(() => {
    if (!uncertain) return;
    const timer = window.setTimeout(() => setExpired(true), Math.max(0, uncertain.command.expires - Date.now()));
    return () => window.clearTimeout(timer);
  }, [uncertain]);
  useLayoutEffect(() => {
    if (pending || (!issue && !uncertain)) return;
    const invalid = section.current?.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)');
    (invalid ?? notice.current)?.focus();
  }, [issue, uncertain, pending]);

  async function lookup(command: RosterCommand, mismatch: boolean, signal: AbortSignal) {
    setPending('receipt');
    try {
      const receipt = await getRosterReceipt(client, roundId, command.key, signal);
      if (signal.aborted) return;
      if (mismatch) {
        lastCommand.current = null;
        setUncertain(undefined);
        setIssue({ message: 'Mã yêu cầu đã dùng cho nội dung khác. Hãy đối chiếu danh sách trước khi lập yêu cầu mới.',
          fields: {}, blocked: true });
      } else {
        onSaved(receipt);
      }
    } catch (cause) {
      if (signal.aborted) return;
      if (cause instanceof ApiError && [401, 403].includes(cause.status)) {
        onForbidden();
        return;
      }
      const missing = cause instanceof ApiError && cause.status === 404 && cause.code === 'RESOURCE_NOT_FOUND';
      setUncertain({ command, missing, mismatch });
    }
  }

  async function run(command: RosterCommand, readOnly = false) {
    if (operation.current) return;
    const request = new AbortController();
    operation.current = request;
    setIssue(undefined);
    try {
      if (readOnly || Date.now() >= command.expires) {
        await lookup(command, !!uncertain?.mismatch, request.signal);
        return;
      }
      setPending('save');
      const result = await addRoster(client, roundId, command.key, command.input, request.signal);
      if (!request.signal.aborted) onSaved(result.receipt);
    } catch (cause) {
      if (request.signal.aborted) return;
      if (cause instanceof ApiError && [401, 403].includes(cause.status)) {
        onForbidden();
      } else if (!(cause instanceof ApiError) || cause.status === 408 || pendingCodes.includes(cause.code)
          || (cause.status >= 500 && !cause.code.startsWith('SYNC_'))) {
        await lookup(command, cause instanceof ApiError && cause.code === 'IDEMPOTENCY_KEY_REUSED', request.signal);
      } else {
        setUncertain(undefined);
        setIssue(rejected(cause));
      }
    } finally {
      operation.current = null;
      if (!request.signal.aborted) setPending(undefined);
    }
  }

  function confirm() {
    if (!data || pending || uncertain || issue?.blocked || issue?.recheck) return;
    const { input, errors } = prepareRoster(selection, data, people, required);
    if (Object.keys(errors).length) {
      setIssue({ message: 'Chọn đủ người cho các lớp và Khoa mới.', fields: errors });
      return;
    }
    const previous = lastCommand.current;
    if (previous && previous.expires > Date.now() && JSON.stringify(previous.input) === JSON.stringify(input)) {
      void run(previous);
      return;
    }
    const command = { input, key: crypto.randomUUID(), expires: Date.now() + 24 * 60 * 60 * 1000 };
    lastCommand.current = command;
    void run(command);
  }

  const locked = !!pending || !!uncertain || !!issue?.blocked;
  const compact = !required && !showPeople && data && data.classScopes.length > 10 &&
    !Object.keys(people).length && !Object.keys(issue?.fields ?? {}).length;
  const selectionLabel = selection.mode === 'STUDENTS' ? `${selection.studentIds.length} sinh viên đã chọn`
    : selection.mode === 'CLASSES_IN_FILTER' ? `${selection.evaluationClassIds.length} lớp trong bộ lọc` : 'Toàn bộ kết quả lọc';
  return (
    <section ref={section} tabIndex={-1} className={styles.stack} aria-label="Xác nhận danh sách xét">
      <div className={styles.line}>
        {!uncertain && <button type="button" className={secondary} onClick={onBack} disabled={!!pending}>Quay lại chọn</button>}
        <span>{selectionLabel}</span>
      </div>
      <StatePanel loading={loading} error={error} onRetry={retry} />
      {data && <>
        <div className={styles.summary}>
          <h2>Dự kiến thêm {data.eligibleCount} sinh viên</h2>
          <strong>{data.facultyScopes.length} Khoa · {data.classScopes.length} lớp</strong>
          <p>Đã xét {data.consideredCount} sinh viên · Bỏ qua {data.skippedCount}</p>
          <ReasonCounts counts={data.skippedByReason} />
        </div>
        <div ref={notice} tabIndex={-1}>
          {issue && <NoticeBanner tone="err" action={issue.recheck && (
            <button type="button" className={secondary} onClick={() => { setIssue(undefined); retry(); }}>Kiểm tra lại</button>
          )}>{issue.message} {issue.recheck && 'Kiểm tra lại để cập nhật lớp và Khoa cần phân công.'}</NoticeBanner>}
          {pending === 'receipt' && <NoticeBanner tone="info">Đang tra biên nhận…</NoticeBanner>}
          {uncertain && !pending && (
            <NoticeBanner tone="warn" title="Chưa xác định được kết quả thêm sinh viên" action={
              <div className={styles.line}>
                <button type="button" className={secondary} onClick={() => void run(uncertain.command, true)}>Tra biên nhận</button>
                {uncertain.missing && !uncertain.mismatch && !expired &&
                  <button type="button" className={primary} onClick={() => void run(uncertain.command)}>Gửi lại yêu cầu</button>}
              </div>
            }>
              {expired || uncertain.mismatch
                ? 'Hãy tra biên nhận và đối chiếu danh sách đã lưu trước khi lập yêu cầu mới.'
                : uncertain.missing ? 'Chưa thấy biên nhận. Bạn có thể gửi lại đúng nội dung với cùng mã yêu cầu.'
                  : 'Chưa tra được biên nhận. Hãy thử tra lại trước khi tiếp tục.'}
            </NoticeBanner>
          )}
        </div>
        {compact ? <div className={styles.stack}>
          <details>
            <summary>Xem phạm vi theo Khoa</summary>
            {data.facultyScopes.map(faculty => {
              const classes = data.classScopes.filter(row => row.facultyId === faculty.facultyId);
              return <p key={faculty.facultyId}>
                <strong>{faculty.name || 'Khoa ' + faculty.facultyId} · {classes.length} lớp</strong>
                {' — '}{classes.map(row => row.name || 'Lớp ' + row.evaluationClassId).join(', ')}
              </p>;
            })}
          </details>
          <div className={styles.line}>
            Có thể phân công sau khi thêm sinh viên vào đợt.
            <button type="button" className={secondary} disabled={locked} onClick={() => setShowPeople(true)}>Phân công ngay</button>
          </div>
        </div> : <AssignmentFields client={client} roundId={roundId} check={data} required={required}
          disabled={locked} errors={issue?.fields ?? {}} people={people} onForbidden={onForbidden}
          onChange={(field, person) => {
            onChange(field, person);
            if (issue?.fields[field]) {
              const fields = { ...issue.fields };
              delete fields[field];
              setIssue(Object.keys(fields).length || issue.recheck ? { ...issue, fields } : undefined);
            }
          }} />}
        {!uncertain && !issue?.blocked && (
          <div className={styles.actions}>
            <span>Hệ thống sẽ xét lại khi lưu. Sinh viên đã thêm không thể xóa khỏi đợt.</span>
            <button type="button" className={primary} disabled={locked || issue?.recheck} onClick={confirm}>
              {pending === 'save' ? 'Đang lưu…' : 'Xác nhận thêm'}
            </button>
          </div>
        )}
      </>}
    </section>
  );
}
