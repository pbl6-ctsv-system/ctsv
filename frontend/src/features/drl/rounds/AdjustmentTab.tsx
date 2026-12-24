import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { adjustmentClasses, adjustmentScores, type ClassRow, type ScoreRow } from '../api/adjustments';
import type { TaggedRound } from '../api/rounds';
import { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import { BallotDialog } from '../results/ResultsPage';
import { ReviewDialog } from './ReviewDialog';
import { AdjustmentDialog } from './AdjustmentDialog';
import styles from './AdjustmentTab.module.css';

export type ReloadRound = () => Promise<TaggedRound | undefined>;
type Props = { client: AuthClient; roundId: string; reloadRound: ReloadRound };

export function AdjustmentTab({ client, roundId, reloadRound }: Props) {
  const [page, setPage] = useState(0);
  const [selected, select] = useState<ClassRow>();
  const read = useCallback((signal: AbortSignal) => adjustmentClasses(client, roundId, page, signal), [client, roundId, page]);
  const list = useDrlRead(read);
  if (selected) return <ClassScores client={client} target={selected} reloadRound={reloadRound}
    back={() => { select(undefined); list.retry(); }} />;
  if (!list.data) return <StatePanel loading={list.loading} error={list.error} onRetry={list.retry} />;
  return <section className={styles.stack} aria-label="Điều chỉnh điểm">
    <h2>Lớp đã được Khoa ký</h2>
    {!list.data.items.length ? <NoticeBanner tone="info">Chưa có lớp đủ điều kiện.</NoticeBanner>
      : <div className={drl.tableFrame}>
        <table aria-label="Chọn lớp điều chỉnh">
          <thead><tr><th scope="col">Mã lớp</th><th scope="col">Tên lớp</th><th scope="col">Kết quả</th></tr></thead>
          <tbody>{list.data.items.map(row => <tr key={row.classRoundId}>
            <th scope="row">{row.classCode}</th><td>{row.className}</td>
            <td><button className={kit.btn} onClick={() => select(row)}>Xem điểm</button></td>
          </tr>)}</tbody>
        </table>
      </div>}
    {list.data.page.totalPages > 1 && <PaginationBar page={list.data.page} onPageChange={setPage} pageSizeOptions={[20]} />}
  </section>;
}

export function ClassScores({ client, target, back, reloadRound }: {
  client: AuthClient; target: ClassRow; back: () => void; reloadRound: ReloadRound;
}) {
  const [page, setPage] = useState(0);
  const [selected, select] = useState<ScoreRow>();
  const [notice, setNotice] = useState('');
  const [ballotId, setBallotId] = useState<string>();
  const [showDossier, setShowDossier] = useState(false);
  const [lastFile, setLastFile] = useState<string>();
  const checkRound = useRef(false);
  const load = useCallback(async (signal: AbortSignal) => {
    if (checkRound.current) {
      if (!await reloadRound() || signal.aborted) throw new Error('Chưa cập nhật được trạng thái đợt.');
      checkRound.current = false;
    }
    return adjustmentScores(client, target, page, signal);
  }, [client, target, page, reloadRound]);
  const list = useDrlRead(load);
  const current = list.data?.items.find(row => row.ballotId === selected?.ballotId);
  const lost = list.error instanceof ApiError && [403, 404].includes(list.error.status);
  useEffect(() => {
    if (lost || (list.data && !current)) select(undefined);
  }, [lost, list.data, current]);
  if (lost) return <section className={styles.stack}>
    <StatePanel error={list.error} />
    <button className={kit.btn} onClick={back}>Chọn lớp khác</button>
  </section>;
  return <section className={styles.stack} aria-label="Bảng điểm lớp">
    <div className={styles.row}>
      <button className={kit.btn} onClick={back}>Chọn lớp khác</button>
      <button className={kit.btn} onClick={() => setShowDossier(true)}>Xem hồ sơ đã ký</button>
      <h2>{target.classCode} · {target.className}</h2>
    </div>
    {notice && <NoticeBanner tone="ok">{notice}</NoticeBanner>}
    {list.data?.items.some(item => !item.published) && <NoticeBanner tone="info">Chưa chính thức</NoticeBanner>}
    {!list.data ? <StatePanel loading={list.loading} error={list.error} onRetry={list.retry} />
      : <div className={drl.tableFrame}>
        <table aria-label="Điểm lớp và điểm cuối">
          <thead><tr><th scope="col">Sinh viên</th><th scope="col">Lớp chốt</th><th scope="col">CTSV</th>
            <th scope="col">Điểm cuối</th><th scope="col">Hồ sơ</th></tr></thead>
          <tbody>{list.data.items.map(row => <tr key={row.ballotId}>
            <th scope="row">{row.studentCode} · {row.studentName}</th>
            <td>{row.lockedClassTotal} · {row.classRating}</td><td>{row.officeTotal ?? '—'}</td>
            <td>{row.finalScore} · {row.finalRating}</td>
            <td><button className={kit.btn} onClick={() => setBallotId(row.ballotId)}>Xem phiếu</button>
              <button className={kit.btn} onClick={() => {
              setNotice('');
              select(row);
            }}>{row.allowedActions.includes('adjust') ? 'Điều chỉnh' : 'Xem lịch sử'}</button></td>
          </tr>)}</tbody>
        </table>
      </div>}
    {list.data && list.data.page.totalPages > 1 &&
      <PaginationBar page={list.data.page} onPageChange={setPage} pageSizeOptions={[20]} />}
    {ballotId && <BallotDialog client={client} round={target.roundId} root={target.classRoundId} id={ballotId}
      onLost={() => {
        setBallotId(undefined);
        list.retry();
      }} close={() => setBallotId(undefined)} />}
    {showDossier && <ReviewDialog client={client} roundId={target.roundId} classRoundId={target.classRoundId}
      onClose={() => setShowDossier(false)} onRecheck={list.retry} />}
    {selected && <AdjustmentDialog client={client} roundId={target.roundId} row={current ?? selected} lastFile={lastFile}
      refreshing={!current} readError={list.error} retry={list.retry}
      onRecheck={denied => {
        if (denied) select(undefined);
        checkRound.current = true;
        list.retry();
      }}
      onClose={() => select(undefined)} onSaved={entry => {
        select(undefined);
        setLastFile(entry.supportingFileId);
        setNotice('Đã ghi lần ' + entry.adjustmentNumber + ' cho ' + selected.studentCode + ' · ' + entry.finalScore + ' điểm.');
        list.retry();
      }} />}
  </section>;
}
