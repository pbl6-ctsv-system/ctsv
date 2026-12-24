import { useCallback, useId, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getDeadline, listDeadlines, patchDeadline, type DeadlineItem } from '../api/rounds';
import type { BallotItem } from '../api/roster';
import { parseRoundWriteError } from '../rounds/roundErrors';
import { compareUtc, formatVnDateTime, vnInputToUtc } from '../shared/roundTime';
import { DatePicker } from '../rounds/RoundFields';
import { formatEntry, localInput } from '../rounds/roundPresentation';
import fields from '../rounds/RoundFields.module.css';
import { useDrlRead } from '../shared/useDrlRead';
import form from '../shared/DrlForm.module.css';
import styles from './RosterSections.module.css';

export function useClassDeadlines(client: AuthClient, roundId: string, classRoundId?: string) {
  const load = useCallback(async (signal: AbortSignal) => {
    const byBallot = new Map<string, DeadlineItem>();
    for (let page = 0; !signal.aborted; page++) {
      const result = await listDeadlines(client, roundId, { classRoundId, page, size: 100 }, signal);
      for (const item of result.items) byBallot.set(item.ballotId, item);
      if (page + 1 >= result.page.totalPages || !result.items.length) break;
    }
    return byBallot;
  }, [client, roundId, classRoundId]);
  return useDrlRead(load, !!classRoundId);
}

interface Props {
  client: AuthClient;
  roundId: string;
  student: BallotItem;
  initial?: DeadlineItem;
  single?: boolean;
  onSaved: (item: DeadlineItem) => void;
}

export function StudentDeadline({ client, roundId, student, initial, single, onSaved }: Props) {
  const [open, setOpen] = useState(false);
  const { ballotId, studentId, classRoundId } = student;
  const load = useCallback(async (signal: AbortSignal) => {
    const item = await getDeadline(client, roundId, ballotId, signal);
    if (item.studentId !== studentId || item.classRoundId !== classRoundId) throw new Error('Phiếu không khớp sinh viên.');
    return item;
  }, [client, roundId, ballotId, studentId, classRoundId]);
  const read = useDrlRead(load, open || (!!single && !initial));
  const detail = read.data;
  const item = detail ?? initial;
  const canChange = item?.allowedActions.some(action =>
    ['grantDeadline', 'updateDeadline', 'revokeDeadline'].includes(action));
  return <>
    <small className={item?.selfConfirmed ? styles.confirmed : undefined}>
      {item?.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'}
    </small>
    {item && <small>{item.extendedSelfDeadline ? 'Hạn bổ sung' : 'Hạn tự đánh giá'} · {formatVnDateTime(item.effectiveSelfDeadline)}</small>}
    {item?.classLockedAt ? <small>Lớp đã chốt điểm</small>
      : !item?.selfConfirmed && (!item || canChange) && <button type="button" className={styles.link} onClick={() => {
          read.retry();
          setOpen(true);
        }}>
        {!item ? 'Xem hạn tự đánh giá' : item.extendedSelfDeadline ? 'Điều chỉnh hạn' : 'Gia hạn'}
      </button>}
    {open && (detail
      ? <DeadlineDialog client={client} item={detail} onClose={() => { onSaved(detail); setOpen(false); }}
          onSaved={saved => { onSaved(saved); setOpen(false); }} onReload={read.retry} />
      : <ModalDialog title="Hạn tự đánh giá" onClose={() => setOpen(false)}>
          <StatePanel loading={read.loading} error={read.error} onRetry={read.retry} />
        </ModalDialog>)}
  </>;
}

function DeadlineDialog({ client, item, onClose, onSaved, onReload }: {
  client: AuthClient; item: DeadlineItem; onClose: () => void;
  onSaved: (saved: DeadlineItem) => void; onReload: () => void;
}) {
  const writing = useRef(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState('');
  const [recheck, setRecheck] = useState(false);
  const [reason, setReason] = useState('');
  const [time, setTime] = useState(formatVnDateTime(item.extendedSelfDeadline, ''));
  const editable = !item.selfConfirmed && !item.classLockedAt;
  const canSet = editable && item.allowedActions.includes(item.extendedSelfDeadline ? 'updateDeadline' : 'grantDeadline');
  const canRevoke = editable && item.allowedActions.includes('revokeDeadline');
  const [revoke, setRevoke] = useState(!canSet && canRevoke);
  const utc = revoke ? null : vnInputToUtc(localInput(time), item.extendedSelfDeadline);
  const issue = deadlineIssue(utc, item);
  const valid = reason.trim().length >= 5 && (revoke ? canRevoke : canSet && !issue);

  async function save() {
    if (writing.current || recheck || !valid) return;
    setFailure('');
    writing.current = true;
    setBusy(true);
    try {
      const saved = await patchDeadline(client, item.roundId, item.ballotId, {
        extendedSelfDeadline: utc, reason: reason.trim(),
      });
      onSaved(saved);
    } catch (error) {
      const parsed = parseRoundWriteError(error, new Set());
      setRecheck(!(error instanceof ApiError && error.status === 400));
      setFailure(parsed.uncertain ? 'Chưa xác định được kết quả lưu. Hãy đọc lại hạn trước khi tiếp tục.' : parsed.message);
    } finally {
      writing.current = false;
      setBusy(false);
    }
  }

  return <ModalDialog title="Hạn tự đánh giá" busy={busy} onClose={onClose} footer={<>
    <button type="button" className={kit.btn} disabled={busy} onClick={onClose}>Đóng</button>
    {recheck ? <button type="button" className={kit.btn} onClick={onReload}>Đọc lại hạn</button>
      : (canSet || canRevoke) && <button type="button" className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={!valid || busy} onClick={save}>{busy ? 'Đang lưu…' : revoke ? 'Xác nhận hủy' : 'Lưu hạn'}</button>}
  </>}>
    <div className={form.formStack}>
      <div><strong>{item.studentName}</strong> · {item.studentCode} · {item.evaluationClassName}</div>
      <div>Hạn chung · {formatVnDateTime(item.commonSelfDeadline)}<br />
        Hạn chấm của lớp · {formatVnDateTime(item.classDeadline)}
        {item.extendedSelfDeadline && <><br />Hạn bổ sung · {formatVnDateTime(item.extendedSelfDeadline)}</>}
      </div>
      {!canSet && !canRevoke ? <div>{item.selfConfirmed ? 'Sinh viên đã xác nhận.' : item.classLockedAt
        ? 'Lớp đã chốt điểm.' : 'Không thể thay đổi hạn của phiếu này.'}</div> : <>
        {canRevoke && canSet && <label><input type="checkbox" checked={revoke} disabled={busy || recheck}
          onChange={event => setRevoke(event.target.checked)} /> Hủy gia hạn</label>}
        <DeadlineFields commonSelfDeadline={item.commonSelfDeadline} disabled={busy || recheck} revoke={revoke}
          time={time} setTime={setTime} issue={issue} reason={reason} setReason={setReason} />
      </>}
      {failure && <div role="alert" className={form.fieldError}>{failure}</div>}
    </div>
  </ModalDialog>;
}

export function deadlineIssue(utc: string | null, limits: {
  commonSelfDeadline: string; classDeadline: string; extendedSelfDeadline?: string | null;
}) {
  if (!utc) return 'Nhập hạn mới hợp lệ.';
  if (compareUtc(utc, limits.commonSelfDeadline) <= 0) return 'Hạn mới phải sau hạn chung.';
  if (compareUtc(utc, limits.classDeadline) > 0) return 'Hạn mới không được vượt quá hạn chấm của lớp.';
  return limits.extendedSelfDeadline && compareUtc(utc, limits.extendedSelfDeadline) === 0
    ? 'Chọn hạn khác hạn hiện tại.' : '';
}

export function DeadlineFields({ commonSelfDeadline, disabled, revoke, time, setTime, issue, reason, setReason }: {
  commonSelfDeadline: string; disabled: boolean; revoke?: boolean;
  time: string; setTime: (value: string) => void; issue: string;
  reason: string; setReason: (value: string) => void;
}) {
  const id = useId();
  const [picker, setPicker] = useState<HTMLButtonElement>();
  const shortReason = reason.length > 0 && reason.trim().length < 5;
  return <>
    {revoke ? <div>Hủy gia hạn sẽ đưa phiếu về hạn chung {formatVnDateTime(commonSelfDeadline)}.</div>
      : <div className={form.field}>
          <label htmlFor={id + '-time'}>Hạn mới (giờ Việt Nam)</label>
          <div className={`${fields.date} ${styles.deadlineDate}`}>
            <input id={id + '-time'} value={time} disabled={disabled} placeholder="dd/mm/yyyy hh:mm"
              autoComplete="off" aria-invalid={!!time && !!issue} aria-describedby={id + '-hint'}
              onChange={event => setTime(formatEntry(event.target.value))} />
            <button type="button" className={kit.btn} disabled={disabled} aria-label="Chọn lịch gia hạn"
              aria-haspopup="dialog" aria-expanded={!!picker} onClick={event => setPicker(event.currentTarget)}>
              <Icon name="calendar" size={16} />
            </button>
          </div>
          {picker && <DatePicker value={time} anchor={picker} onChange={setTime} onClose={() => setPicker(undefined)} />}
          <small id={id + '-hint'} className={time && issue ? form.fieldError : styles.muted}>
            {time && issue ? issue : 'Chọn thời điểm sau giờ hiện tại và hạn chung, tối đa đến hạn chấm của lớp.'}
          </small>
        </div>}
    <div className={form.field}>
      <label htmlFor={id + '-reason'}>Lý do</label>
      <textarea id={id + '-reason'} value={reason} rows={3} maxLength={500} disabled={disabled}
        aria-invalid={shortReason} aria-describedby={shortReason ? id + '-reason-error' : undefined}
        placeholder="Nhập từ 5 đến 500 ký tự" onChange={event => setReason(event.target.value)} />
      {shortReason && <span id={id + '-reason-error'} className={form.fieldError}>Nhập ít nhất 5 ký tự.</span>}
    </div>
  </>;
}
