import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {DataTable} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {HocBongPagination} from '../../components/HocBongPagination';
import {HocBongStatus} from '../../components/HocBongStatus';
import {readOwnResults,type OwnResults,type Publication} from './api';
import {publicationError} from './publication-model.mjs';
import {PublishedPdf} from './PublishedPdf';
import styles from './Publication.module.css';
const money=(v:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(v));
export function OwnResultsPanel({client}:{client:AuthClient}){
 const [data,setData]=useState<OwnResults|null>(null),[page,setPage]=useState(0),[tick,setTick]=useState(0),[selected,setSelected]=useState<Publication|null>(null),[error,setError]=useState(''),[ended,setEnded]=useState(false);
 const owner=client.accountId();
 useEffect(()=>client.onSessionEnded(()=>{setEnded(true);setData(null);setSelected(null);setError('Phiên làm việc đã kết thúc.');}),[client]);
 useEffect(()=>{const c=new AbortController();if(ended)return;setData(null);setSelected(null);setError('');void readOwnResults(client,page,c.signal).then(v=>{if(!c.signal.aborted&&client.accountId()===owner)setData(v);}).catch(e=>{if(!c.signal.aborted)setError(publicationError(e));});return()=>c.abort();},[client,page,tick,ended,owner]);
 return <section className={styles.panel} aria-label="Kết quả HB Tài trợ của tôi"><h2>Kết quả đã công bố</h2><p>Chỉ hiển thị kết quả chính thức của bạn. Tổng năm gồm các khoản HB Tài trợ đã được ghi sổ.</p>{error&&<Alert>{error}{!ended&&<Button variant="secondary" onClick={()=>setTick(v=>v+1)}>Thử lại</Button>}</Alert>}{!data&&!error&&<p role="status">Đang tải kết quả…</p>}{data&&<>{!data.items.length?<div className={styles.card}><h3>Chưa có kết quả được công bố</h3><p>Kết quả xuất hiện sau khi Chuyên viên công bố học bổng mà bạn đã đăng ký.</p></div>:<DataTable ariaLabel="Kết quả HB Tài trợ đã công bố"><thead><tr><th>Học bổng</th><th>Năm học</th><th>Kết quả</th><th>Giá trị được cấp</th><th>Tổng HBTT trong năm</th><th>Danh sách đã ký</th></tr></thead><tbody>{data.items.map(r=><tr key={r.applicationId}><td data-label="Học bổng"><strong>{r.publication.title}</strong><div className={styles.secondary}>Công bố {new Date(r.publication.publishedAt).toLocaleString('vi-VN')}</div></td><td data-label="Năm học">{r.publication.academicYear}</td><td data-label="Kết quả"><HocBongStatus tone={r.decision==='CAP'?'success':'neutral'}>{r.decision==='CAP'?'Được cấp':'Không cấp'}</HocBongStatus></td><td data-hb-numeric data-label="Giá trị được cấp">{money(r.amount)} VND</td><td data-hb-numeric data-label="Tổng HBTT trong năm">{money(r.annualTotal)} VND</td><td data-label="Danh sách đã ký"><Button icon="fileText" variant="secondary" aria-label={'Xem kết quả '+r.publication.title} onClick={()=>setSelected(r.publication)}>Xem PDF</Button></td></tr>)}</tbody></DataTable>}<HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang kết quả HB Tài trợ" onChange={setPage}/></>}{selected&&!ended&&<PublishedPdf client={client} value={selected} onClose={()=>setSelected(null)}/>}</section>;
}
