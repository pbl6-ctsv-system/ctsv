import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {loadRoundOptions,roundOptionLabel,selectRoundFilter} from './model.mjs';
import styles from './RoundFilterBar.module.css';
export type RoundFilter={academicYear:string;semesterId:string;roundId:string};
type Option={id:string;semesterId:string;name:string;code:string;semesterName:string;semesterCode:string;academicYear:string|null};
/** A single round search context. Business form fields remain owned by their screens. */
export function RoundFilterBar({client,value,onChange,disabled=false,scope='rounds',requireRound=false,items}: {client:AuthClient;value:RoundFilter;onChange:(v:RoundFilter)=>void;disabled?:boolean;scope?:string;requireRound?:boolean;items?:Option[]}){
 const [rows,setRows]=useState<Option[]>(items??[]),[loading,setLoading]=useState(!items),[error,setError]=useState(''),[retry,setRetry]=useState(0);
 useEffect(()=>{if(items){setRows(items);setLoading(false);return;}const abort=new AbortController();setLoading(true);setError('');setRows([]);
  void loadRoundOptions(client,scope,abort.signal).then(r=>{if(!abort.signal.aborted)setRows(r);}).catch(()=>{if(!abort.signal.aborted)setError('Chưa tải được bộ lọc đợt xét.');}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[client,scope,items,retry]);
 return <div className={styles.bar} role="group" aria-label="Tìm đợt xét theo năm học, học kỳ và đợt xét" aria-busy={loading}>
  <label>Chọn đợt xét<select aria-label="Chọn đợt xét" value={value.roundId} disabled={disabled||loading||!!error} onChange={e=>onChange(selectRoundFilter(rows,e.target.value))}><option value="">{loading?'Đang tải đợt xét…':requireRound?'Chọn đợt xét':'Tất cả đợt xét'}</option>{rows.map(r=><option key={r.id} value={r.id}>{roundOptionLabel(r)}</option>)}</select></label>
  {error&&<p className={styles.feedback+' '+styles.error} role="alert">{error} <button type="button" disabled={disabled||loading} onClick={()=>setRetry(n=>n+1)}>Thử tải lại bộ lọc</button></p>}
 </div>;
}
