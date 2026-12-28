import { useEffect, useRef, useState } from 'react';
import type { RoundsApi } from '../../api/rounds';
import type { Round } from '../../types/rounds';
import { roundError } from '../../model/round.mjs';
import { Banner, Button, Modal } from '../../ui';

export function DeleteRoundDialog({
  api,
  target,
  completed,
  close,
  forbidden,
}: {
  api: RoundsApi;
  target: Round;
  completed: () => Promise<void>;
  close: () => void;
  forbidden: () => void;
}) {
  const [current, setCurrent] = useState(target),
    [busy, setBusy] = useState(false),
    [uncertain, setUncertain] = useState(false),
    [error, setError] = useState(''),
    [canRemove, setCanRemove] = useState(target.trangThaiXepLichTongHop !== 'DANG_XEP_LICH');
  const alive = useRef(true),
    latch = useRef(false),
    feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    if (error) {
      feedback.current?.focus();
      feedback.current?.scrollIntoView({ block: 'nearest' });
    }
  }, [error]);
  useEffect(() => {
    const leave = (e: Event) => {
      if (busy || uncertain) e.preventDefault();
    };
    window.addEventListener('shcn-leave', leave);
    window.addEventListener('beforeunload', leave);
    return () => {
      window.removeEventListener('shcn-leave', leave);
      window.removeEventListener('beforeunload', leave);
    };
  }, [busy, uncertain]);
  function fail(failure: unknown) {
    const problem = failure as { status?: number; name?: string };
    if (problem.status === 403) {
      forbidden();
      return;
    }
    setError(
      problem.name === 'TypeError' ? 'Mất kết nối. Đọc lại kết quả trước khi xóa tiếp.' : roundError(failure)
    );
    setUncertain(true);
  }
  async function remove() {
    if (latch.current || uncertain || !canRemove || current.trangThai !== 'NHAP') return;
    latch.current = true;
    setBusy(true);
    setError('');
    try {
      await api.deleteDraftRound(current.id, current.version);
      await completed();
    } catch (failure) {
      if (alive.current) fail(failure);
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function reconcile() {
    if (latch.current) return;
    latch.current = true;
    setBusy(true);
    setError('');
    try {
      let result;
      try {
        result = await api.detail(current.id);
      } catch (failure) {
        if ((failure as { status?: number }).status !== 404) throw failure;
        await completed();
        return;
      }
      if (alive.current) {
        setCurrent(result.value);
        setCanRemove(
          result.canPrepare &&
            result.value.trangThai === 'NHAP' &&
            result.value.trangThaiXepLichTongHop !== 'DANG_XEP_LICH'
        );
        setUncertain(false);
        setError('Đợt vẫn tồn tại. Đã đọc bản mới; kiểm tra tên và trạng thái trước khi xác nhận xóa lại.');
      }
    } catch (failure) {
      if (alive.current) fail(failure);
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  return (
    <Modal
      open
      title="Xóa đợt nháp"
      size="md"
      busy={busy || uncertain}
      onClose={() => {
        if (!uncertain) close();
      }}
      footer={
        uncertain ? (
          <Button disabled={busy} onClick={() => void reconcile()}>
            {busy ? 'Đang đối chiếu…' : 'Đọc lại kết quả xóa'}
          </Button>
        ) : (
          <>
            <Button disabled={busy} onClick={close}>
              Giữ đợt
            </Button>
            <Button
              variant="danger"
              icon="trash-2"
              disabled={busy || !canRemove}
              onClick={() => void remove()}
            >
              {busy ? 'Đang xóa…' : 'Xóa đợt nháp'}
            </Button>
          </>
        )
      }
    >
      <p>
        Xóa đợt “{current.tenDot}” cùng toàn bộ đối tượng áp dụng, mẫu biên bản và lịch họp nháp. Thao tác này
        không thể hoàn tác.
      </p>
      {uncertain && (
        <Banner tone="warning" title="Cần đối chiếu kết quả">
          Đọc lại đợt trước khi gửi thêm lệnh xóa.
        </Banner>
      )}
      {!canRemove && (
        <Banner tone="warning" title="Đợt không còn cho phép xóa">
          Giữ đợt và mở chi tiết để xem trạng thái mới.
        </Banner>
      )}
      {error && (
        <div ref={feedback} tabIndex={-1}>
          <Banner
            tone={uncertain ? 'danger' : 'warning'}
            title={uncertain ? 'Chưa thể xóa đợt' : 'Đã đối chiếu đợt'}
          >
            {error}
          </Banner>
        </div>
      )}
    </Modal>
  );
}
