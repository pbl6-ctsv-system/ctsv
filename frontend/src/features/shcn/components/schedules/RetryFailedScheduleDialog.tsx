import { useEffect, useRef, useState } from 'react';
import type { RetrySchedule } from '../../types/schedules';
import { retryScheduleInput, scheduleError } from '../../model/schedule.mjs';
import { useScheduleDialogGuard } from '../../hooks/useScheduleDialogGuard';
import { Banner, Button, Input, Modal } from '../../ui';
import styles from './RoundSchedule.module.css';

export function RetryFailedScheduleDialog({
  enabled,
  submit,
  close,
}: {
  enabled: boolean;
  submit: (input: RetrySchedule) => Promise<unknown>;
  close: () => void;
}) {
  const [expanded, setExpanded] = useState(false),
    [from, setFrom] = useState(''),
    [until, setUntil] = useState(''),
    [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const guard = useScheduleDialogGuard(expanded || !!from || !!until, busy),
    latch = useRef(false),
    alive = useRef(true);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  async function send() {
    if (latch.current || !enabled) return;
    setError('');
    let input: RetrySchedule;
    try {
      input = retryScheduleInput(expanded, from, until);
    } catch (e) {
      setError(scheduleError(e));
      return;
    }
    latch.current = true;
    setBusy(true);
    try {
      await submit(input);
      if (alive.current) close();
    } catch (e) {
      if (alive.current) setError(scheduleError(e));
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  return (
    <Modal
      open
      title="Chạy lại các lớp lỗi"
      size="md"
      busy={busy}
      onClose={() => {
        if (guard()) close();
      }}
      footer={
        <>
          <Button
            disabled={busy}
            onClick={() => {
              if (guard()) close();
            }}
          >
            Đóng
          </Button>
          <Button variant="primary" icon="rotate-ccw" disabled={busy || !enabled} onClick={() => void send()}>
            {busy ? 'Đang gửi…' : 'Chạy lại các lớp lỗi'}
          </Button>
        </>
      }
    >
      <Banner title="Giữ nguyên lịch đã xếp thành công">
        Chỉ các lớp lỗi hoặc chưa xếp được đưa vào chạy lại. Phòng và lịch thành công được giữ nguyên.
      </Banner>
      <fieldset className={styles.scopeOptions} disabled={busy || !enabled}>
        <legend>Khung ngày chạy lại</legend>
        <label className={styles.scopeOption}>
          <input type="radio" name="retry-window" checked={!expanded} onChange={() => setExpanded(false)} />
          <span>
            <strong>Giữ nguyên khung ngày đối tượng</strong>
            <small>Thử lại trong khung ngày đã lưu của từng nhóm lớp.</small>
          </span>
        </label>
        <label className={styles.scopeOption}>
          <input type="radio" name="retry-window" checked={expanded} onChange={() => setExpanded(true)} />
          <span>
            <strong>Nới rộng khung ngày tạm thời</strong>
            <small>
              Ngày mới phải bao gồm khung gốc của các lớp cần chạy lại, chỉ áp dụng cho lần chạy này.
            </small>
          </span>
        </label>
        {expanded && (
          <div className={styles.formGrid}>
            <Input
              type="date"
              label="Từ ngày nới rộng"
              value={from}
              onChange={e => setFrom(e.target.value)}
            />
            <Input
              type="date"
              label="Đến ngày nới rộng"
              value={until}
              onChange={e => setUntil(e.target.value)}
            />
          </div>
        )}
      </fieldset>
      {error && (
        <Banner tone="danger" title="Chưa thể chạy lại">
          {error}
        </Banner>
      )}
    </Modal>
  );
}
