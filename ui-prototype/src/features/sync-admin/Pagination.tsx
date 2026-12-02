import { Button, Select } from '../../shared/ui/index.tsx';
export interface PageState { page: number; size: number }
export function Pagination({label,total,page,size,onChange,loading=false,sizes=[10,20,50,100]}:{label:string;total:number;page:number;size:number;onChange:(next:PageState)=>void;loading?:boolean;sizes?:number[]}) {
  const pages=Math.max(1,Math.ceil(total/size));
  return <nav className="sy-pagination" aria-label={`Phân trang ${label}`}>
    <span className="sy-range" aria-live="polite">{total?`${page*size+1}–${Math.min((page+1)*size,total)}`:'0'} <span>trên {total}</span></span>
    <div className="sy-page-controls"><Select label={`Số dòng ${label}`} value={size} disabled={loading} onChange={e=>onChange({page:0,size:Number(e.target.value)})}>{sizes.map(n=><option key={n} value={n}>{n} / trang</option>)}</Select>
      <span className="sy-page-number">Trang <strong>{page+1}</strong> / {pages}</span>
      <Button size="sm" icon="chevron-left" aria-label={`Trang trước ${label}`} disabled={!page||loading} onClick={()=>onChange({page:page-1,size})}/>
      <Button size="sm" icon="chevron-right" aria-label={`Trang sau ${label}`} disabled={page+1>=pages||loading} onClick={()=>onChange({page:page+1,size})}/>
    </div>
  </nav>;
}
