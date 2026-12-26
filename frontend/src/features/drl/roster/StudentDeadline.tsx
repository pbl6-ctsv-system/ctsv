import { collectPages } from '../shared/collectPages';
import { useCallback, useId, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getDeadline, listDeadlines, patchDeadline, type DeadlineItem } from '../api/rounds';
import type { BallotItem } from '../api/roster';
import { parseRoundWriteError } from '../rounds/roundErrors';
import { compareUtc, formatVnDateTime, localInput, timeLimitIssue, vnInputToUtc } from '../shared/roundTime';
import { DateTimeField } from '../shared/DateTimeField';
import { useDrlRead } from '../shared/useDrlRead';
import form from '../shared/DrlForm.module.css';
import styles from './RosterSections.module.css';

export function useClassDeadlines(client: AuthClient, roundId: string, classRoundId?: string) {
  const load = useCallback(async (signal: AbortSignal) => {
    const items = await collectPages(page => listDeadlines(client, roundId, { classRoundId, page, size: 100 }, signal),
      { signal, key: item => item.ballotId });
    return new Map(items.map(item => [item.ballotId, item]));
  }, [client, roundId, classRoundId]);
  return useDrlRead(load, !!classRoundId);
}

interface Props {
  client: AuthClient;
  roundId: string;
  student: BallotItem;
  initial?: DeadlineItem;
  single?: boolean;
  compact?: boolean;
  classStartAt?: string;
  onSaved: (item: DeadlineItem) => void;
}

export function StudentDeadline({ client, roundId, student, initial, single, compact, classStartAt, onSaved }: Props) {
  const [notice, setNotice] = useState('');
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
  const label = !item ? 'Xem hạn' : !item.extendedSelfDeadline ? 'Gia hạn'
    : item.allowedActions.includes('updateDeadline') ? 'Điều chỉnh hạn' : 'Hủy gia hạn';
  return <span className={compact ? styles.personalDeadline : undefined}>
    {notice && <small role="status">{notice}</small>}
    <small className={item?.selfConfirmed ? styles.confirmed : undefined}>
      {item?.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'}
    </small>
    {item && (!compact || item.extendedSelfDeadline) && <small>{item.extendedSelfDeadline ? (Date.parse(item.extendedSelfDeadline) <= Date.now() ? 'Hạn riêng đã hết' : 'Hạn riêng') : 'Hạn tự đánh giá'} · {formatVnDateTime(item.effectiveSelfDeadline)}</small>}
    {item?.classLockedAt ? !compact && <small>Lớp đã chốt điểm</small>
      : !item?.selfConfirmed && (!item || canChange) && <button type="button" className={styles.link} onClick={() => {
          setNotice('');
          read.retry();
          setOpen(true);
        }}>
        {label}
      </button>}
    {open && (detail
      ? <DeadlineDialog classStartAt={classStartAt} client={client} item={detail} onClose={() => { onSaved(detail); setOpen(false); }}
          onSaved={saved => { onSaved(saved); setNotice(saved.extendedSelfDeadline ? 'Đã lưu hạn riêng.' : 'Đã hủy gia hạn.'); setOpen(false); }} onReload={read.retry} />
      : <ModalDialog title="Hạn tự đánh giá" onClose={() => setOpen(false)}>
          <StatePanel loading={read.loading} error={read.error} onRetry={read.retry} />
        </ModalDialog>)}
  </span>;
}

function DeadlineDialog({ client, classStartAt, item, onClose, onSaved, onReload }: {
  client: AuthClient; classStartAt?: string; item: DeadlineItem; onClose: () => void;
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
    if (!revoke && deadlineIssue(utc, item)) {
      setFailure('Hạn đã qua. Chọn thời điểm mới.');
      return;
    }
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
    {canRevoke && canSet && !recheck && <button type="button" className={kit.btn} disabled={busy}
      onClick={() => { setRevoke(!revoke); setReason(''); setFailure(''); }}>{revoke ? 'Quay lại' : 'Hủy gia hạn'}</button>}
    <button type="button" className={kit.btn} disabled={busy} onClick={onClose}>Đóng</button>
    {recheck ? <button type="button" className={kit.btn} onClick={onReload}>Đọc lại hạn</button>
      : (canSet || canRevoke) && <button type="button" className={`${kit.btn} ${revoke ? kit.btnDanger : kit.btnPrimary}`}
          disabled={!valid || busy} onClick={save}>{busy ? 'Đang lưu…' : revoke ? 'Xác nhận hủy hạn' : 'Lưu hạn'}</button>}
  </>}>
    <div className={form.formStack}>
      <div><strong>{item.studentName}</strong> · {item.studentCode} · {item.evaluationClassName}</div>
      <div>Hạn chung · {formatVnDateTime(item.commonSelfDeadline)}<br />
        Hạn chấm của lớp · {formatVnDateTime(item.classDeadline)}
        {item.extendedSelfDeadline && <><br />Hạn riêng · {formatVnDateTime(item.extendedSelfDeadline)}</>}
      </div>
      {!canSet && !canRevoke ? <div>{item.selfConfirmed ? 'Sinh viên đã xác nhận.' : item.classLockedAt
        ? 'Lớp đã chốt điểm.' : 'Không thể thay đổi hạn của phiếu này.'}</div> : <>
        {revoke && Date.parse(item.commonSelfDeadline) <= Date.now() && <strong>Hạn chung đã qua. Sinh viên sẽ không thể tiếp tục tự đánh giá khi hủy gia hạn.</strong>}
        {!revoke && !issue && utc && item.extendedSelfDeadline && compareUtc(utc, item.extendedSelfDeadline) < 0 &&
          <strong>Thao tác này sẽ rút ngắn hạn riêng của sinh viên.</strong>}
        <DeadlineFields classStartAt={classStartAt} classDeadline={item.classDeadline} originalUtc={item.extendedSelfDeadline ?? undefined} commonSelfDeadline={item.commonSelfDeadline} disabled={busy || recheck} revoke={revoke}
          time={time} setTime={value => { setTime(value); setFailure(''); }} issue={issue} reason={reason} setReason={setReason} />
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
    ? 'Chọn hạn khác hạn hiện tại.' : timeLimitIssue(utc, { afterNow: true });
}

export function DeadlineFields({ classStartAt, classDeadline, originalUtc, commonSelfDeadline, disabled, revoke, time, setTime, issue, reason, setReason }: {
  classStartAt?: string; classDeadline: string; originalUtc?: string; commonSelfDeadline: string; disabled: boolean; revoke?: boolean;
  time: string; setTime: (value: string) => void; issue: string;
  reason: string; setReason: (value: string) => void;
}) {
  const id = useId();
  const proposed = !revoke && !issue && vnInputToUtc(localInput(time), originalUtc);
  const shortReason = reason.length > 0 && reason.trim().length < 5;
  return <>
    {revoke ? <div>Hủy gia hạn sẽ đưa phiếu về hạn chung {formatVnDateTime(commonSelfDeadline)}.</div>
      : <div className={form.field}>
          <label htmlFor={id + '-time'}>Hạn mới (giờ Việt Nam)</label>
          <DateTimeField id={id + '-time'} label="Hạn mới (giờ Việt Nam)" pickerLabel="Chọn lịch gia hạn"
            value={time} onChange={setTime} disabled={disabled} issue={issue} originalUtc={originalUtc}
            min={commonSelfDeadline} minExclusive max={classDeadline} afterNow monthHint={formatVnDateTime(commonSelfDeadline)}
            hint="Chọn thời điểm sau giờ hiện tại và hạn chung, tối đa đến hạn chấm của lớp." />
        </div>}
    {proposed && classStartAt && compareUtc(proposed, classStartAt) > 0 &&
      <small>Lớp trưởng phải chờ sinh viên xác nhận trước khi chấm phiếu trong thời gian gia hạn.</small>}
    <div className={form.field}>
      <label htmlFor={id + '-reason'}>Lý do</label>
      <textarea id={id + '-reason'} value={reason} rows={3} maxLength={500} disabled={disabled}
        aria-invalid={shortReason} aria-describedby={shortReason ? id + '-reason-error' : undefined}
        placeholder="Nhập từ 5 đến 500 ký tự" onChange={event => setReason(event.target.value)} />
      {shortReason && <span id={id + '-reason-error'} className={form.fieldError}>Nhập ít nhất 5 ký tự.</span>}
    </div>
  </>;
}
