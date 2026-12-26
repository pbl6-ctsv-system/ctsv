import { useCallback, useState } from 'react';
import { scoreText } from '../shared/display';
import { BallotDialog } from './BallotDialog';
import type { AuthClient } from '../../../shared/types/api';
import { SearchBox, PaginationBar, StatePanel } from '../../../shared/ui/kit';
import { facultyScores, type Result } from '../api/results';
import { useDrlRead, useScopeCheck } from '../shared/useDrlRead';
import { BackArrow } from '../shared/BackArrow';
import { foldVietnamese, DRL_PAGE_SIZES } from '../shared/drlUi';
import { collectPages } from '../shared/collectPages';
import table from '../progress/RoundProgress.module.css';
import drl from '../shared/DrlChrome.module.css';
import styles from './Results.module.css';

type Props = { client: AuthClient };
function Scores({ items, open }: { items: Result[]; open: (id: string) => void }) {
  return <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="Kết quả rèn luyện, có thể cuộn ngang" tabIndex={0}>
    <table className={table.table} aria-label="Kết quả rèn luyện">
      <thead><tr><th scope="col">Sinh viên</th>
        <th scope="col">Điểm lớp chốt</th>
        <th scope="col">CTSV</th><th scope="col">Điểm cuối</th><th scope="col">Phiếu</th></tr></thead>
      <tbody>{items.map(row => <tr key={row.ballotId}>
        <th scope="row">{row.studentCode} · {row.studentName}</th>
        <td>{scoreText(row.lockedClassTotal)}
          {row.lockedClassScoreSource && <small>{row.lockedClassScoreSource === 'LT_CHAM' ? 'LT chấm' : 'Không tự đánh giá'}</small>}</td>
        <td>{row.officeTotal === null ? '—' : scoreText(row.officeTotal)}</td><td>{scoreText(row.finalScore)} · {row.finalRating}
</td>
        <td><button className={table.link} onClick={() => open(row.ballotId)}>Xem phiếu</button></td>
      </tr>)}</tbody>
    </table>
  </div>;
}

export function FacultyScores({ client, root, back, onLost, label }: Props & {
  root: string; label: string; back: () => void; onLost: () => void;
}) {
  const [page, setPage] = useState(0);
  const [query,setQuery] = useState('');
  const [size,setSize] = useState(50);
  const [id, select] = useState<string>();
  const load = useCallback((signal: AbortSignal) => collectPages<Result>(i=>facultyScores(client, root, i, signal)), [client, root]);
  const { data, loading, error, retry } = useDrlRead(load);
  useScopeCheck(error, onLost);
  const term = foldVietnamese(query.trim());
  const items = data?.filter(r=>foldVietnamese(r.studentCode+' '+r.studentName).includes(term)) ?? [];
  return <section className={styles.stack} style={{'--round-tabs-height':'0px'} as React.CSSProperties}>
    <div><button className={table.link} onClick={back}><BackArrow /> Quay lại</button></div>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : <>
      <h2>Bảng điểm lớp {label} · {data.length} sinh viên</h2>
      {data.some(r=>!r.published) && <span>Điểm chưa chính thức</span>}
      <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." value={query} onChange={v=>{setQuery(v);setPage(0);}}/>
      {items.length ? <Scores items={items.slice(page*size,(page+1)*size)} open={select} /> : <p>Không tìm thấy sinh viên.</p>}
      {items.length > 20 && <PaginationBar page={{number:page,size,totalElements:items.length,totalPages:Math.ceil(items.length/size)}}
        pageSizeOptions={DRL_PAGE_SIZES} onPageChange={setPage} onPageSizeChange={n=>{setSize(n);setPage(0);}}/>}
    </>}
    {id && <BallotDialog client={client} id={id} root={root} onLost={onLost} close={() => select(undefined)} />}
  </section>;
}
