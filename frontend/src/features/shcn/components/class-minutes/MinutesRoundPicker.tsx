import { useEffect, useState } from 'react';
import type { ClassMinutesApi } from '../../api/class-minutes';
import type { MinutesPage } from '../../types/class-minutes';
import { Button, Modal, Pager, StateView } from '../../ui';
import styles from '../../pages/ClassMinutes.module.css';

// The participant contract has no distinct round lookup. Browse its authorized, paginated
// rows on demand; counts remain class counts and no partial page is presented as all rounds.
export function MinutesRoundPicker({
  api,
  open,
  onClose,
  onChoose,
}: {
  api: ClassMinutesApi;
  open: boolean;
  onClose: () => void;
  onChoose: (id: string, name: string) => void;
}) {
  const [page, setPage] = useState(0),
    [data, setData] = useState<MinutesPage | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [retry, setRetry] = useState(0);
  useEffect(() => {
    if (open) setPage(0);
  }, [open]);
  useEffect(() => {
    if (!open) return;
    const abort = new AbortController();
    setBusy(true);
    setData(null);
    setError('');
    void api
      .list({}, page, abort.signal)
      .then(value => {
        if (!abort.signal.aborted) setData(value);
      })
      .catch(() => {
        if (!abort.signal.aborted) setError('Chưa tải được danh sách đợt trong phạm vi được xem.');
      })
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [api, open, page, retry]);
  const rounds = [...new Map(data?.items.map(row => [row.dotId, row]) ?? []).values()];
  return (
    <Modal
      open={open}
      title="Chọn đợt SHCN"
      onClose={onClose}
      footer={<Button onClick={onClose}>Đóng</Button>}
    >
      <p>Các đợt dưới đây lấy từ danh sách lớp bạn được phép xem. Chuyển trang để xem thêm.</p>
      {busy ? (
        <StateView state="loading" />
      ) : error ? (
        <StateView state="error" detail={error} onRetry={() => setRetry(value => value + 1)} />
      ) : (
        <div className={styles.stack}>
          {rounds.length ? (
            rounds.map(row => (
              <Button key={row.dotId} onClick={() => onChoose(row.dotId, row.tenDot)}>
                {row.tenDot}
              </Button>
            ))
          ) : (
            <StateView state="empty" title="Chưa có đợt phù hợp" />
          )}
        </div>
      )}
      {data && (
        <Pager
          page={data.page}
          size={data.size}
          total={data.totalElements}
          label="lớp trong các đợt"
          disabled={busy}
          onChange={setPage}
        />
      )}
    </Modal>
  );
}
