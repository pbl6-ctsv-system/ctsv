import { useEffect, useRef, useState } from 'react';
import type { SchedulesApi } from '../../api/schedules';
import type { Meeting, ManualSchedule, RoomAvailability } from '../../types/schedules';
import { scheduleError, validateManualSchedule, validateScheduleSlot } from '../../model/schedule.mjs';
import { roundDate } from '../../model/round.mjs';
import type { ScheduleFailure } from '../../hooks/useRoundSchedule';
import { useScheduleDialogGuard } from '../../hooks/useScheduleDialogGuard';
import { Badge, Banner, Button, Input, Modal, Select } from '../../ui';
import styles from './RoundSchedule.module.css';

type Draft = { ngayHop: string; tietDau: number; tietCuoi: number; maPhong: string | null };
function draftOf(meeting: Meeting, first: number, last: number): Draft {
  return {
    ngayHop: meeting.ngayHop ?? '',
    tietDau: meeting.tietDau ?? first,
    tietCuoi: meeting.tietCuoi ?? last,
    maPhong: meeting.maPhong,
  };
}

export function ManualScheduleDialog({
  api,
  roundId,
  meeting,
  priorityFirst,
  priorityLast,
  enabled,
  blocked,
  reconciled,
  reconcile,
  acknowledge,
  submit,
  close,
}: {
  api: SchedulesApi;
  roundId: string;
  meeting: Meeting;
  priorityFirst: number;
  priorityLast: number;
  enabled: boolean;
  blocked: boolean;
  reconciled: boolean;
  reconcile: () => Promise<boolean>;
  acknowledge: () => void;
  submit: (input: ManualSchedule) => Promise<unknown>;
  close: () => void;
}) {
  const [base, setBase] = useState(meeting),
    [draft, setDraft] = useState(() => draftOf(meeting, priorityFirst, priorityLast)),
    [busy, setBusy] = useState(false),
    [reading, setReading] = useState(false),
    [lookupBusy, setLookupBusy] = useState(false),
    [availabilityData, setAvailability] = useState<RoomAvailability | null>(null),
    [availabilityKey, setAvailabilityKey] = useState(''),
    [lookupError, setLookupError] = useState(''),
    [lookupEpoch, setLookupEpoch] = useState(0),
    [error, setError] = useState<ScheduleFailure | null>(null),
    [versionConflict, setVersionConflict] = useState(false);
  const alive = useRef(true),
    latch = useRef(false),
    reloadController = useRef<AbortController | null>(null),
    errorRef = useRef<HTMLDivElement>(null);
  const [recoveryError, setRecoveryError] = useState('');
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      reloadController.current?.abort();
    };
  }, []);
  useEffect(() => {
    if (error) {
      errorRef.current?.focus();
      errorRef.current?.scrollIntoView({ block: 'nearest' });
    }
  }, [error]);
  const dirty = JSON.stringify(draft) !== JSON.stringify(draftOf(base, priorityFirst, priorityLast)),
    guard = useScheduleDialogGuard(dirty, busy || reading);
  const slotKey = JSON.stringify([
    roundId,
    base.id,
    draft.ngayHop,
    draft.tietDau,
    draft.tietCuoi,
    lookupEpoch,
  ]);
  const availability = availabilityKey === slotKey ? availabilityData : null;
  let slotError = '';
  try {
    validateScheduleSlot(draft);
  } catch (e) {
    slotError = scheduleError(e);
  }
  useEffect(() => {
    setAvailability(null);
    setLookupError('');
    setLookupBusy(false);
    if (!enabled || busy || reading || !draft.ngayHop) return;
    let slot: Pick<ManualSchedule, 'ngayHop' | 'tietDau' | 'tietCuoi'>;
    try {
      slot = validateScheduleSlot(draft);
    } catch {
      return;
    }
    const controller = new AbortController();
    setLookupBusy(true);
    const timer = setTimeout(() => {
      void api
        .available(roundId, base.id, slot, controller.signal)
        .then(result => {
          if (controller.signal.aborted) return;
          setAvailability(result);
          setAvailabilityKey(slotKey);
          if (base.hinhThuc === 'OFFLINE')
            setDraft(current => ({
              ...current,
              maPhong: result.phongTrong.some(room => room.maPhong === current.maPhong)
                ? current.maPhong
                : null,
            }));
        })
        .catch(failure => {
          if (!controller.signal.aborted) setLookupError(scheduleError(failure));
        })
        .finally(() => {
          if (!controller.signal.aborted) setLookupBusy(false);
        });
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [
    api,
    roundId,
    base.id,
    base.hinhThuc,
    draft.ngayHop,
    draft.tietDau,
    draft.tietCuoi,
    lookupEpoch,
    enabled,
    busy,
    reading,
  ]);
  function slotChange<K extends 'ngayHop' | 'tietDau' | 'tietCuoi'>(key: K, value: Draft[K]) {
    setDraft(current => ({ ...current, [key]: value, maPhong: null }));
    setError(null);
  }
  async function save() {
    if (latch.current || !enabled || versionConflict || !availability?.gvcnRanh || lookupBusy) return;
    let input: ManualSchedule;
    try {
      input = { ...validateManualSchedule(draft, base.hinhThuc), expectedVersion: base.version };
      if (
        base.hinhThuc === 'OFFLINE' &&
        !availability.phongTrong.some(room => room.maPhong === input.maPhong)
      )
        throw new Error('Chọn một phòng trong danh sách phòng trống hiện tại.');
    } catch (e) {
      setError({ message: scheduleError(e) });
      return;
    }
    latch.current = true;
    setBusy(true);
    setError(null);
    try {
      await submit(input);
      if (alive.current) close();
    } catch (failure) {
      if (!alive.current) return;
      const problem = failure as ScheduleFailure;
      setError(problem);
      if (problem.code === 'VERSION_CONFLICT') setVersionConflict(true);
      setLookupEpoch(n => n + 1);
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function recover() {
    if (latch.current || busy || reading) return;
    latch.current = true;
    setReading(true);
    setRecoveryError('');
    try {
      const verified = await reconcile();
      if (alive.current && !verified)
        setRecoveryError(
          'Chưa đọc đủ lịch và thông tin đợt. Giữ nguyên nội dung đang nhập và thử đọc lại kết quả.'
        );
    } catch (failure) {
      if (alive.current) setRecoveryError(scheduleError(failure));
    } finally {
      latch.current = false;
      if (alive.current) setReading(false);
    }
  }
  async function reload() {
    if (latch.current || busy || (blocked && !reconciled)) return;
    if (dirty && !window.confirm('Bỏ chỉnh sửa đang nhập và dùng lịch mới từ hệ thống?')) return;
    latch.current = true;
    setReading(true);
    reloadController.current?.abort();
    const controller = new AbortController();
    reloadController.current = controller;
    try {
      const current = await api.findMeeting(roundId, base, controller.signal);
      if (alive.current && !controller.signal.aborted) {
        setBase(current);
        setDraft(draftOf(current, priorityFirst, priorityLast));
        setVersionConflict(false);
        setError(null);
        setLookupEpoch(n => n + 1);
        if (reconciled) acknowledge();
      }
    } catch (failure) {
      if (alive.current && !controller.signal.aborted) setError(failure as ScheduleFailure);
    } finally {
      latch.current = false;
      if (alive.current) setReading(false);
    }
  }
  const canSave =
    enabled &&
    !busy &&
    !reading &&
    !versionConflict &&
    !slotError &&
    !lookupBusy &&
    availability?.gvcnRanh &&
    (base.hinhThuc === 'ONLINE' || availability.phongTrong.some(room => room.maPhong === draft.maPhong));
  return (
    <Modal
      open
      title={'Xếp lịch thủ công — ' + base.maLop}
      size="lg"
      busy={busy || reading}
      onClose={() => {
        if (guard()) close();
      }}
      footer={
        <>
          <Button
            disabled={busy || reading}
            onClick={() => {
              if (guard()) close();
            }}
          >
            Đóng
          </Button>
          <Button variant="primary" disabled={!canSave} onClick={() => void save()}>
            {busy ? 'Đang lưu…' : 'Lưu lịch họp'}
          </Button>
        </>
      }
    >
      <dl className={styles.facts}>
        <div>
          <dt>Lớp / Khoa</dt>
          <dd>
            {base.tenLop ?? base.maLop} · {base.tenKhoa ?? base.maKhoa}
          </dd>
        </div>
        <div>
          <dt>Giáo viên chủ nhiệm</dt>
          <dd>{base.tenGiaoVien ?? base.maGiaoVien}</dd>
        </div>
        <div>
          <dt>Hình thức</dt>
          <dd>{base.hinhThuc === 'ONLINE' ? 'Trực tuyến / Ms Teams' : 'Trực tiếp (Offline)'}</dd>
        </div>
        <div>
          <dt>Khung ngày đối tượng</dt>
          <dd>
            {roundDate(base.tuNgayDoiTuong)} → {roundDate(base.denNgayDoiTuong)}
          </dd>
        </div>
      </dl>
      {blocked && (
        <Banner tone="warning" title="Cần đối chiếu kết quả lưu">
          <p>Giữ nguyên nội dung đang nhập. Đọc lại kết quả rồi tải lịch mới trước khi lưu tiếp.</p>
          <Button disabled={busy || reading} onClick={() => void recover()}>
            {reading ? 'Đang đọc lại…' : 'Đọc lại kết quả'}
          </Button>
          {reconciled && (
            <Button disabled={busy || reading} onClick={() => void reload()}>
              Tải lại lịch
            </Button>
          )}
        </Banner>
      )}
      {blocked && recoveryError && (
        <Banner tone="danger" title="Chưa đối chiếu được kết quả">
          {recoveryError}
        </Banner>
      )}
      {versionConflict && !blocked && (
        <Banner tone="warning" title="Lịch vừa được cập nhật">
          <p>Đối chiếu lịch mới trước khi chỉnh sửa tiếp. Nội dung đang nhập chưa bị thay thế.</p>
          <Button disabled={busy || reading} onClick={() => void reload()}>
            Tải lại lịch
          </Button>
        </Banner>
      )}
      {error && (
        <div ref={errorRef} tabIndex={-1}>
          <Banner tone={versionConflict || blocked ? 'warning' : 'danger'} title="Chưa thể lưu lịch">
            {scheduleError(error)}
          </Banner>
        </div>
      )}
      <fieldset className={styles.formGrid} disabled={!enabled || busy || reading}>
        <Input
          type="date"
          required
          label="Ngày họp *"
          value={draft.ngayHop}
          onChange={e => slotChange('ngayHop', e.target.value)}
          hint="Không chọn Chủ nhật; ngày lễ được kiểm tra trên hệ thống."
        />
        <div className={styles.periodGrid}>
          <Input
            type="number"
            required
            min={1}
            max={14}
            step={1}
            label="Tiết bắt đầu *"
            value={draft.tietDau}
            onChange={e => slotChange('tietDau', Number(e.target.value))}
          />
          <Input
            type="number"
            required
            min={1}
            max={14}
            step={1}
            label="Tiết kết thúc *"
            value={draft.tietCuoi}
            onChange={e => slotChange('tietCuoi', Number(e.target.value))}
          />
        </div>
      </fieldset>
      {draft.ngayHop && slotError && (
        <Banner tone="danger" title="Kiểm tra ngày và khoảng tiết">
          {slotError}
        </Banner>
      )}
      <p className={styles.hint}>
        Sáng: tiết 1–5 · Chiều: tiết 6–10 · Tối: tiết 11–14. Khoảng tiết phải nằm trọn trong một buổi.
      </p>
      {draft.ngayHop && (draft.ngayHop < base.tuNgayDoiTuong || draft.ngayHop > base.denNgayDoiTuong) && (
        <Banner tone="warning" title="Ngoài khung ngày đối tượng">
          Lịch sẽ có cảnh báo sau khi lưu. Khung ngày gốc của đối tượng được giữ nguyên.
        </Banner>
      )}
      {lookupBusy && <p role="status">Đang kiểm tra GVCN và phòng trống…</p>}
      {lookupError && (
        <Banner
          tone="danger"
          title="Chưa kiểm tra được lịch trống"
          action={
            <Button disabled={busy} onClick={() => setLookupEpoch(n => n + 1)}>
              Thử lại lịch trống
            </Button>
          }
        >
          {lookupError}
        </Banner>
      )}
      {availability && (
        <Banner
          tone={availability.gvcnRanh ? 'success' : 'danger'}
          title={availability.gvcnRanh ? 'GVCN rảnh trong khoảng tiết đã chọn' : 'GVCN đang bận'}
        >
          {availability.lyDoGvcnBan}
        </Banner>
      )}
      {base.hinhThuc === 'ONLINE' ? (
        <p>
          <Badge>Online</Badge> Trực tuyến / Ms Teams — không đặt phòng.
        </p>
      ) : (
        <Select
          label="Phòng trống *"
          value={draft.maPhong ?? ''}
          disabled={!enabled || busy || reading || lookupBusy || !availability}
          onChange={e => setDraft(current => ({ ...current, maPhong: e.target.value || null }))}
          hint={
            availability && !availability.phongTrong.length
              ? 'Không có phòng trống trong ngày và khoảng tiết này.'
              : undefined
          }
        >
          <option value="">Chọn phòng trống</option>
          {[1, 2, 3, 4].map(group => {
            const rooms = availability?.phongTrong.filter(room => room.nhomUuTien === group) ?? [];
            return rooms.length ? (
              <optgroup key={group} label={['Khu F', 'Khu H', 'Khu E', 'Giảng đường khác'][group - 1]}>
                {rooms.map(room => (
                  <option key={room.maPhong} value={room.maPhong}>
                    {room.maPhong} · {room.maGiangDuong}
                  </option>
                ))}
              </optgroup>
            ) : null;
          })}
        </Select>
      )}
    </Modal>
  );
}
