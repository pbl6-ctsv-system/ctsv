import { useState, type ReactNode } from 'react';
import { PaginationBar } from '../../../shared/ui/kit';
import type { HistoryEntry } from '../api/adjustments';
import type { DrlCollection } from '../api/codec';
import { formatVnDateTime } from '../shared/roundTime';
import { displayScore } from './adjustmentView';
import css from './AdjustmentTab.module.css';

function Reason({value}:{value:string}) {
  const [full,setFull] = useState(false);
  return <p>{!full && value.length > 180 ? value.slice(0,180) + '…' : value}
    {value.length > 180 && <button className={css.link} onClick={()=>setFull(!full)}>{full?'Thu gọn':'Xem thêm'}</button>}
  </p>;
}

export function AdjustmentHistory({history, busy, setPage, download, reuse}: {
  history: DrlCollection<HistoryEntry>; busy: boolean; setPage: (page:number)=>void;
  download: (item:HistoryEntry)=>ReactNode; reuse?: (item:HistoryEntry)=>void;
}) {
  const entries = history.items;
  return <div className={css.timeline}>
    {!entries.length ? <p>Chưa có điều chỉnh.</p> : entries.map((item,i)=><article key={item.adjustmentId}>
      <strong>Lần {item.adjustmentNumber} · {item.previousScore === item.finalScore ? 'Đính chính' : 'Điều chỉnh'}</strong>
      {!i && !history.page.number && <span className={css.latest}>Hiện hành</span>}
      <div>{item.previousScore !== item.finalScore && displayScore(item.previousScore) +
        (item.previousRating ? ' · ' + item.previousRating : '') + ' → '}{displayScore(item.finalScore)} · {item.finalRating}</div>
      <small>{formatVnDateTime(item.adjustedAt)} · Người thực hiện {item.actorId}</small>
      <Reason value={item.reason}/>
      <div className={css.row}>{download(item)}
        {reuse && <button type="button" disabled={busy} className={css.link} onClick={()=>reuse(item)}>Dùng lại tờ trình này</button>}
      </div>
    </article>)}
    {history.page.totalPages > 1 &&
      <PaginationBar page={history.page} pageSizeOptions={[20]} onPageChange={setPage}/>}
  </div>;
}
