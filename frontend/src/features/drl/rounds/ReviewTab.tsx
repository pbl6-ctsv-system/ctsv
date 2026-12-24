import { useCallback, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ReviewDialog } from './ReviewDialog';
import { ClassScores, type ReloadRound } from './AdjustmentTab';
import { listReviewClasses, type ReviewClassItem } from '../api/review';
import { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import styles from './ReviewTab.module.css';

type Props = { client: AuthClient; roundId: string; reloadRound: ReloadRound };
export function ReviewTab({ active, ...props }: Props & { active: boolean }) {
  return active ? <ReviewList key={props.roundId} {...props} /> : null;
}

function ReviewList({ client, roundId, reloadRound }: Props) {
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<string>();
  const [scores, setScores] = useState<ReviewClassItem>();
  const [notice, setNotice] = useState('');
  const load = useCallback((signal: AbortSignal) => listReviewClasses(client, roundId, page, 20, signal),
    [client, roundId, page]);
  const list = useDrlRead(load);
  if (scores) return <ClassScores client={client} target={scores} reloadRound={reloadRound}
    back={() => { setScores(undefined); list.retry(); }} />;
  return <section className={styles.section} aria-label="Hồ sơ bàn giao">
    <h2>Hồ sơ bàn giao từng lớp</h2>
    {notice && <NoticeBanner tone="ok">{notice}</NoticeBanner>}
    {!list.data ? <StatePanel loading={list.loading} error={list.error} onRetry={list.retry} />
      : !list.data.items.length ? <NoticeBanner tone="warn">Chưa có lớp nào được Khoa ký.</NoticeBanner>
      : <div className={drl.tableFrame}>
        <table aria-label="Hồ sơ đã được Khoa ký">
          <thead><tr><th scope="col">Lớp</th><th scope="col">Xác nhận CTSV</th><th scope="col">Hồ sơ</th></tr></thead>
          <tbody>{list.data.items.map(row => <tr key={row.classRoundId}>
            <th scope="row">{row.classCode} · {row.className}</th>
            <td>{row.confirmedAt ? new Date(row.confirmedAt).toLocaleString('vi-VN') : 'Chờ xác nhận'}</td>
            <td><button className={kit.btn} onClick={() => {
              setNotice('');
              setSelected(row.classRoundId);
            }}>Xem chi tiết</button>
              <button className={kit.btn} onClick={() => setScores(row)}>Điểm và lịch sử</button></td>
          </tr>)}</tbody>
        </table>
      </div>}
    {list.data && list.data.page.totalPages > 1 &&
      <PaginationBar page={list.data.page} pageSizeOptions={[20]} onPageChange={setPage} />}
    {selected && <ReviewDialog key={selected} client={client} roundId={roundId} classRoundId={selected}
      onRecheck={list.retry} onClose={() => setSelected(undefined)} onConfirmed={message => {
        setSelected(undefined);
        setNotice(message);
        list.retry();
      }} />}
  </section>;
}
