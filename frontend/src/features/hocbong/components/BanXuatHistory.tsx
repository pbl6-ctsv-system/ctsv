import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from './HocBongButton';
import {listExports,readSelection} from '../api/ban-xuat';
import type {ExportRecord,SavedSelection} from '../types/ban-xuat';
import type {Page} from '../types/grouped-round';
import {exportMessage} from '../hooks/useExportController';
import {HocBongDialog} from './HocBongDialog';
import {HocBongPagination} from './HocBongPagination';
import {groupLabel} from './GroupScopePicker';
import {groupKey} from '../api/group-contract.mjs';
import {exactDecimal} from '../api/data-presentation.mjs';
import styles from './TruocHoiDong.module.css';
const instant=(v:string)=>new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'short'}).format(new Date(v));
export function BanXuatHistory({client,roundId,runId,hash,busy,feedback,onDownload,onClose,onForbidden}:{client:AuthClient;roundId:string;runId:string;hash:string;busy:boolean;feedback:{error:string;notice:string};onDownload:(r:ExportRecord)=>void;onClose:()=>void;onForbidden:()=>void}){
 const [page,setPage]=useState(0),[tick,setTick]=useState(0),[rows,setRows]=useState<Page<ExportRecord>|null>(null),[selected,setSelected]=useState<ExportRecord|null>(null),[selection,setSelection]=useState<SavedSelection|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState('');
 const callback=useRef(onForbidden);callback.current=onForbidden;
 useEffect(()=>{const a=new AbortController();setLoading(true);setError('');setRows(null);setSelection(null);
  void(selected?readSelection(client,roundId,runId,selected.selectionId,hash,a.signal).then(v=>{if(!a.signal.aborted)setSelection(v);}):listExports(client,roundId,runId,page,a.signal).then(v=>{if(!a.signal.aborted)setRows(v);})).catch(e=>{if(!a.signal.aborted){setError(exportMessage(e));if(e instanceof ApiError&&e.status===403)callback.current();}}).finally(()=>{if(!a.signal.aborted)setLoading(false);});return()=>a.abort();
 },[client,roundId,runId,hash,page,tick,selected]);
 return <HocBongDialog size="wide" title={selected?'Chi tiết bản xuất #'+selected.id:'Lịch sử bản xuất trước Hội đồng'} error={error||feedback.error} onClose={onClose} footer={<>{selected&&<Button data-hb-modal-back icon="back" variant="secondary" disabled={busy} onClick={()=>setSelected(null)}>Quay lại lịch sử</Button>}<Button variant="secondary" onClick={onClose}>Đóng</Button></>}>
  {feedback.notice&&<p role="status">{feedback.notice}</p>}{loading&&<p role="status">Đang tải bản dữ liệu đã xác nhận…</p>}{error&&<Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Tải lại lịch sử</Button>}
  {!selected&&rows&&<>{rows.items.length===0?<p>Chưa có bản xuất được xác nhận cho lần xét này.</p>:<div className={styles.historyTable}><table><thead><tr><th>Bản xuất</th><th>Xác nhận lúc</th><th>Thao tác</th></tr></thead><tbody>{rows.items.map(r=><tr key={r.id}><td>#{r.id}</td><td>{instant(r.createdAt)}</td><td><Button icon="fileText" variant="secondary" aria-label={'Xem bản xuất #'+r.id} title={'Xem bản xuất #'+r.id} onClick={()=>setSelected(r)}/></td></tr>)}</tbody></table></div>}<HocBongPagination page={page} total={rows.totalElements} busy={loading} label="Phân trang bản xuất" onChange={setPage}/></>}
  {selected&&selection&&<section className={styles.details} data-hb-modal-section aria-label="Danh sách của bản xuất"><p>Bản xuất #{selected.id} · {instant(selected.createdAt)}</p><p>{selection.selectedCount} sinh viên · {exactDecimal(selection.totalAmount)} VND</p><ul data-hb-modal-list>{selection.groups.map(g=><li key={groupKey(g.group)}><span><strong>{groupLabel(g.group)}</strong><small>{g.selectedCount} sinh viên · {exactDecimal(g.totalAmount)} VND · Còn lại {exactDecimal(g.remaining)} VND</small></span></li>)}</ul><Button icon="download" disabled={busy} onClick={()=>onDownload(selected)}>Tải lại Excel bản #{selected.id}</Button></section>}
 </HocBongDialog>;
}
