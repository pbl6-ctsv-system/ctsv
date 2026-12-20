import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import {
  deleteDraftRound, editDraftRound, patchRoundSchedule, type TaggedRound, type RoundDetail, type RoundSchedule,
} from '../api/rounds';
import { focusFirstErrorField, omitErrorField } from '../shared/formErrors';
import { compareUtc, formatVnDateTime } from '../shared/roundTime';
import { parseRoundWriteError, type ParsedWriteError } from './roundErrors';
import { checkSchedule, displaySchedule } from './roundPresentation';
import { ROUND_FIELDS, RoundFields, TIMES, TIME_KEYS } from './RoundFields';
import form from '../shared/DrlForm.module.css';
import styles from './RoundFields.module.css';

interface Props {
  client: AuthClient;
  tagged: TaggedRound;
  canManage: boolean;
  refreshFailed: boolean;
  canDelete?: boolean;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onSaved: (saved: TaggedRound) => void;
  onDeleted: (round: RoundDetail) => void;
  onReload: () => Promise<TaggedRound | undefined>;
}

type Confirmation = { kind: 'delete' } | { kind: 'schedule'; schedule: RoundSchedule };

export function SchedulePanel({
  client, tagged, canManage, canDelete = true, refreshFailed, onDirtyChange, onBusyChange, onSaved, onDeleted, onReload,
}: Props) {
  const { detail, etag } = tagged;
  const formRef = useRef<HTMLFormElement>(null);
  const reasonId = useId();
  const [base, setBase] = useState(detail);
  const [title, setTitle] = useState(detail.title);
  const [schedule, setSchedule] = useState(() => displaySchedule(detail.schedule));
  const [confirmation, setConfirmation] = useState<Confirmation>();
  const [reason, setReason] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState<ParsedWriteError>();
  const [busy, setBusy] = useState(false);
  const [deleted, setDeleted] = useState(false);
  const sent = useRef(false);
  const baseline = displaySchedule(base.schedule);
  const dirty = title !== base.title || TIME_KEYS.some(key => schedule[key] !== baseline[key]);
  const stale = failure?.stale || failure?.uncertain || (dirty && base.scheduleTag !== detail.scheduleTag);
  const needsReload = stale || refreshFailed;
  const writable = canManage && detail.status !== 'PUBLISHED' && Boolean(detail.scheduleTag && detail.schedule)
    && detail.allowedActions.includes('update');
  const deletable = writable && canDelete && !!etag && detail.status === 'DRAFT' && detail.allowedActions.includes('delete');
  const locked = detail.status === 'OPEN' && !!detail.schedule && Date.parse(detail.schedule.classStartAt) <= Date.now();
  const deleting = confirmation?.kind === 'delete';

  useLayoutEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);
  useLayoutEffect(() => onBusyChange(busy), [busy, onBusyChange]);
  useEffect(() => {
    if (deleted) onDeleted(detail);
  }, [deleted, detail, onDeleted]);

  function reset(next: RoundDetail) {
    setBase(next);
    setTitle(next.title);
    setSchedule(displaySchedule(next.schedule));
    setErrors({});
    setFailure(undefined);
    setConfirmation(undefined);
    setReason('');
  }

  useEffect(() => {
    // A roster refresh may change the detail ETag without touching the schedule.
    if (!dirty && base !== detail) reset(detail);
  }, [base, detail, dirty]);

  async function reload() {
    if (busy) return;
    setBusy(true);
    try {
      const latest = await onReload();
      if (latest && stale) reset(latest.detail);
    } finally {
      setBusy(false);
    }
  }

  function invalid(issues: Record<string, string>) {
    setErrors(issues);
    requestAnimationFrame(() => {
      if (issues.reason) document.getElementById(reasonId)?.focus();
      else focusFirstErrorField(formRef.current, issues);
    });
  }

  async function save(action: 'delete' | 'schedule' | 'draft', proposed?: RoundSchedule) {
    if (!writable || needsReload || sent.current) return;
    const note = reason.trim();
    if (action !== 'draft' && (note.length < 5 || note.length > 500)) {
      invalid({ reason: 'Nhập lý do từ 5 đến 500 ký tự.' });
      return;
    }
    sent.current = true;
    setBusy(true);
    setFailure(undefined);
    setErrors({});
    try {
      if (action === 'delete') {
        if (!deletable || !etag) return;
        await deleteDraftRound(client, detail.roundId, etag, note);
        reset(detail);
        setDeleted(true);
      } else if (proposed) {
        const saved = action === 'draft'
          ? await editDraftRound(client, base, {
              title: title.trim().normalize('NFC').replace(/\s+/gu, ' '), schedule: proposed,
            })
          : await patchRoundSchedule(client, base, { schedule: proposed, reason: note });
        reset(saved.detail);
        onSaved(saved);
      }
    } catch (cause) {
      const parsed = parseRoundWriteError(cause, ROUND_FIELDS);
      setFailure(parsed);
      if (!parsed.fields.reason) setConfirmation(undefined);
      invalid(parsed.fields);
    } finally {
      sent.current = false;
      setBusy(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!dirty || busy || needsReload || !writable || !detail.schedule) return;
    const { errors: issues, utc } = checkSchedule(schedule, detail.schedule);
    if (!title.trim()) issues.title = 'Nhập tên đợt đánh giá.';
    if (utc && locked) {
      if (TIME_KEYS.slice(0, 3).some(key => utc[key] !== detail.schedule?.[key])) {
        issues['schedule.classDeadline'] = 'Ba mốc đầu đã khóa. Đặt lại để chỉ kéo dài hạn kết thúc của lớp.';
      } else if (compareUtc(utc.classDeadline, detail.schedule.classDeadline) < 0) {
        issues['schedule.classDeadline'] = 'Chỉ có thể kéo dài hạn kết thúc của lớp.';
      }
    }
    setFailure(undefined);
    if (Object.keys(issues).length || !utc) return invalid(issues);
    if (TIME_KEYS.every(key => utc[key] === detail.schedule?.[key]) && title.trim() === detail.title) {
      reset(detail);
      return;
    }
    if (detail.status === 'DRAFT') void save('draft', utc);
    else {
      setErrors({});
      setReason('');
      setConfirmation({ kind: 'schedule', schedule: utc });
    }
  }

  const clear = (key: string) => setErrors(prev => omitErrorField(prev, key));
  function dismiss() {
    setConfirmation(undefined);
    setReason('');
    clear('reason');
  }
  return <div className={styles.page}>
    <form ref={formRef} className={form.formStack} onSubmit={submit} noValidate>
      {(needsReload || failure) && <NoticeBanner tone="err" action={needsReload ? (
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
          disabled={busy} onClick={() => void reload()}>Tải lại</button>
      ) : undefined}>
        {refreshFailed ? 'Chưa cập nhật được thông tin đợt. Hãy tải lại trước khi tiếp tục.'
          : failure?.uncertain ? 'Chưa xác minh được kết quả. Tải lại để kiểm tra dữ liệu đã lưu.'
          : failure?.message ?? 'Đợt đánh giá đã thay đổi.'}
        {stale && dirty && ' Tải lại thành công sẽ thay nội dung đang sửa bằng dữ liệu mới nhất.'}
      </NoticeBanner>}
      <RoundFields title={title} detail={detail} schedule={schedule} locked={locked}
        disabled={busy} readOnly={!writable} canPreview={canManage} errors={errors}
        onTitle={v => { setTitle(v); clear('title'); }}
        onTime={(key, value) => { setSchedule(s => ({ ...s, [key]: value })); clear('schedule.' + key); }} />
      {writable && <div className={form.formActions}>
        {deletable && <button type="button" className={`${kit.btn} ${kit.btnDangerGhost} ${styles.remove}`}
          disabled={busy || needsReload} onClick={() => { setReason(''); setConfirmation({ kind: 'delete' }); }}>Xóa đợt</button>}
        <button type="button" disabled={busy || !dirty || stale} className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => reset(detail)}>Đặt lại</button>
        <button type="submit" disabled={!dirty || busy || needsReload} className={`${kit.btn} ${kit.btnPrimary}`}>
          {busy && !confirmation ? 'Đang lưu…' : 'Lưu thay đổi'}
        </button>
      </div>}
    </form>
    {confirmation && <ModalDialog title={deleting ? 'Xóa đợt đã lập?' : 'Xác nhận điều chỉnh lịch'}
      busy={busy} onClose={dismiss} footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} disabled={busy} onClick={dismiss}>
          {deleting ? 'Hủy' : 'Quay lại'}
        </button>
        <button type="button" className={`${kit.btn} ${deleting ? kit.btnDanger : kit.btnPrimary}`}
          disabled={busy || needsReload}
          onClick={() => confirmation.kind === 'delete' ? void save('delete') : void save('schedule', confirmation.schedule)}>
          {deleting ? 'Xóa đợt' : 'Xác nhận thay đổi'}
        </button>
      </>}>
      <div className={form.formStack}>
        {confirmation.kind === 'delete' ? <strong className={styles.longName}>{detail.title}</strong>
          : TIME_KEYS.filter(key => detail.schedule?.[key] !== confirmation.schedule[key]).map(key => (
            <div key={key}>
              <strong>{TIMES[key]}</strong>
              <div className={styles.diff}>
                {formatVnDateTime(detail.schedule?.[key])}<Icon name="arrow" size={16} />
                {formatVnDateTime(confirmation.schedule[key])}
              </div>
            </div>
          ))}
        <div className={form.field}>
          <label htmlFor={reasonId}>{deleting ? 'Lý do xóa đợt' : 'Lý do điều chỉnh'} <span className={form.requiredMark}>*</span></label>
          <textarea id={reasonId} name="reason" value={reason} required disabled={busy} maxLength={500} rows={3}
            aria-invalid={Boolean(errors.reason)} aria-describedby={errors.reason ? reasonId + '-error' : undefined}
            onChange={e => { setReason(e.target.value); clear('reason'); }} />
          {errors.reason && <p id={reasonId + '-error'} className={form.fieldError}>{errors.reason}</p>}
        </div>
      </div>
    </ModalDialog>}
  </div>;
}
