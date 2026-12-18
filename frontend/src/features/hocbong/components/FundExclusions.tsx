import {useState} from 'react';
import type {FundExclusion} from '../types/fund';
import {fundExclusionReasons} from '../api/fund-exclusions.mjs';
import {HocBongButton as Button} from './HocBongButton';

export function FundExclusions({items}:{items?:FundExclusion[]}){
 const [page,setPage]=useState(0);if(items===undefined)return null;
 const current=Math.min(page,Math.max(0,Math.ceil(items.length/20)-1));
 return <section aria-label="Sinh viên bị bỏ qua khi tính quỹ"><p>Bỏ qua {items.length} sinh viên khi tính quỹ.</p>{items.length>0&&<details><summary>Sinh viên bị bỏ qua ({items.length})</summary>
  <ul>{items.slice(current*20,current*20+20).map(s=><li key={s.studentId}><strong>{s.mssv??`SV #${s.studentId}`}</strong>: {s.reasons.map(r=>fundExclusionReasons[r as keyof typeof fundExclusionReasons]).join('; ')}</li>)}</ul>
  {items.length>20&&<nav aria-label="Phân trang sinh viên bị bỏ qua"><Button variant="secondary" disabled={current===0} onClick={()=>setPage(current-1)}>Trang trước</Button><span> Trang {current+1} / {Math.ceil(items.length/20)} </span><Button variant="secondary" disabled={(current+1)*20>=items.length} onClick={()=>setPage(current+1)}>Trang sau</Button></nav>}
 </details>}</section>;
}
