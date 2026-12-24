import { useLayoutEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, kitStyles as kit } from '../../../shared/ui/kit';
import { bulkDeadline, type BulkDeadlineResult, type RoundSchedule } from '../api/rounds';
import { parseRoundWriteError } from '../rounds/roundErrors';
import { localInput } from '../rounds/roundPresentation';
import { formatVnDateTime, vnInputToUtc } from '../shared/roundTime';
import { DeadlineFields, deadlineIssue } from './StudentDeadline';
import form from '../shared/DrlForm.module.css';
import styles from './RosterSections.module.css';

const count = (value: number) => value.toLocaleString('vi-VN');

export function BulkDeadlineDialog({ client, roundId, schedule, ballotIds, onBusyChange, onClose }: {
  client: AuthClient;
  roundId: string;
  schedule: RoundSchedule;
  ballotIds: string[];
  onBusyChange: (busy: boolean) => void;
  onClose: (done: boolean) => void;
}) {
  const [time, setTime] = useState('');
  const [reason, setReason] = useState('');
  const [result, setResult] = useState<BulkDeadlineResult>();
  const [failure, setFailure] = useState('');
  const [phase, setPhase] = useState<'edit' | 'preview' | 'uncertain' | 'done'>('edit');
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  const summary = useRef<HTMLDivElement>(null);
  const utc = vnInputToUtc(localInput(time));
  const issue = deadlineIssue(utc, schedule);
  const done = phase === 'done';
  const apply = phase === 'preview';
  const enabled = !issue && reason.trim().length >= 5 && (!apply || !!result?.eligibleCount);

  useLayoutEffect(() => {
    if (result || failure) summary.current?.scrollIntoView({ block: 'nearest' });
  }, [result, failure]);

  function edit() {
    setResult(undefined);
    setFailure('');
    setPhase('edit');
  }

  async function submit() {
    if (pending.current || !enabled || !utc || done) return;
    pending.current = true;
    setBusy(true);
    onBusyChange(true);
    setFailure('');
    try {
      const outcome = await bulkDeadline(client, roundId,
        { ballotIds, extendedSelfDeadline: utc, reason: reason.trim() }, apply ? 'apply' : 'preview');
      setResult(outcome);
      setPhase(apply ? 'done' : 'preview');
    } catch (error) {
      const parsed = parseRoundWriteError(error, new Set());
      setResult(undefined);
      if (apply && parsed.uncertain) {
        setPhase('uncertain');
        setFailure('Chưa xác định được kết quả lưu. Kiểm tra lại chỉ xem trước những phiếu còn đủ điều kiện.');
      } else {
        if (apply) setPhase('edit');
        setFailure(parsed.message);
      }
    } finally {
      pending.current = false;
      setBusy(false);
      onBusyChange(false);
    }
  }

  return <ModalDialog title="Gia hạn tự đánh giá" busy={busy} onClose={() => onClose(done)} footer={<>
    <button type="button" className={kit.btn} disabled={busy} onClick={() => onClose(done)}>
      {done ? 'Đóng' : 'Quay lại'}
    </button>
    {!done && <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={busy || !enabled} onClick={submit}>
      {busy ? 'Đang xử lý…' : apply ? 'Xác nhận gia hạn' : phase === 'uncertain' ? 'Kiểm tra lại' : 'Xem trước'}
    </button>}
  </>}>
    <div className={form.formStack}>
      {done && result ? <strong role="status">Đã gia hạn {count(result.updatedCount)} SV đến {formatVnDateTime(utc)}</strong> : <>
        <div><strong>Đã chọn {count(ballotIds.length)} SV</strong>
          <div>Hạn chung · {formatVnDateTime(schedule.commonSelfDeadline)}</div>
          <div>Hạn chấm của lớp · {formatVnDateTime(schedule.classDeadline)}</div>
        </div>
        <DeadlineFields commonSelfDeadline={schedule.commonSelfDeadline} disabled={busy || phase === 'uncertain'}
          time={time} setTime={value => { edit(); setTime(value); }} issue={issue}
          reason={reason} setReason={value => { edit(); setReason(value); }} />
      </>}
      {result && <div ref={summary} aria-live="polite">
        <dl className={styles.deadlineCounts}>
          <dt>Đủ điều kiện</dt><dd>{count(result.eligibleCount)}</dd>
          <dt>Đã xác nhận</dt><dd>{count(result.confirmedCount)}</dd>
          <dt>Lớp đã chốt</dt><dd>{count(result.lockedCount)}</dd>
          <dt>Đã có hạn bằng hoặc muộn hơn</dt><dd>{count(result.unchangedCount)}</dd>
        </dl>
        {!done && <div className={styles.muted}>{result.eligibleCount
          ? 'Hệ thống sẽ kiểm tra lại từng phiếu khi lưu.' : 'Không còn phiếu nào cần gia hạn.'}</div>}
      </div>}
      {failure && <div ref={summary} role="alert" className={form.fieldError}>{failure}</div>}
    </div>
  </ModalDialog>;
}
