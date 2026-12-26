import { fmt as format } from '../shared/display';
import { useCallback, useEffect, useId, useMemo, useRef, useState, type FormEvent, type RefObject } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  checkRosterEdit, checkSelection, commitRoster, commitRosterEdit, getRosterReceipt, listAssignmentChoices,
  type AdvisorScope, type AssignmentRole, type ClassAssignmentInput, type CommitRosterPayload, type CommitRosterResult,
  type FacultyAssignmentInput, type RosterCheck, type RosterEdit, type RosterEditCheck,
  type RosterOption, type RosterReceipt, type RosterSelection,
} from '../api/roster';
import type { RoundDetail, RoundScope } from '../api/rounds';
import { AssignmentPicker } from '../shared/AssignmentPicker';
import { focusFirstErrorField, omitErrorField, toStatePanelError } from '../shared/formErrors';
import { useDrlRead } from '../shared/useDrlRead';
import { scope, skippedReasons } from './draftReview';
import { parseRosterWriteError, rosterErrorMessage } from './rosterErrors';
import formStyles from '../shared/DrlForm.module.css';
import styles from './RosterConfirmDialog.module.css';

type SavedScope = Pick<RoundScope, 'studentCount' | 'classCount' | 'facultyCount'>;

export interface RosterReviewSession {
  scope?: string;
  request?: { key: string; details: string };
  choices?: Record<string, RosterOption | undefined>;
  advisorScopes?: Record<string, AdvisorScope>;
}

interface Props {
  client: AuthClient;
  round: RoundDetail;
  savedScope: SavedScope;
  session: RefObject<RosterReviewSession>;
  review: RosterEdit | RosterSelection;
  onClose: () => void;
  onReloadRound: () => void;
  onCommitted: (receipt: RosterReceipt, replayed: boolean, cleared?: boolean) => void;
  onWindowClosed: () => void;
  onBusyChange: (busy: boolean) => void;
  onReload: () => void;
}

type Command =
  | { key: string; payload: CommitRosterPayload }
  | { key: string; edit: RosterEdit; changeToken: string };

interface Vacancy {
  facultyId: string;
  role: AssignmentRole;
  scopeId: string;
  field: string;
  label: string;
  suggested?: RosterOption | null;
}

function openPositions(data: RosterCheck): Vacancy[] {
  const positions: Vacancy[] = [];
  for (const item of data.facultyScopes) {
    if (item.facultyRoundId !== null) continue;
    positions.push({
      facultyId: item.facultyId, role: 'REPRESENTATIVE', scopeId: item.facultyId, label: `Đại diện Khoa · ${item.name || 'Khoa mới'}`,
      field: `facultyAssignments.${item.facultyId}.representativeStaffId`, suggested: item.suggestedRepresentative,
    });
  }
  for (const item of data.classScopes) {
    if (item.classRoundId !== null) continue;
    const scopeId = item.evaluationClassId;
    const name = item.name || 'Lớp mới';
    positions.push(
      { facultyId: item.facultyId, role: 'LEADER', scopeId, label: `Lớp trưởng · ${name}`,
        field: `classAssignments.${scopeId}.leaderStudentId`, suggested: item.suggestedLeader },
      { facultyId: item.facultyId, role: 'ADVISOR', scopeId, label: `GVCN · ${name}`,
        field: `classAssignments.${scopeId}.advisorStaffId`, suggested: item.suggestedAdvisor },
    );
  }
  return positions;
}

function NewScope({ classes, faculties }: { classes: number; faculties: number }) {
  return classes > 0 ? <>
    <dt>Phạm vi mới</dt><dd>{classes} lớp{faculties > 0 && ` · ${faculties} Khoa`}</dd>
  </> : null;
}

function EditSummary({ data, current, edit }: { data: RosterEditCheck; current: SavedScope; edit: RosterEdit }) {
  const { removedClasses, removedFaculties, studentCount } = data;
  const skipped = edit.addStudentIds.length - data.addedCount;
  if (!studentCount) return <>
    <strong>Toàn bộ {format(data.removedCount)} sinh viên sẽ bị gỡ khỏi đợt.</strong>
    <NoticeBanner tone="warn">
      Phân công của {format(removedClasses.length)} lớp và {format(removedFaculties.length)} Khoa cũng sẽ bị gỡ.
    </NoticeBanner>
    <p className={styles.hint}>Đợt đánh giá, biểu mẫu và lịch vẫn được giữ nguyên.</p>
  </>;
  const newScope = data.addedCount > 0 && !data.removedCount &&
    current.studentCount + data.addedCount === studentCount && data.classCount > current.classCount;
  const classNames = removedClasses.map(c => c.name || 'Lớp chưa có tên').join(', ');
  return <>
    <dl className={styles.facts}>
      {data.addedCount > 0 && <><dt>Bổ sung</dt><dd>+{format(data.addedCount)} SV</dd></>}
      {data.removedCount > 0 && <><dt>Gỡ khỏi đợt</dt><dd>−{format(data.removedCount)} SV</dd></>}
      {newScope &&
        <NewScope classes={data.classCount - current.classCount} faculties={data.facultyCount - current.facultyCount} />}
      <dt className={styles.total}>Sau khi lưu</dt><dd>{scope(studentCount, data.classCount, data.facultyCount)}</dd>
    </dl>
    {newScope && <p className={styles.hint}>Hệ thống sẽ tạo phân công mặc định cho phạm vi mới.</p>}
    {skipped > 0 && <NoticeBanner tone="info">Bỏ qua {format(skipped)} sinh viên đã có trong đợt.</NoticeBanner>}
    {removedClasses.length > 0 && <>
      <NoticeBanner tone="warn">
        Sẽ gỡ phân công của {format(removedClasses.length)} lớp
        {removedFaculties.length > 0 && ` và ${format(removedFaculties.length)} Khoa`} không còn sinh viên.
      </NoticeBanner>
      <div className={styles.removals}>
        {!!removedFaculties.length && <p>{removedFaculties.map(f => f.name || 'Khoa chưa có tên').join(', ')}</p>}
        {removedClasses.length <= 5 ? <p>{classNames}</p> : <details>
          <summary>Xem {format(removedClasses.length)} lớp bị ảnh hưởng</summary>
          <p>{classNames}</p>
        </details>}
      </div>
    </>}
  </>;
}

function AdditionSummary({ data, open, current }: { data: RosterCheck; open: boolean; current: SavedScope }) {
  const newClasses = data.classScopes.filter(c => !c.classRoundId).length;
  const newFaculties = data.facultyScopes.filter(f => !f.facultyRoundId).length;
  return <>
    <dl className={styles.facts}>
      {open ? <>
        <dt>Bổ sung</dt><dd>+{format(data.eligibleCount)} sinh viên</dd>
        <NewScope classes={newClasses} faculties={newFaculties} />
        <dt>Sau khi lưu</dt>
        <dd>{scope(current.studentCount + data.eligibleCount, current.classCount + newClasses,
          current.facultyCount + newFaculties)}</dd>
      </> : <>
        <dt>Phạm vi xét</dt><dd>{scope(data.eligibleCount, data.classScopes.length, data.facultyScopes.length)}</dd>
      </>}
    </dl>
    {data.skippedCount > 0 && <NoticeBanner tone="warn">
        {format(data.skippedCount)} trong {format(data.consideredCount)} SV đã chọn sẽ được bỏ qua.
        {skippedReasons(data.skippedByReason).map(reason => <span key={reason} className={styles.reason}>{reason}</span>)}
    </NoticeBanner>}
    {!data.eligibleCount ? <NoticeBanner tone="info">Không có sinh viên đủ điều kiện để thêm.</NoticeBanner>
      : !open && <p className={styles.hint}>
        Hệ thống sẽ tạo phân công mặc định cho các lớp và Khoa trong danh sách.
        {' '}Sau khi lưu, bạn sẽ chuyển đến tab Phân công để kiểm tra người phụ trách.
      </p>}
  </>;
}

export function RosterConfirmDialog({
  client, round, savedScope, session, review, onClose, onReloadRound,
  onCommitted, onWindowClosed, onBusyChange, onReload,
}: Props) {
  const formId = useId();
  const form = useRef<HTMLFormElement>(null);
  const sending = useRef(false);
  const mounted = useRef(true);
  const receiptRequest = useRef<AbortController | null>(null);
  const open = round.status === 'OPEN';
  const [choices, setChoices] = useState<Record<string, RosterOption | undefined>>(() => session.current.choices ?? {});
  const [advisorScopes, setAdvisorScopes] = useState<Record<string, AdvisorScope>>(() => session.current.advisorScopes ?? {});
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [banner, setBanner] = useState<{ tone: 'info' | 'warn' | 'err'; text: string }>();
  const [pending, setPending] = useState<Command>();
  const [leaving, setLeaving] = useState(false);
  const recoveryFocus = useRef<HTMLButtonElement>(null);
  const [canRetry, setCanRetry] = useState(false);
  const [busy, setBusy] = useState(false);
  const [conflict, setConflict] = useState<'scope' | 'round' | 'closed'>();
  const edit = 'mode' in review ? undefined : review;
  const load = useCallback(async (signal: AbortSignal) => 'mode' in review
    ? checkSelection(client, round.roundId, review, signal)
    : checkRosterEdit(client, round.roundId, review, signal), [client, round.roundId, review]);
  const preview = useDrlRead(load);
  const checked = preview.data && 'eligibleCount' in preview.data ? preview.data : undefined;
  const reviewed = preview.data && 'removedCount' in preview.data ? preview.data : undefined;
  const empty = reviewed?.studentCount === 0;
  const positions = useMemo(() => open && checked ? openPositions(checked) : [], [open, checked]);
  const readFailure = preview.error && parseRosterWriteError(preview.error, false);
  const changed = conflict === 'scope' || (edit && readFailure?.scopeChanged);
  const roundChanged = conflict === 'round' || readFailure?.code === 'DRL_ROUND_CHANGE_FORBIDDEN';
  const unavailable = conflict === 'closed' || readFailure?.windowClosed || roundChanged;
  const locked = busy || !!pending || unavailable || !!changed;
  const canSave = !locked && (reviewed || checked?.eligibleCount);
  const selected = (v: Vacancy) => Object.hasOwn(choices, v.field) ? choices[v.field] : v.suggested;
  const missing = positions.filter(p => !selected(p)).length;
  const byFaculty = useMemo(() => {
    const groups = new Map<string, Vacancy[]>();
    for (const position of positions) {
      const rows = groups.get(position.facultyId) ?? [];
      rows.push(position);
      groups.set(position.facultyId, rows);
    }
    return groups;
  }, [positions]);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      receiptRequest.current?.abort();
    };
  }, []);

  useEffect(() => {
    if (readFailure?.windowClosed) onWindowClosed();
  }, [readFailure?.windowClosed, onWindowClosed]);

  useEffect(() => {
    if (!busy && !preview.loading && Object.keys(errors).length) focusFirstErrorField(form.current, errors);
  }, [errors, busy, preview.loading]);

  useEffect(() => {
    if (pending && !busy) recoveryFocus.current?.focus();
  }, [pending, busy, leaving]);

  function markBusy(value: boolean) {
    sending.current = value;
    setBusy(value);
    onBusyChange(value);
  }

  function close() {
    session.current = { ...session.current, choices, advisorScopes };
    onClose();
  }

  function requestKey(details: string) {
    // The reviewed impact can change without changing the command's identity.
    const prior = session.current.request;
    if (prior?.details === details) return prior.key;
    const key = crypto.randomUUID();
    session.current.request = { key, details };
    return key;
  }

  async function send(command: Command) {
    if (sending.current) return;
    markBusy(true);
    setErrors({});
    setCanRetry(false);
    let result: CommitRosterResult;
    try {
      result = 'edit' in command
        ? await commitRosterEdit(client, round.roundId, command.key, command.edit, command.changeToken)
        : await commitRoster(client, round.roundId, command.key, command.payload);
    } catch (error) {
      if (!mounted.current) return;
      const parsed = parseRosterWriteError(error);
      if (parsed.code === 'IDEMPOTENCY_KEY_REUSED') session.current.request = undefined;
      setPending(parsed.uncertain ? command : undefined);
      setBanner({ tone: parsed.uncertain || parsed.scopeChanged ? 'warn' : 'err', text: parsed.message });
      if (parsed.uncertain) return;
      setErrors(parsed.fields);
      if (parsed.windowClosed) {
        setConflict('closed');
        onWindowClosed();
      } else if (parsed.code === 'DRL_ROUND_CHANGE_FORBIDDEN') {
        setConflict('round');
      } else if (edit && parsed.scopeChanged) {
        setConflict('scope');
      } else if (parsed.scopeChanged || parsed.code === 'DRL_ROSTER_ASSIGNMENT_REQUIRED'
        || Object.keys(parsed.fields).some(key => /^(class|faculty)Assignments\./.test(key)
          && !positions.some(p => p.field === key))) {
        preview.retry();
      }
      return;
    } finally {
      if (mounted.current) markBusy(false);
    }
    // The workspace can unmount this dialog synchronously when the first save advances to assignments.
    if (mounted.current) onCommitted(result.receipt, result.replayed, empty);
  }

  async function verifyReceipt() {
    if (!pending || sending.current) return;
    markBusy(true);
    setCanRetry(false);
    const request = new AbortController();
    receiptRequest.current = request;
    let receipt: RosterReceipt | null;
    try {
      receipt = await getRosterReceipt(client, round.roundId, pending.key, request.signal,
        'edit' in pending ? 'EDIT_DRAFT' : undefined);
      if (request.signal.aborted) return;
      if (!receipt) {
        setBanner({ tone: 'info', text: 'Chưa tìm thấy biên nhận. Bạn có thể thử lại cùng yêu cầu.' });
        setCanRetry(true);
      }
    } catch (error) {
      if (!request.signal.aborted) setBanner({ tone: 'warn', text: rosterErrorMessage(error) });
      return;
    } finally {
      if (mounted.current) markBusy(false);
    }
    if (mounted.current && receipt) onCommitted(receipt, true, empty);
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!canSave || sending.current) return;
    if (reviewed && edit) {
      void send({ key: requestKey(edit.reason ?? ''), changeToken: reviewed.changeToken, edit });
      return;
    }
    if (!('mode' in review) || !checked) return;
    const fields: Record<string, string> = {};
    const facultyAssignments: Record<string, FacultyAssignmentInput> = {};
    const classAssignments: Record<string, ClassAssignmentInput> = {};
    for (const p of positions) {
      const person = selected(p);
      if (!person) {
        fields[p.field] = 'Vui lòng chọn người phụ trách.';
      } else if (p.role === 'REPRESENTATIVE') {
        facultyAssignments[p.scopeId] = { representativeStaffId: person.id };
      } else {
        const row = classAssignments[p.scopeId] ??= { leaderStudentId: null, advisorStaffId: null };
        if (p.role === 'LEADER') row.leaderStudentId = person.id;
        else row.advisorStaffId = person.id;
      }
    }
    if (Object.keys(fields).length) {
      setErrors(fields);
      return;
    }
    const details = JSON.stringify(positions.map(p => `${p.field}:${selected(p)?.id}`).sort());
    void send({ key: requestKey(details), payload: { selection: review, classAssignments, facultyAssignments } });
  }

  function renderPosition(p: Vacancy) {
    return <AssignmentPicker key={p.field} label={p.label} fieldName={p.field} role={p.role}
      locked={locked} value={selected(p) ?? undefined} error={errors[p.field]} formatError={rosterErrorMessage}
      advisorScope={p.role === 'ADVISOR' ? advisorScopes[p.field] ?? 'MANAGING_FACULTY' : undefined}
      onAdvisorScopeChange={scope => setAdvisorScopes(prev => ({ ...prev, [p.field]: scope }))}
      loadKey={`${round.roundId}:${p.field}`}
      loadOptions={(params, signal) => listAssignmentChoices(client, round.roundId,
        { role: p.role, scopeId: p.scopeId, ...params }, signal)}
      onSelect={option => {
        setChoices(prev => ({ ...prev, [p.field]: option }));
        setErrors(prev => omitErrorField(prev, p.field));
      }}
    />;
  }

  const title = empty ? 'Làm trống danh sách xét?' : open ? 'Xác nhận bổ sung sinh viên'
    : edit ? 'Xác nhận điều chỉnh danh sách' : 'Xác nhận lưu danh sách xét';
  return <ModalDialog title={title} size={positions.length ? 'lg' : 'md'} busy={busy || !!pending} onClose={close}
    footer={pending ? leaving ? <>
      <button ref={recoveryFocus} type="button" className={`${kit.btn} ${kit.btnSecondary}`}
        onClick={() => setLeaving(false)}>Ở lại</button>
      <button type="button" className={`${kit.btn} ${kit.btnDanger}`} onClick={onReloadRound}>
        Đã hiểu, tải lại danh sách
      </button>
    </> : (
      <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} disabled={busy}
        onClick={() => setLeaving(true)}>Rời xác nhận</button>
    ) : <>
      {missing > 0 && <button type="button" className={kit.btn} disabled={locked} onClick={() => {
        const first = positions.find(p => !selected(p));
        if (first) focusFirstErrorField(form.current, { [first.field]: 'Chọn người phụ trách' });
      }}>Còn thiếu {missing} vị trí</button>}
      <button type="button" className={kit.btn} disabled={busy} onClick={close}>Quay lại</button>
      {roundChanged ? (
        <button className={`${kit.btn} ${kit.btnPrimary}`} type="button" onClick={onReloadRound}>Tải lại đợt</button>
      ) : changed ? (
        <button className={`${kit.btn} ${kit.btnPrimary}`} type="button" onClick={onReload}>Tải lại danh sách</button>
      ) : !unavailable && (
        <button className={`${kit.btn} ${empty ? kit.btnDanger : kit.btnPrimary}`} form={formId} type="submit" disabled={!canSave || missing > 0}>
          {busy ? 'Đang lưu…' : empty ? 'Làm trống danh sách' : open ? 'Bổ sung ' + format(checked?.eligibleCount ?? 0) + ' sinh viên' : 'Xác nhận lưu'}
        </button>
      )}
    </>}>
    {leaving ? <NoticeBanner tone="warn">
      Rời xác nhận không hủy yêu cầu đã gửi. Máy chủ có thể đã lưu hoặc vẫn đang xử lý.
      Lựa chọn tạm sẽ bị bỏ. Hãy kiểm tra danh sách đã lưu trước khi thực hiện thay đổi khác.
    </NoticeBanner> : <form ref={form} id={formId} className={formStyles.formStack} noValidate onSubmit={submit}>
      {banner && <NoticeBanner tone={banner.tone} action={pending && (
        <div className={formStyles.bannerActions}>
          <button ref={recoveryFocus} type="button" className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
            disabled={busy} onClick={verifyReceipt}>Kiểm tra biên nhận</button>
          <button type="button" className={`${kit.btn} ${kit.btnPrimary} ${kit.btnCompact}`}
            disabled={busy || !canRetry} onClick={() => void send(pending)}>Thử lại cùng yêu cầu</button>
        </div>
      )}>{banner.text}</NoticeBanner>}
      {!open && <strong className={styles.round}>{round.title}</strong>}
      {preview.loading && (open ? <StatePanel loading /> : <span role="status">Đang kiểm tra danh sách…</span>)}
      {preview.error && <StatePanel error={toStatePanelError(preview.error, rosterErrorMessage)}
        onRetry={changed || unavailable ? undefined : preview.retry} />}
      {reviewed && edit && <EditSummary data={reviewed} current={savedScope} edit={edit} />}
      {checked && <AdditionSummary data={checked} open={open} current={savedScope} />}
      {positions.length > 0 && <section className={styles.positions}>
        <h3>Phân công cho phạm vi mới</h3>
        {Array.from(byFaculty, ([facultyId, vacancies]) => <div key={facultyId} className={styles.faculty}>
          <strong>{checked?.facultyScopes.find(f => f.facultyId === facultyId)?.name || 'Khoa ' + facultyId}</strong>
          {vacancies.map(position => <div key={position.field}
            className={position.role === 'REPRESENTATIVE' ? styles.wide : undefined}>
            {renderPosition(position)}
          </div>)}
        </div>)}
      </section>}
      {open && !!checked?.eligibleCount &&
        <NoticeBanner tone="warn">Không thể loại bỏ sinh viên sau khi bổ sung vào đợt đang mở.</NoticeBanner>}
    </form>}
  </ModalDialog>;
}
