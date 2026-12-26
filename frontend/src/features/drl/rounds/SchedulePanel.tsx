import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import { useDeadlinePassed } from './useDeadlinePassed';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import {
  deleteDraftRound, editDraftRound, patchRoundSchedule, type TaggedRound, type RoundDetail, type RoundSchedule,
} from '../api/rounds';
import { focusFirstErrorField, omitErrorField } from '../shared/formErrors';
import { compareUtc, formatVnDateTime } from '../shared/roundTime';
import { parseRoundWriteError, type ParsedWriteError } from './roundErrors';
import { checkSchedule, displaySchedule, normalizeRoundTitle } from './roundPresentation';
import { clearTimeErrors, ROUND_FIELDS, RoundFields, TIMES, TIME_KEYS } from './RoundFields';
import form from '../shared/DrlForm.module.css';
import styles from './RoundFields.module.css';

interface Props {
  client: AuthClient;
  tagged: TaggedRound;
  canManage: boolean;
  refreshFailed: boolean;
  canDelete?: boolean;
  onRoster: () => void;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  onSaved: (saved: TaggedRound) => void;
  onDeleted: (round: RoundDetail) => void;
  onReload: () => Promise<TaggedRound | undefined>;
}

type Confirmation = { kind: 'delete' } | { kind: 'schedule'; schedule: RoundSchedule };

function impact(current: RoundSchedule, next: RoundSchedule, ended: boolean) {
  const warnings: string[] = [];
  for (const key of ['commonSelfDeadline', 'classDeadline'] as const) {
    if (current[key] === next[key]) continue;
    const stage = key === 'classDeadline' ? 'đánh giá cấp lớp' : 'tự đánh giá';
    const past = Date.parse(next[key]) <= Date.now();
    if (past) warnings.push('Hạn ' + stage + ' mới đã qua. Giai đoạn này sẽ không còn mở sau khi lưu.');
    else if (compareUtc(next[key], current[key]) < 0) warnings.push('Thời gian ' + stage + ' sẽ bị rút ngắn.');
    else if (key === 'classDeadline' && ended) warnings.push('Các lớp đã chốt điểm vẫn giữ nguyên kết quả.');
  }
  return warnings.join(' ');
}

export function SchedulePanel({
  client, tagged, canManage, canDelete = true, refreshFailed, onRoster, onDirtyChange, onBusyChange, onSaved, onDeleted, onReload,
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
  const draft = detail.status === 'DRAFT';
  const name = normalizeRoundTitle(title);
  const dirty = name !== normalizeRoundTitle(base.title) || TIME_KEYS.some(key => schedule[key] !== baseline[key]);
  const stale = failure?.stale || failure?.uncertain || (dirty && base.scheduleTag !== detail.scheduleTag);
  const needsReload = stale || refreshFailed;
  const writable = canManage && detail.status !== 'PUBLISHED' && Boolean(detail.scheduleTag && detail.schedule)
    && detail.allowedActions.includes('update');
  const deletable = draft && writable && canDelete && !dirty && !!etag && detail.allowedActions.includes('delete');
  const open = detail.status === 'OPEN';
  const savedSchedule = open ? detail.schedule : undefined;
  const start = savedSchedule ? Date.parse(savedSchedule.classStartAt) : 0;
  const started = useDeadlinePassed(start);
  const ended = useDeadlinePassed(savedSchedule ? Date.parse(savedSchedule.classDeadline) : 0);
  const locked = !!savedSchedule && started;
  const invalidated = locked && TIME_KEYS.slice(0, 3).some(key => schedule[key] !== baseline[key]);
  const warning = savedSchedule && confirmation?.kind === 'schedule' ? impact(savedSchedule, confirmation.schedule, ended) : '';
  const [deadlineConflict, setDeadlineConflict] = useState(false);
  useEffect(() => {
    if (confirmation) document.getElementById(reasonId)?.focus();
  }, [confirmation, reasonId]);
  const deleting = confirmation?.kind === 'delete';

  useLayoutEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);
  useLayoutEffect(() => onBusyChange(busy), [busy, onBusyChange]);
  useEffect(() => {
    if (deleted) onDeleted(detail);
  }, [deleted, detail, onDeleted]);

  function reset(next: RoundDetail) {
    setDeadlineConflict(false);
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
    if (action === 'schedule' && proposed && savedSchedule && Date.now() >= start &&
        TIME_KEYS.slice(0, 3).some(key => proposed[key] !== savedSchedule[key])) {
      setConfirmation(undefined);
      return;
    }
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
              title: name, schedule: proposed,
            })
          : await patchRoundSchedule(client, base, { schedule: proposed, reason: note });
        reset(saved.detail);
        onSaved(saved);
      }
    } catch (cause) {
      const parsed = parseRoundWriteError(cause, ROUND_FIELDS);
      if (action === 'schedule' && cause instanceof ApiError) {
        setDeadlineConflict(cause.code === 'DRL_PERSONAL_DEADLINE_CONFLICT' && /hạn riêng/i.test(parsed.message));
        if (cause.code === 'DRL_ROUND_CHANGE_FORBIDDEN') {
          setConfirmation(undefined);
          const latest = await onReload();
          if (latest?.detail.status === 'PUBLISHED') {
            reset(latest.detail);
            return;
          }
        }
      }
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
    if (draft && !title.trim()) issues.title = 'Nhập tên đợt đánh giá.';
    if (utc && locked) {
      if (invalidated) return;
      if (compareUtc(utc.classDeadline, detail.schedule.classDeadline) < 0) {
        issues['schedule.classDeadline'] = 'Chỉ có thể kéo dài hạn kết thúc của lớp.';
      }
    }
    setFailure(undefined);
    if (Object.keys(issues).length || !utc) return invalid(issues);
    if (TIME_KEYS.every(key => utc[key] === detail.schedule?.[key]) && name === detail.title) {
      reset(detail);
      return;
    }
    if (detail.status === 'DRAFT') void save('draft', utc);
    else {
      setErrors({});
      setConfirmation({ kind: 'schedule', schedule: utc });
    }
  }

  const clear = (key: string) => setErrors(prev => omitErrorField(prev, key));
  function dismiss() {
    setConfirmation(undefined);
    if (deleting) setReason('');
    clear('reason');
  }
  return <div className={styles.settings}>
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
      {failure && deadlineConflict && canManage && !needsReload &&
        <button type="button" className={kit.btn} onClick={onRoster}>Xem Danh sách xét →</button>}
      {invalidated && <NoticeBanner tone="warn">Ba mốc đầu đã khóa. Chọn Đặt lại để khôi phục lịch đã lưu.</NoticeBanner>}
      <RoundFields classEnded={ended} title={title} detail={detail} schedule={schedule} locked={locked}
        disabled={busy} readOnly={!writable} canPreview={canManage} errors={errors}
        onTitle={v => { setTitle(v); clear('title'); }}
        onTime={(key, value) => {
          setSchedule(s => ({ ...s, [key]: value }));
          setErrors(prev => clearTimeErrors(prev, key));
        }} />
      {deletable && <div className={styles.remove}>
        <button type="button" className={`${kit.btn} ${kit.btnDangerGhost}`}
          disabled={busy || needsReload} onClick={() => { setReason(''); setConfirmation({ kind: 'delete' }); }}>
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true">
            <path d="M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7" />
          </svg>
          Xóa đợt
        </button>
      </div>}
      {writable && dirty && <div className={form.formActions + ' ' + styles.saveBar}>
        <span>Có thay đổi chưa lưu</span>
        <button type="button" disabled={busy || !dirty || stale} className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => reset(detail)}>Đặt lại</button>
        <button type="submit" disabled={invalidated || busy || needsReload} className={`${kit.btn} ${kit.btnPrimary}`}>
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
          disabled={busy || needsReload || invalidated}
          onClick={() => confirmation.kind === 'delete' ? void save('delete') : void save('schedule', confirmation.schedule)}>
          {deleting ? 'Xóa đợt' : 'Xác nhận thay đổi'}
        </button>
      </>}>
      <div className={form.formStack}>
        {confirmation.kind === 'delete' ? <>
          <strong className={styles.longName}>{detail.title}</strong>
          <span>Sau khi xóa, bạn có thể tạo đợt mới cho học kỳ này.</span>
        </>
          : TIME_KEYS.filter(key => detail.schedule?.[key] !== confirmation.schedule[key]).map(key => (
            <div key={key}>
              <strong>{TIMES[key]}</strong>
              <div className={styles.diff}>
                {formatVnDateTime(detail.schedule?.[key])}<Icon name="arrow" size={16} />
                <strong>{formatVnDateTime(confirmation.schedule[key])}</strong>
              </div>
            </div>
          ))}
        {invalidated ? <NoticeBanner tone="warn">Đã bắt đầu đánh giá cấp lớp. Quay lại để kiểm tra lịch.</NoticeBanner>
          : warning && <NoticeBanner tone="warn">{warning}</NoticeBanner>}
        <div className={form.field}>
          <label htmlFor={reasonId}>{deleting ? 'Lý do xóa đợt' : 'Lý do điều chỉnh'} <span className={form.requiredMark}>*</span></label>
          <textarea id={reasonId} name="reason" value={reason} required disabled={busy} maxLength={500} rows={3}
            aria-invalid={Boolean(errors.reason)} aria-describedby={errors.reason ? reasonId + '-error' : undefined}
            onChange={e => { setReason(e.target.value); clear('reason'); }} />
          {reason.length >= 450 && <small>{reason.length}/500</small>}
          {errors.reason && <p id={reasonId + '-error'} className={form.fieldError}>{errors.reason}</p>}
        </div>
      </div>
    </ModalDialog>}
  </div>;
}
