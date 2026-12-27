import type {TableOrder} from './table-order.mjs';
import styles from './HocBongSortHeader.module.css';

export function HocBongSortHeader<K extends string>({label,column,order,onSort,disabled=false}:{label:string;column:K;order:TableOrder<K>;onSort:(column:K)=>void;disabled?:boolean}){
 const active=order?.key===column,direction=active?order.direction:null;
 const action=direction==='asc'?'Sắp xếp giảm dần':direction==='desc'?'Khôi phục thứ tự ban đầu':'Sắp xếp tăng dần';
 return <th scope="col" aria-sort={direction==='asc'?'ascending':direction==='desc'?'descending':'none'}>
  <button type="button" disabled={disabled} className={styles.button} onClick={()=>onSort(column)} aria-label={`${label}: ${action}`} title={`${action}. Giá trị chưa có luôn ở cuối.`}>
   <span>{label}</span><svg viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true"><path d="m4 6 4-4 4 4" opacity={direction==='desc'?0.35:1}/><path d="m4 10 4 4 4-4" opacity={direction==='asc'?0.35:1}/></svg>
  </button>
 </th>;
}
