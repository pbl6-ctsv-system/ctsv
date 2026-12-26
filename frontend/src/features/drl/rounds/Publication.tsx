import { fmt } from '../shared/display';
import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import { progress, publish, publicationConditions, readyForPublication, type Progress } from '../api/publication';
import type { RoundDetail } from '../api/rounds';
import type { Stage } from '../progress/progressView';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import { semesterLabel } from '../shared/semester';
import styles from '../progress/RoundProgress.module.css';

const targets: (Stage | undefined)[] = ['unsent', 'unsigned', 'unconfirmed'];

export function Conditions({ data, inspect }: { data: Progress; inspect?: (stage: Stage) => void }) {
  return <div className={styles.detail}>
    <strong>{readyForPublication(data) ? 'Đã đủ điều kiện công bố' : 'Chưa đủ điều kiện công bố'}</strong>
    {publicationConditions(data).map(([label, count, total], i) => {
      const stage = targets[i];
      return <div className={styles.bar} key={label}>
        <span>{label}</span>
        <strong className={total && count === total ? styles.done : undefined}>
          {total && count === total ? '✓ ' : ''}{fmt(count)}/{fmt(total)}
        </strong>
        {count < total && (stage && inspect
          ? <button className={styles.link} onClick={() => inspect(stage)}>Xem {total-count} lớp</button>
          : <span>Còn {fmt(total-count)}</span>)}
      </div>;
    })}
  </div>;
}

export function usePublication(client: AuthClient, roundId: string, enabled: boolean, inProgress: boolean) {
  const load = useCallback((signal: AbortSignal) => progress(client, roundId, signal), [client, roundId]);
  return useDrlRead(load, enabled, Number(inProgress));
}

interface Props {
  client: AuthClient;
  detail: RoundDetail;
  status: ReturnType<typeof usePublication>;
  blocked: boolean;
  onBusy: (busy: boolean) => void;
  onPublished: () => void;
  onDenied: (error: Error) => void;
  inspect?: (stage: Stage) => void;
}

export function PublicationAction({ client, detail, status, blocked, onBusy, onPublished, onDenied, inspect }: Props) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const pending = useRef<AbortController | null>(null);
  const { data } = status;
  const allowed = data?.allowedActions.includes('publish') && !data.published;
  useEffect(() => () => pending.current?.abort(), []);
  useEffect(() => {
    if (data?.published) onPublished();
  }, [data, onPublished]);
  useEffect(() => {
    if (status.error) setOpen(false);
  }, [status.error]);

  async function submit() {
    if (!open || !allowed || blocked || pending.current) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    onBusy(true);
    try {
      await publish(client, detail.roundId, request.signal);
      if (!request.signal.aborted) onPublished();
    } catch (cause) {
      if (request.signal.aborted) return;
      const failure = normalizeNetworkError(cause);
      if ('status' in failure && failure.status === 403) return onDenied(failure);
      setError('Chưa xác nhận được việc công bố. ' + failure.message);
      status.retry();
    } finally {
      if (!request.signal.aborted) {
        pending.current = null;
        setBusy(false);
        onBusy(false);
        setOpen(false);
      }
    }
  }

  function close() { if (!busy) setOpen(false); }
  return <div className={styles.detail}>
    {error && <NoticeBanner tone="warn">{error}</NoticeBanner>}
    {status.error ? <button className={kit.btn} onClick={status.retry}>Tải lại điều kiện công bố</button> :
      <button className={kit.btn + ' ' + (allowed ? kit.btnPrimary : kit.btnSecondary)}
        disabled={blocked || !data || data.published} onClick={() => { setError(undefined); setOpen(true); status.retry(); }}>
        {status.loading ? 'Đang kiểm tra…' : allowed ? 'Duyệt và công bố' : 'Điều kiện công bố'}
      </button>}
    {open && data && !data.published && <ModalDialog title={allowed ? 'Duyệt và công bố toàn đợt?' : 'Điều kiện công bố'}
      busy={busy} onClose={close} footer={<>
        <button className={kit.btn} disabled={busy} onClick={close}>{allowed ? 'Hủy' : 'Đóng'}</button>
        {allowed && <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || blocked}
          onClick={() => void submit()}>Xác nhận duyệt và công bố</button>}
      </>}>
      <strong>{detail.title}</strong>
      <p>{semesterLabel(detail)} · {fmt(data.ballotCount)} sinh viên · {data.classCount} lớp · {data.facultyCount} Khoa</p>
      {allowed ? <NoticeBanner tone="warn">Hệ thống lấy kết quả mới nhất, kể cả thay đổi sau lần rà soát. Sau công bố không thể điều chỉnh hoặc ký thêm.</NoticeBanner>
        : <Conditions data={data} inspect={inspect && (stage => { close(); inspect(stage); })}/>}
    </ModalDialog>}
  </div>;
}
