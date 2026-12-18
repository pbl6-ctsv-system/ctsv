import { useEffect, useLayoutEffect, useRef, useState, type FormEvent, type ReactNode, type RefObject } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner } from '../../../shared/ui/kit';
import {
  createRound, getDeadline, getRound, patchDeadline, patchSchedule, type CreateRoundInput,
  type DeadlineDetail, type RoundDetail, type Schedule, type Tagged,
} from '../api/rounds';
import {
  InputField, ReasonField, RoundChoice, ScheduleFields, primary, scheduleFields, scheduleKeys, secondary,
  type Choice, type FieldIssues,
} from './RoundEditorFields';
import { extractFieldErrors } from '../shared/format';
import {
  displayVietnamTime, fromVietnamInput, makeSchedule, needsSubMinuteStep, RoundTimeError, toVietnamInput,
} from '../shared/roundTime';
import styles from './RoundEditors.module.css';

type Issue = { message: string; fields: FieldIssues };
type CommonProps = { client: AuthClient; onCancel: () => void };
type CreateCommand = { key: string; body: CreateRoundInput };
type DeadlineAction = 'grantDeadline' | 'updateDeadline' | 'revokeDeadline';

const blankSchedule: Schedule = { selfStartAt: '', commonSelfDeadline: '', classStartAt: '', classDeadline: '' };
const invalid = 'Kiểm tra các trường được đánh dấu.';
const reasonIssue = 'Nhập lý do từ 5 đến 500 ký tự.';
const syncCodes = new Set(['SYNC_IN_PROGRESS', 'SYNC_BASELINE_REQUIRED', 'SYNC_DATA_INCONSISTENT', 'SYNC_EPOCH_MISMATCH']);
const semesterErrors: Record<string, string> = {
  DRL_UNPUBLISHED_ROUND_EXISTS: 'Học kỳ này còn đợt chưa công bố.',
  DRL_SEMESTER_NOT_PRESENT: 'Học kỳ đã vắng khỏi nguồn hiện hành.',
  DRL_SEMESTER_NOT_ELIGIBLE: 'Chỉ lập đợt cho học kỳ I hoặc học kỳ II.',
};

function rejected(error: unknown): Issue {
  if (!(error instanceof ApiError)) {
    return { message: 'Chưa thể hoàn tất yêu cầu. Vui lòng thử lại.', fields: {} };
  }
  const fields: FieldIssues = extractFieldErrors(error);
  if (error.code === 'DRL_ROUND_CODE_EXISTS') {
    fields.roundCode = 'Mã đợt đã tồn tại. Hãy chọn mã khác.';
    return { message: invalid, fields };
  }
  if (Object.hasOwn(semesterErrors, error.code)) {
    fields.semesterId = semesterErrors[error.code];
    return { message: invalid, fields };
  }
  if (syncCodes.has(error.code)) {
    return { message: 'Dữ liệu học kỳ đang được đồng bộ hoặc chưa sẵn sàng. Hãy thử lại sau.', fields };
  }
  if (error.code === 'DRL_NO_CHANGE') {
    return { message: 'Dữ liệu nhập trùng với bản hiện tại.', fields };
  }
  if (['DRL_PERSONAL_DEADLINE_CONFLICT', 'DRL_CLASS_RESULT_LOCKED', 'DRL_ROUND_CHANGE_FORBIDDEN',
    'DRL_FORM_IMMUTABLE'].includes(error.code) && error.detail) {
    return { message: error.detail, fields };
  }
  return { message: errorMessage(error), fields };
}

function useEditorLifetime() {
  const active = useRef(false);
  const form = useRef<HTMLFormElement>(null);
  const notice = useRef<HTMLDivElement>(null);
  const [focusRequest, setFocusRequest] = useState(0);
  useLayoutEffect(() => {
    active.current = true;
    focusFirstField(form.current);
    return () => {
      active.current = false;
    };
  }, []);
  useEffect(() => {
    if (focusRequest) {
      const focus = form.current?.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)') ?? notice.current;
      focus?.focus();
    }
  }, [focusRequest]);
  return { active, form, notice, focusIssue: () => setFocusRequest(value => value + 1) };
}

function focusFirstField(form: HTMLFormElement | null) {
  form?.querySelector<HTMLElement>('input:not(:disabled), textarea:not(:disabled), select:not(:disabled)')?.focus();
}

function validateSchedule(values: Schedule, original: Schedule | undefined, fields: FieldIssues) {
  try {
    return makeSchedule(values, original);
  } catch (error) {
    if (!(error instanceof RoundTimeError)) {
      throw error;
    }
    fields[`schedule.${error.field}`] = error.message;
    return undefined;
  }
}

function validReason(reason: string) {
  return reason.trim().length >= 5 && reason.trim().length <= 500;
}

function programmaticInput(schedule: Schedule): Schedule {
  return {
    selfStartAt: toVietnamInput(schedule.selfStartAt),
    commonSelfDeadline: toVietnamInput(schedule.commonSelfDeadline),
    classStartAt: toVietnamInput(schedule.classStartAt),
    classDeadline: toVietnamInput(schedule.classDeadline),
  };
}

function sameLocalTime(value: string, baseline: string) {
  if (value === baseline) return true;
  const time = fromVietnamInput(value);
  return time !== null && time === fromVietnamInput(baseline);
}

export function CreateRoundEditor({ client, onCancel, onSaved }: CommonProps & { onSaved: (id: string) => void }) {
  const [roundCode, setRoundCode] = useState('');
  const [title, setTitle] = useState('');
  const [semester, setSemester] = useState<Choice | null>(null);
  const [template, setTemplate] = useState<Choice | null>(null);
  const [draft, setDraft] = useState(blankSchedule);
  const [dirty, setDirty] = useState(false);
  const [issue, setIssue] = useState<Issue>();
  const [confirm, setConfirm] = useState<CreateRoundInput>();
  const [uncertain, setUncertain] = useState<CreateCommand>();
  const [blocked, setBlocked] = useState(false);
  const [pending, setPending] = useState(false);
  const [saved, setSaved] = useState<string>();
  const sending = useRef(false);
  const discard = useDirtyGuard(!saved && (dirty || pending || !!uncertain));
  const { active, form, notice, focusIssue } = useEditorLifetime();

  useEffect(() => {
    if (saved) {
      onSaved(saved);
    }
  }, [saved, onSaved]);

  function edit(field: string) {
    setDirty(true);
    if (issue?.fields[field]) {
      const otherFields = { ...issue.fields };
      delete otherFields[field];
      setIssue(Object.keys(otherFields).length ? { ...issue, fields: otherFields } : undefined);
    }
  }

  function review(event: FormEvent) {
    event.preventDefault();
    if (blocked || pending || uncertain || confirm || saved) {
      return;
    }
    const fields: FieldIssues = {};
    if (!roundCode.trim()) fields.roundCode = 'Nhập mã đợt.';
    if (!title.trim()) fields.title = 'Nhập tên đợt.';
    if (!semester) fields.semesterId = 'Chọn học kỳ.';
    if (!template) fields.formVersionId = 'Chọn biểu mẫu tiêu chí.';
    const schedule = validateSchedule(draft, undefined, fields);
    if (Object.keys(fields).length || !schedule || !semester || !template) {
      setIssue({ message: invalid, fields });
      focusIssue();
      return;
    }
    setIssue(undefined);
    setConfirm({ roundCode: roundCode.trim(), title: title.trim(), semesterId: semester.id,
      formVersionId: template.id, schedule });
  }

  async function send(command: CreateCommand) {
    if (sending.current) return;
    sending.current = true;
    setPending(true);
    setUncertain(undefined);
    setIssue(undefined);
    try {
      const result = await createRound(client, command.key, command.body);
      if (active.current) {
        setSaved(result.roundId);
      }
    } catch (error) {
      if (!active.current) return;
      if (!(error instanceof ApiError) || (error.status >= 500 && !syncCodes.has(error.code))
          || error.status === 408 || error.code === 'IDEMPOTENCY_IN_PROGRESS'
          || (error.status === 409 && error.code === 'REQUEST_FAILED')) {
        setUncertain(command);
      } else {
        setBlocked([401, 403].includes(error.status) || error.code === 'IDEMPOTENCY_KEY_REUSED');
        setIssue(rejected(error));
      }
      focusIssue();
    } finally {
      sending.current = false;
      if (active.current) {
        setPending(false);
        setConfirm(undefined);
      }
    }
  }

  const locked = pending || !!saved || !!uncertain || blocked;
  const fields = issue?.fields ?? {};
  return (
    <>
      <form ref={form} aria-label="Tạo đợt đánh giá" className={`${styles.editor} ${styles.create}`}
        noValidate autoComplete="off" onSubmit={review}>
        <header>
          <h1>Tạo đợt đánh giá</h1>
          <p>Chọn học kỳ và phiên bản biểu mẫu áp dụng cho đợt.</p>
        </header>
        {(issue || uncertain) && (
          <div ref={notice} tabIndex={-1}>
            {uncertain ? (
              <NoticeBanner tone="warn" title="Chưa xác định được kết quả tạo đợt"
                action={<button type="button" className={primary}
                  onClick={() => void send(uncertain)}>Xác nhận lại</button>}>
                Gửi lại cùng nội dung và mã yêu cầu để nhận đúng biên nhận.
              </NoticeBanner>
            ) : <NoticeBanner tone="err">{issue?.message}</NoticeBanner>}
          </div>
        )}
        <fieldset className={styles.fields} disabled={locked}>
          <div className={styles.identification}>
            <InputField label="Mã đợt" name="roundCode" value={roundCode} maxLength={64} issue={fields.roundCode}
              onChange={event => { setRoundCode(event.target.value); edit('roundCode'); }} required />
            <InputField label="Tên đợt" name="title" value={title} maxLength={512} issue={fields.title}
              onChange={event => { setTitle(event.target.value); edit('title'); }} required />
          </div>
          <div className={styles.choices}>
            <RoundChoice client={client} kind="semester" selected={semester} issue={fields.semesterId}
              onSelect={value => { setSemester(value); edit('semesterId'); }} />
            <RoundChoice client={client} kind="form" selected={template} issue={fields.formVersionId}
              onSelect={value => { setTemplate(value); edit('formVersionId'); }} />
          </div>
          <ScheduleFields draft={draft} issues={fields} onChange={(field, value) => {
            setDraft(previous => ({ ...previous, [field]: value }));
            edit(`schedule.${field}`);
          }} />
        </fieldset>
        <EditorActions onCancel={() => { if (discard()) onCancel(); }} pending={pending}
          canSubmit={!locked} button="Kiểm tra và tạo" />
      </form>
      {confirm && (
        <ModalDialog title="Tạo đợt đánh giá?" busy={pending} onClose={() => setConfirm(undefined)}
          footer={(
            <>
              <button type="button" className={secondary} disabled={pending}
                onClick={() => setConfirm(undefined)}>Tiếp tục nhập</button>
              <button type="button" className={primary} disabled={pending}
                onClick={() => void send({ key: crypto.randomUUID(), body: confirm })}>
                {pending ? 'Đang tạo…' : 'Xác nhận tạo'}
              </button>
            </>
          )}>
          <div className={styles.confirmation}>
            <strong>{confirm.roundCode} · {confirm.title}</strong>
            <p>{semester?.label}</p>
            <p>{template?.label}</p>
          </div>
        </ModalDialog>
      )}
    </>
  );
}

function EditorActions({ onCancel, pending, canSubmit, button }: {
  onCancel: () => void;
  pending: boolean;
  canSubmit: boolean;
  button: string;
}) {
  return (
    <div className={styles.actions}>
      <button type="button" className={secondary} onClick={onCancel} disabled={pending}>Quay lại</button>
      {canSubmit && <button type="submit" className={primary} disabled={pending}>{button}</button>}
      {pending && <span className={styles.hint} role="status">Đang xử lý…</span>}
    </div>
  );
}

type PatchState = 'ready' | 'reload' | 'review' | 'blocked';

function usePatch<T, Body>({
  snapshot, read, write, canWrite, onSaved, onReadback, dirty,
}: {
  snapshot: Tagged<T>;
  read: (signal: AbortSignal) => Promise<Tagged<T>>;
  write: (tag: string, body: Body) => Promise<Tagged<T>>;
  canWrite: (detail: Tagged<T>) => boolean;
  onSaved: (saved: Tagged<T>) => void;
  onReadback: () => void;
  dirty: boolean;
}) {
  const [baseline, setBaseline] = useState(snapshot);
  const [latest, setLatest] = useState<Tagged<T>>();
  const [state, setState] = useState<PatchState>('ready');
  const [issue, setIssue] = useState<Issue>();
  const [pending, setPending] = useState(false);
  const [saved, setSaved] = useState<Tagged<T>>();
  const busy = useRef(false);
  const controller = useRef<AbortController>(null);
  const { active, form, notice, focusIssue } = useEditorLifetime();
  const discard = useDirtyGuard(!saved && (pending || dirty || state === 'reload' || state === 'review'));
  useEffect(() => () => controller.current?.abort(), []);
  useEffect(() => {
    if (state === 'review') {
      notice.current?.focus();
    } else if (state === 'ready' && baseline !== snapshot) {
      focusFirstField(form.current);
    }
  }, [state, baseline, snapshot, form, notice]);
  useEffect(() => {
    if (saved) {
      onSaved(saved);
    }
  }, [saved, onSaved]);

  function showIssue(problem: Issue) {
    setIssue(problem);
    focusIssue();
  }

  function clearField(field: string) {
    setIssue(previous => {
      if (!previous?.fields[field]) return previous;
      const otherFields = { ...previous.fields };
      delete otherFields[field];
      return Object.keys(otherFields).length ? { ...previous, fields: otherFields } : undefined;
    });
  }

  async function reload() {
    if (busy.current || state !== 'reload') return;
    busy.current = true;
    const request = new AbortController();
    controller.current = request;
    setPending(true);
    setIssue(undefined);
    try {
      const result = await read(request.signal);
      if (active.current && !request.signal.aborted) {
        setLatest(result);
        setState('review');
        onReadback();
      }
    } catch (error) {
      if (!active.current || request.signal.aborted) return;
      showIssue(rejected(error));
      if (error instanceof ApiError && [401, 403, 404].includes(error.status)) {
        setState('blocked');
      }
    } finally {
      busy.current = false;
      if (active.current && !request.signal.aborted) setPending(false);
    }
  }

  function accept() {
    if (!latest || !canWrite(latest)) return;
    setBaseline(latest);
    setLatest(undefined);
    setState('ready');
    setIssue(undefined);
  }

  async function save(body: Body) {
    if (busy.current || state !== 'ready' || saved || !baseline.etag || !canWrite(baseline)) return;
    busy.current = true;
    setIssue(undefined);
    setPending(true);
    try {
      const result = await write(baseline.etag, body);
      if (active.current) setSaved(result);
    } catch (error) {
      if (!active.current) return;
      if (!(error instanceof ApiError) || error.status >= 500 || error.status === 408) {
        showIssue({ message: 'Chưa xác định được kết quả lưu. Đọc dữ liệu hiện hành để đối chiếu.', fields: {} });
        setState('reload');
      } else {
        showIssue(rejected(error));
        if ([401, 403, 404].includes(error.status)) {
          setState('blocked');
        } else if ([412, 428].includes(error.status)
            || ['INVALID_PRECONDITION_HEADER', 'DRL_ROUND_CHANGE_FORBIDDEN', 'DRL_CLASS_RESULT_LOCKED',
              'DRL_PERSONAL_DEADLINE_CONFLICT'].includes(error.code)) {
          setState('reload');
        }
      }
    } finally {
      busy.current = false;
      if (active.current) setPending(false);
    }
  }

  const ready = state === 'ready' && canWrite(baseline) && !saved;
  return { accept, baseline, clearField, discard, latest, issue, showIssue, pending, form, notice, reload, ready, save, state };
}

function PatchFeedback({ issue, state, pending, review, able, blockedReason, onReload, onAccept, notice }: {
  issue?: Issue;
  state: PatchState;
  pending: boolean;
  review: ReactNode;
  able: boolean;
  blockedReason?: string;
  onReload: () => void;
  onAccept: () => void;
  notice: RefObject<HTMLDivElement | null>;
}) {
  return (
    <div ref={notice} tabIndex={-1} className={styles.feedback}>
      {issue && <NoticeBanner tone="err">{issue.message}</NoticeBanner>}
      {state === 'reload' && (
        <button type="button" className={secondary} disabled={pending} onClick={onReload}>
          {pending ? 'Đang đọc…' : 'Đọc lại dữ liệu'}
        </button>
      )}
      {state === 'review' && (
        <div className={styles.review}>
          <h3>Dữ liệu hiện hành</h3>
          {review}
          <p>{able ? 'Đối chiếu với phần bạn đang nhập trước khi tiếp tục.'
            : blockedReason ?? 'Bản hiện hành chỉ cho phép xem.'}</p>
          {able && <button type="button" className={secondary} onClick={onAccept}>Dùng phiên bản mới</button>}
        </div>
      )}
    </div>
  );
}

function ScheduleReadout({ schedule }: { schedule?: Schedule }) {
  if (!schedule) return null;
  return (
    <dl className={styles.readout}>
      {scheduleKeys.map(field => (
        <div key={field}><dt>{scheduleFields[field]}</dt><dd>{displayVietnamTime(schedule[field], true)}</dd></div>
      ))}
    </dl>
  );
}

export function ScheduleEditor({ client, snapshot, onCancel, onSaved, onReadback }: CommonProps & {
  snapshot: Tagged<RoundDetail>;
  onReadback: () => void;
  onSaved: (detail: Tagged<RoundDetail>) => void;
}) {
  const [draft, setDraft] = useState(() => snapshot.data.schedule
    ? programmaticInput(snapshot.data.schedule) : blankSchedule);
  const [reason, setReason] = useState('');
  const [dirty, setDirty] = useState(false);
  const id = snapshot.data.roundId;
  const canWrite = (detail: Tagged<RoundDetail>) =>
    !!detail.etag && !!detail.data.schedule && detail.data.allowedActions.includes('update');
  const editor = usePatch({
    snapshot, dirty, onSaved, onReadback, canWrite, read: signal => getRound(client, id, signal),
    write: (tag, body: { schedule: Schedule; reason: string }) => patchSchedule(client, id, tag, body),
  });
  const { issue, latest, baseline } = editor;

  function accept() {
    if (!baseline.data.schedule || !latest?.data.schedule) return;
    const before = programmaticInput(baseline.data.schedule);
    const after = programmaticInput(latest.data.schedule);
    const next = { ...draft };
    for (const field of scheduleKeys) {
      if (sameLocalTime(draft[field], before[field])) {
        next[field] = after[field];
      }
    }
    setDraft(next);
    editor.accept();
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (editor.pending || !editor.ready) return;
    const fields: FieldIssues = {};
    const schedule = validateSchedule(draft, baseline.data.schedule, fields);
    if (!validReason(reason)) fields.reason = reasonIssue;
    if (Object.keys(fields).length || !schedule) {
      editor.showIssue({ message: invalid, fields });
      return;
    }
    void editor.save({ schedule, reason: reason.trim() });
  }

  return (
    <form ref={editor.form} aria-label="Chỉnh lịch đánh giá" className={styles.editor} noValidate onSubmit={submit}>
      <PatchFeedback issue={issue} state={editor.state} pending={editor.pending} notice={editor.notice}
        review={<ScheduleReadout schedule={latest?.data.schedule} />} able={!!latest && canWrite(latest)}
        blockedReason={latest?.data.status === 'PUBLISHED' ? 'Đợt đã công bố. Lịch hiện hành chỉ cho phép xem.' : undefined}
        onReload={() => void editor.reload()} onAccept={accept} />
      <p className={styles.hint}>Khi đã bắt đầu chấm cấp lớp, chỉ có thể kéo dài hạn chấm.</p>
      <fieldset className={styles.fields} disabled={editor.pending || !editor.ready}>
        <ScheduleFields draft={draft} issues={issue?.fields ?? {}} onChange={(field, value) => {
          setDraft(previous => ({ ...previous, [field]: value }));
          setDirty(true);
          editor.clearField(`schedule.${field}`);
        }} />
        <ReasonField value={reason} issue={issue?.fields.reason} onChange={value => {
          setReason(value);
          setDirty(true);
          editor.clearField('reason');
        }} />
      </fieldset>
      <EditorActions onCancel={() => { if (editor.discard()) onCancel(); }} pending={editor.pending}
        canSubmit={editor.ready} button="Lưu lịch" />
    </form>
  );
}

export function DeadlineEditor({ client, snapshot, mode, onCancel, onSaved, onReadback }: CommonProps & {
  snapshot: Tagged<DeadlineDetail>;
  onReadback: () => void;
  mode: DeadlineAction;
  onSaved: (detail: Tagged<DeadlineDetail>) => void;
}) {
  const [localDeadline, setLocalDeadline] = useState(() => snapshot.data.extendedSelfDeadline
    ? toVietnamInput(snapshot.data.extendedSelfDeadline) : '');
  const [reason, setReason] = useState('');
  const [dirty, setDirty] = useState(false);
  const revoke = mode === 'revokeDeadline';
  const canWrite = (detail: Tagged<DeadlineDetail>) => {
    const actions = detail.data.allowedActions;
    return !!detail.etag && (revoke ? actions.includes('revokeDeadline')
      : actions.includes('grantDeadline') || actions.includes('updateDeadline'));
  };
  const { roundId, ballotId } = snapshot.data;
  const editor = usePatch({
    snapshot, dirty, onSaved, onReadback, canWrite, read: signal => getDeadline(client, roundId, ballotId, signal),
    write: (tag, body: { extendedSelfDeadline: string | null; reason: string }) =>
      patchDeadline(client, roundId, ballotId, tag, body),
  });
  const { issue, latest, baseline } = editor;

  function accept() {
    if (!latest || !canWrite(latest)) return;
    const original = baseline.data.extendedSelfDeadline;
    if (!revoke && sameLocalTime(localDeadline, original ? toVietnamInput(original) : '')) {
      setLocalDeadline(latest.data.extendedSelfDeadline ? toVietnamInput(latest.data.extendedSelfDeadline) : '');
    }
    editor.accept();
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (editor.pending || !editor.ready) return;
    const fields: FieldIssues = {};
    const original = baseline.data.extendedSelfDeadline;
    let value = null;
    if (!revoke) {
      value = original && sameLocalTime(localDeadline, toVietnamInput(original)) ? original : fromVietnamInput(localDeadline);
      if (!value) fields.extendedSelfDeadline = 'Nhập ngày và giờ hợp lệ theo giờ Việt Nam.';
    }
    if (!validReason(reason)) fields.reason = reasonIssue;
    if (Object.keys(fields).length) {
      editor.showIssue({ message: invalid, fields });
      return;
    }
    void editor.save({ extendedSelfDeadline: value, reason: reason.trim() });
  }

  return (
    <form ref={editor.form} aria-label="Điều chỉnh hạn cá nhân" className={styles.editor} noValidate onSubmit={submit}>
      <PatchFeedback issue={issue} state={editor.state} pending={editor.pending} notice={editor.notice}
        review={latest && <DeadlineReadout detail={latest.data} />} able={!!latest && canWrite(latest)}
        blockedReason={latest ? deadlineBlockedReason(latest.data, revoke) : undefined}
        onReload={() => void editor.reload()} onAccept={accept} />
      <DeadlineReadout detail={baseline.data} />
      <fieldset className={styles.fields} disabled={editor.pending || !editor.ready}>
        {revoke ? <p>Hủy hạn riêng sẽ áp dụng lại hạn chung cho phiếu này.</p> : (
          <InputField label="Hạn tự đánh giá riêng" type="datetime-local"
            step={needsSubMinuteStep(localDeadline) ? '0.001' : undefined}
            name="extendedSelfDeadline" value={localDeadline} issue={issue?.fields.extendedSelfDeadline}
            onChange={event => {
              setLocalDeadline(event.target.value);
              setDirty(true);
              editor.clearField('extendedSelfDeadline');
            }} required />
        )}
        <ReasonField value={reason} issue={issue?.fields.reason} onChange={value => {
          setReason(value);
          setDirty(true);
          editor.clearField('reason');
        }} />
      </fieldset>
      <EditorActions onCancel={() => { if (editor.discard()) onCancel(); }} pending={editor.pending}
        canSubmit={editor.ready} button={revoke ? 'Xác nhận hủy hạn' : 'Lưu hạn'} />
    </form>
  );
}

function deadlineBlockedReason(detail: DeadlineDetail, revoke: boolean) {
  if (detail.classLockedAt) return 'Lớp đã chốt điểm. Hạn cá nhân chỉ cho phép xem.';
  if (detail.selfConfirmed) return 'Sinh viên đã xác nhận tự đánh giá. Hạn cá nhân chỉ cho phép xem.';
  if (revoke && !detail.extendedSelfDeadline) return 'Hạn riêng đã được hủy. Hạn chung hiện áp dụng cho phiếu này.';
  return undefined;
}

function DeadlineReadout({ detail }: { detail: DeadlineDetail }) {
  return (
    <dl className={styles.readout}>
      <div><dt>Hạn chung</dt><dd>{displayVietnamTime(detail.commonSelfDeadline, true)}</dd></div>
      <div><dt>Hạn riêng hiện tại</dt><dd>{detail.extendedSelfDeadline ? displayVietnamTime(detail.extendedSelfDeadline, true) : 'Chưa cấp'}</dd></div>
      <div><dt>Hạn chấm cấp lớp</dt><dd>{displayVietnamTime(detail.classDeadline, true)}</dd></div>
    </dl>
  );
}
