import { useCallback, useEffect, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ballot, facultyScores, published, semesters, type Result } from '../api/results';
import { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import styles from './Results.module.css';

type Props = { client: AuthClient };
const display = (score: string | null) => score?.replace('.', ',') ?? '—';

function useScopeCheck(error: Error | undefined, onLost: () => void) {
  useEffect(() => {
    if (error instanceof ApiError && (error.status === 403 || error.status === 404)) onLost();
  }, [error, onLost]);
}

export function BallotDialog({ client, root, id, round, close, onLost }: Props & {
  root: string; id: string; round?: string; close: () => void; onLost: () => void;
}) {
  const load = useCallback((signal: AbortSignal) => ballot(client, root, id, signal, round), [client, root, id, round]);
  const { data, error, loading, retry } = useDrlRead(load);
  useScopeCheck(error, onLost);
  return <ModalDialog title="Chi tiết phiếu" onClose={close} size="lg"
    footer={<button className={kit.btn} onClick={close}>Đóng</button>}>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : <section className={styles.stack}>
      <h3>{data.result.studentCode} · {data.result.studentName}</h3>
      <p>Điểm lớp {display(data.result.classTotal)}{data.result.classRating && ' · ' + data.result.classRating}
        {' · '}Điểm lớp chốt {display(data.result.lockedClassTotal)} · CTSV {display(data.result.officeTotal)}</p>
      <strong>Điểm cuối {display(data.result.finalScore)} · {data.result.finalRating}
        {!data.result.published && ' · Chưa chính thức'}</strong>
      <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="So sánh điểm cá nhân và lớp, có thể cuộn ngang" tabIndex={0}>
        <table><thead><tr><th scope="col">Tiêu chí</th><th scope="col">Cá nhân</th><th scope="col">Lớp</th></tr></thead>
          <tbody>{data.scores.map(row => <tr key={row.criterionId}>
            <th scope="row">{row.content}</th><td>{display(row.selfScore)}</td><td>{display(row.classScore)}</td>
          </tr>)}</tbody>
        </table>
      </div>
    </section>}
  </ModalDialog>;
}

function Scores({ items, open }: { items: Result[]; open: (id: string) => void }) {
  if (!items.length) return <NoticeBanner tone="info">Chưa có kết quả.</NoticeBanner>;
  return <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="Kết quả rèn luyện, có thể cuộn ngang" tabIndex={0}>
    <table aria-label="Kết quả rèn luyện">
      <thead><tr><th scope="col">Sinh viên</th><th scope="col">Lớp</th><th scope="col">Điểm lớp</th>
        <th scope="col">Điểm lớp chốt</th>
        <th scope="col">CTSV</th><th scope="col">Điểm cuối</th><th scope="col">Phiếu</th></tr></thead>
      <tbody>{items.map(row => <tr key={row.ballotId}>
        <th scope="row">{row.studentCode} · {row.studentName}</th><td>{row.classCode}</td>
        <td>{display(row.classTotal)}{row.classRating && ' · ' + row.classRating}</td>
        <td>{display(row.lockedClassTotal)}
          {row.lockedClassScoreSource && <small>{row.lockedClassScoreSource === 'LT_CHAM' ? 'LT chấm' : 'Không tự đánh giá'}</small>}</td>
        <td>{display(row.officeTotal)}</td><td>{display(row.finalScore)} · {row.finalRating}
          {!row.published && <small>Chưa chính thức</small>}</td>
        <td><button className={kit.btn} onClick={() => open(row.ballotId)}>Xem phiếu</button></td>
      </tr>)}</tbody>
    </table>
  </div>;
}

export function FacultyScores({ client, root, back, onLost }: Props & {
  root: string; back: () => void; onLost: () => void;
}) {
  const [page, setPage] = useState(0);
  const [id, select] = useState<string>();
  const load = useCallback((signal: AbortSignal) => facultyScores(client, root, page, signal), [client, root, page]);
  const { data, loading, error, retry } = useDrlRead(load);
  useScopeCheck(error, onLost);
  return <section className={styles.stack}>
    <div><button className={kit.btn} onClick={back}>Trở về tiến độ</button></div>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : <>
      <Scores items={data.items} open={select} />
      {data.page.totalPages > 1 && <PaginationBar page={data.page} pageSizeOptions={[50]} onPageChange={setPage} />}
    </>}
    {id && <BallotDialog client={client} id={id} root={root} onLost={onLost} close={() => select(undefined)} />}
  </section>;
}

function PublishedResults({ client, term }: Props & { term: string }) {
  const [page, setPage] = useState(0);
  const load = useCallback((signal: AbortSignal) => published(client, term, page, signal), [client, term, page]);
  const { data, loading, error, retry } = useDrlRead(load);
  if (!data) return <StatePanel loading={loading} error={error} onRetry={retry} />;
  return <section className={styles.stack}>
    <h2>Phân bố xếp loại toàn kỳ</h2>
    <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="Phân bố xếp loại, có thể cuộn ngang" tabIndex={0}>
      <table aria-label="Phân bố xếp loại">
        <thead><tr><th scope="col">Xếp loại</th><th scope="col">Số SV</th><th scope="col">Tổng SV</th><th scope="col">Tỷ lệ</th></tr></thead>
        <tbody>{data.meta.distribution.map(row => <tr key={row.label}>
          <th scope="row">{row.label}</th><td>{row.count}</td><td>{row.denominator}</td>
          <td>{row.percentage === null ? '—' : display(row.percentage) + '%'}</td>
        </tr>)}</tbody>
      </table>
    </div>
    <small>{data.meta.distribution[0].roundingNote}</small>
    <h2>Kết quả đã công bố</h2>
    {!data.items.length ? <NoticeBanner tone="info">Chưa có kết quả.</NoticeBanner> :
      <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="Kết quả học kỳ, có thể cuộn ngang" tabIndex={0}>
        <table aria-label="Kết quả rèn luyện">
          <thead><tr><th scope="col">Sinh viên</th><th scope="col">Lớp</th>
            <th scope="col">Điểm cuối</th><th scope="col">Xếp loại</th></tr></thead>
          <tbody>{data.items.map(row => <tr key={row.studentId}>
            <th scope="row">{row.studentCode} · {row.studentName}</th><td>{row.classCode}</td>
            <td>{display(row.finalScore)}</td><td>{row.finalRating}</td>
          </tr>)}</tbody>
        </table>
      </div>}
    {data.page.totalPages > 1 && <PaginationBar page={data.page} pageSizeOptions={[50]} onPageChange={setPage} />}
  </section>;
}

export function ResultsPage({ client }: Props) {
  const [page, setPage] = useState(0);
  const [chosen, select] = useState<string>();
  const load = useCallback((signal: AbortSignal) => semesters(client, page, signal), [client, page]);
  const { data, loading, error, retry } = useDrlRead(load);
  if (!data) return <StatePanel loading={loading} error={error} onRetry={retry} />;
  const term = chosen ?? data.items[0]?.semesterId;
  return <section className={styles.stack}>
    <h1>Kết quả &amp; Thống kê</h1>
    {!term ? <NoticeBanner tone="info">Chưa có học kỳ đã công bố.</NoticeBanner> : <>
      <div className={styles.actions}>{data.items.map(row => <button key={row.semesterId}
        className={kit.btn} aria-pressed={term === row.semesterId} onClick={() => select(row.semesterId)}>
        {row.semesterName ?? row.semesterCode}
      </button>)}</div>
      {data.page.totalPages > 1 && <PaginationBar page={data.page} pageSizeOptions={[50]} onPageChange={value => {
        select(undefined);
        setPage(value);
      }} />}
      <PublishedResults key={term} client={client} term={term} />
    </>}
  </section>;
}
