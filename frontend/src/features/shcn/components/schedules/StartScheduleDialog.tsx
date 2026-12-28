import { useEffect, useRef, useState } from 'react';
import type { ScheduleMode } from '../../types/schedules';
import { scheduleError } from '../../model/schedule.mjs';
import { useScheduleDialogGuard } from '../../hooks/useScheduleDialogGuard';
import { Banner, Button, Modal } from '../../ui';
import styles from './RoundSchedule.module.css';

export function StartScheduleDialog({
  enabled,
  submit,
  close,
}: {
  enabled: boolean;
  submit: (mode: ScheduleMode) => Promise<unknown>;
  close: () => void;
}) {
  const [mode, setMode] = useState<ScheduleMode>('XEP_LAI_TOAN_BO'),
    [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const guard = useScheduleDialogGuard(mode !== 'XEP_LAI_TOAN_BO', busy),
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
    latch.current = true;
    setBusy(true);
    setError('');
    try {
      await submit(mode);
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
      title="Chạy tự động xếp lịch hàng loạt"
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
          <Button
            variant="primary"
            icon="calendar-check"
            disabled={busy || !enabled}
            onClick={() => void send()}
          >
            {busy ? 'Đang gửi…' : 'Bắt đầu xếp lịch'}
          </Button>
        </>
      }
    >
      <p>
        Hệ thống ưu tiên tiết của đợt trên toàn bộ khung ngày, sau đó mới tìm tiết trống khác. Lớp trực tiếp
        được xếp thêm phòng.
      </p>
      <fieldset className={styles.scopeOptions} disabled={busy || !enabled}>
        <legend>Phạm vi xếp lịch</legend>
        <label className={styles.scopeOption}>
          <input
            type="radio"
            name="schedule-mode"
            checked={mode === 'XEP_LAI_TOAN_BO'}
            onChange={() => setMode('XEP_LAI_TOAN_BO')}
          />
          <span>
            <strong>Xếp lại toàn bộ</strong>
            <small>Xóa lịch và nhả phòng hiện có của tất cả lớp trong đợt rồi xếp lại.</small>
          </span>
        </label>
        <label className={styles.scopeOption}>
          <input
            type="radio"
            name="schedule-mode"
            checked={mode === 'CHI_LOP_CHUA_XEP'}
            onChange={() => setMode('CHI_LOP_CHUA_XEP')}
          />
          <span>
            <strong>Chỉ xếp các lớp chưa xếp</strong>
            <small>Chỉ xử lý lớp ở trạng thái Chưa xếp lịch; giữ nguyên các lịch còn lại.</small>
          </span>
        </label>
      </fieldset>
      {error && (
        <Banner tone="danger" title="Chưa thể chạy xếp lịch">
          {error}
        </Banner>
      )}
    </Modal>
  );
}
