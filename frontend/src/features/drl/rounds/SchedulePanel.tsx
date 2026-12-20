import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import {
  deleteDraftRound, editDraftRound, patchRoundSchedule, type TaggedRound, type RoundDetail, type RoundSchedule,
} from '../api/rounds';
import { focusFirstErrorField, omitErrorField } from '../shared/formErrors';
import { compareUtc, formatVnDateTime } from '../shared/roundTime';
import { parseRoundWriteError } from './roundErrors';
import { checkSchedule, displaySchedule } from './roundPresentation';
import { ROUND_FIELDS, RoundFields, TIMES, TIME_KEYS } from './RoundFields';
import form from '../shared/DrlForm.module.css';
import styles from './RoundFields.module.css';

interface Props {
  client: AuthClient;
  tagged: TaggedRound;
  canManage: boolean;
  canDelete?: boolean;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onSaved: (saved: TaggedRound) => void;
  onDeleted: (round: RoundDetail) => void;
  onReload: () => void;
}

type Confirmation = { kind: 'delete' } | { kind: 'schedule'; schedule: RoundSchedule };

function sameInfo(before: RoundDetail, after: RoundDetail) {
  return before.status === after.status && before.title === after.title
    && TIME_KEYS.every(key => before.schedule?.[key] === after.schedule?.[key]);
}

export function SchedulePanel({
  client, tagged, canManage, canDelete = true, onDirtyChange, onBusyChange, onSaved, onDeleted, onReload,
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
  const [failure, setFailure] = useState<string>();
  const [conflict, setConflict] = useState(false);
  const [busy, setBusy] = useState(false);
  const [deleted, setDeleted] = useState(false);
  const sent = useRef(false);
  const baseline = displaySchedule(base.schedule);
  const dirty = title !== base.title || TIME_KEYS.some(key => schedule[key] !== baseline[key]);
  const stale = conflict || (dirty && !sameInfo(base, detail));
  const writable = canManage && detail.status !== 'PUBLISHED' && Boolean(etag && detail.schedule)
    && detail.allowedActions.includes('update');
  const deletable = writable && canDelete && detail.status === 'DRAFT' && detail.allowedActions.includes('delete');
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
    setConflict(false);
    setConfirmation(undefined);
    setReason('');
  }

  useEffect(() => {
    // A roster commit renews the tag, but must never replace an unsaved schedule.
    if (!dirty && base !== detail) reset(detail);
  }, [base, detail, dirty]);

  function invalid(issues: Record<string, string>) {
    setErrors(issues);
    requestAnimationFrame(() => {
      if (issues.reason) document.getElementById(reasonId)?.focus();
      else focusFirstErrorField(formRef.current, issues);
    });
  }

  async function save(action: 'delete' | 'schedule' | 'draft', proposed?: RoundSchedule) {
    if (!etag || !writable || stale || sent.current || (action === 'delete' && !deletable)) return;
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
        await deleteDraftRound(client, detail.roundId, etag, note);
        reset(detail);
        setDeleted(true);
      } else if (proposed) {
        const saved = action === 'draft'
          ? await editDraftRound(client, detail.roundId, etag, {
              title: title.trim().normalize('NFC').replace(/\s+/gu, ' '), schedule: proposed,
            })
          : await patchRoundSchedule(client, detail.roundId, etag, { schedule: proposed, reason: note });
        reset(saved.detail);
        onSaved(saved);
      }
    } catch (cause) {
      const parsed = parseRoundWriteError(cause, ROUND_FIELDS);
      setConflict(parsed.stale);
      setFailure(parsed.message);
      if (!parsed.fields.reason) setConfirmation(undefined);
      invalid(parsed.fields);
    } finally {
      sent.current = false;
      setBusy(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!dirty || busy || stale || !writable || !detail.schedule) return;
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
      {(stale || failure) && <NoticeBanner tone="err" action={stale ? (
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => { reset(detail); onReload(); }}>Tải lại</button>
      ) : undefined}>{stale ? 'Đợt đánh giá đã thay đổi. Tải lại để thay nội dung đang sửa bằng dữ liệu mới nhất.' : failure}</NoticeBanner>}
      <RoundFields title={title} detail={detail} schedule={schedule} locked={locked}
        disabled={busy} readOnly={!writable} canPreview={canManage} errors={errors}
        onTitle={v => { setTitle(v); clear('title'); }}
        onTime={(key, value) => { setSchedule(s => ({ ...s, [key]: value })); clear('schedule.' + key); }} />
      {writable && <div className={form.formActions}>
        {deletable && <button type="button" className={`${kit.btn} ${kit.btnDangerGhost} ${styles.remove}`}
          disabled={busy || stale} onClick={() => { setReason(''); setConfirmation({ kind: 'delete' }); }}>Xóa đợt</button>}
        <button type="button" disabled={busy || !dirty} className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => reset(detail)}>Đặt lại</button>
        <button type="submit" disabled={!dirty || busy || stale} className={`${kit.btn} ${kit.btnPrimary}`}>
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
          disabled={busy || stale}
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
