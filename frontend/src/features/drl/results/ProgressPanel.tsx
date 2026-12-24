import { useCallback, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { progress } from '../api/results';
import { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import { FacultyScores } from './ResultsPage';
import styles from './Results.module.css';

export function ProgressPanel({ client, round, onScopeLost }: {
  client: AuthClient; round?: string; onScopeLost?: () => void;
}) {
  const [page, setPage] = useState(0);
  const [filter, setFilter] = useState({ faculty: '', root: '' });
  const [selected, select] = useState<string>();
  const load = useCallback((signal: AbortSignal) => progress(client, round, page, signal, filter.faculty, filter.root),
    [client, round, page, filter]);
  const { data, error, loading, retry } = useDrlRead(load);
  function narrow(faculty = '', root = '') {
    setPage(0);
    setFilter({ faculty, root });
  }
  if (selected && !round) return <FacultyScores client={client} root={selected} back={() => {
    select(undefined);
    retry();
  }} onLost={() => {
    select(undefined);
    retry();
    onScopeLost?.();
  }} />;
  return <section className={styles.stack}>
    <div className={styles.actions}>
      <h2>Tiến độ từng lớp</h2>
      {(filter.faculty || filter.root) && <button className={kit.btn} onClick={() => narrow()}>Xóa bộ lọc</button>}
    </div>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} />
      : !data.items.length ? <NoticeBanner tone="info">Chưa có lớp trong phạm vi này.</NoticeBanner> : <>
        <p>{data.page.totalElements} lớp · {data.meta.studentCount} sinh viên · {data.meta.selfConfirmedCount} SV xác nhận
          · LT đã chấm {data.meta.classScoredCount} phiếu · {data.meta.signedCount} vị trí đã ký
          · CTSV xác nhận {data.meta.confirmedClassCount} lớp</p>
        <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="Tiến độ từng lớp, có thể cuộn ngang" tabIndex={0}>
          <table aria-label="Tiến độ từng lớp"><thead><tr><th scope="col">Khoa</th><th scope="col">Lớp</th>
            <th scope="col">SV xác nhận</th><th scope="col">LT đã chấm</th><th scope="col">Chữ ký</th>
            <th scope="col">Bàn giao</th></tr></thead>
            <tbody>{data.items.map(row => <tr key={row.classRoundId}>
              <td><button className={kit.btn} onClick={() => narrow(row.facultyRoundId)}>{row.facultyName}</button></td>
              <th scope="row"><button className={kit.btn} onClick={() => narrow(row.facultyRoundId, row.classRoundId)}>
                {row.classCode}</button><small>{row.roundCode}</small></th>
              <td>{row.selfConfirmedCount} / {row.studentCount}</td><td>{row.classScoredCount}
                {row.locked && <small>Đã chốt</small>}</td><td>{row.signedCount} / 5
                  <small>{row.advisorConfirmed ? 'GVCN đã ký đủ' : 'GVCN chưa ký đủ'}</small></td>
              <td>{row.confirmedAt ? 'CTSV đã xác nhận' : row.facultySignedAt ? 'Khoa đã ký'
                : row.submittedAt ? 'Đã gửi Khoa' : 'Chưa gửi Khoa'}
                {!round && row.submittedAt && <button className={kit.btn}
                  onClick={() => select(row.classRoundId)}>Xem điểm</button>}</td>
            </tr>)}</tbody>
          </table>
        </div>
        {data.page.totalPages > 1 && <PaginationBar page={data.page} pageSizeOptions={[50]} onPageChange={setPage} />}
      </>}
  </section>;
}
