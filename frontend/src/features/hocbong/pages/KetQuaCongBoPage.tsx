import {useEffect,useMemo,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {PdfViewer} from '../../../shared/ui/pdf';
import {Alert} from '../../../shared/ui/Alert';
import {listPublications,type Publication} from '../api/final-list';
import {HocBongPagination} from '../components/HocBongPagination';
import {HocBongButton as Button} from '../components/HocBongButton';
import {reviewMessage} from '../hooks/useReviewCommand';
import styles from './KyBienBanPage.module.css';
export function KetQuaCongBoPage({client}:{client:AuthClient}){
 const [page,setPage]=useState(0),[data,setData]=useState<{items:Publication[];totalElements:number}|null>(null),[selected,setSelected]=useState<Publication|null>(null),[error,setError]=useState(''),[tick,setTick]=useState(0);
 useEffect(()=>{const abort=new AbortController();setData(null);setSelected(null);setError('');void listPublications(client,page,abort.signal).then(v=>{if(!abort.signal.aborted)setData(v);}).catch(e=>{if(!abort.signal.aborted)setError(reviewMessage(e));});return()=>abort.abort();},[client,page,tick]);
 useEffect(()=>client.onSessionEnded(()=>{setData(null);setSelected(null);setError('Phiên đăng nhập đã kết thúc.');}),[client]);
 const fileId=selected?.file.id,publicationId=selected?.id;
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{if(!fileId||!publicationId||path!=='/api/ctsv/tep/'+fileId+'/noi-dung')throw Error('PDF không thuộc kết quả đang xem.');const headers=new Headers(init?.headers);headers.set('Accept','application/pdf');return client.request('/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo/'+publicationId+'/noi-dung',{...init,headers});}}),[client,fileId,publicationId]);
 return <div className={styles.page}><header className={styles.header}><h1>Kết quả KKHT đã công bố</h1><Button variant="secondary" icon="reload" onClick={()=>setTick(n=>n+1)}>Tải lại kết quả công bố</Button></header>
  {error&&<Alert>{error}</Alert>}{!data&&!error&&<p role="status">Đang tải kết quả đã công bố…</p>}
  {data&&<div className={styles.publicationsList}><div className={styles.table}><table><thead><tr><th>Đợt xét</th><th>Công bố lúc</th><th>Danh sách đã ký</th></tr></thead><tbody>{data.items.map(p=><tr key={p.id}><td>{p.roundName}</td><td>{new Date(p.publishedAt).toLocaleString('vi-VN')}</td><td><Button variant="secondary" icon="view" aria-label={'Xem danh sách đã công bố '+p.id} onClick={()=>setSelected(p)}>Xem</Button></td></tr>)}</tbody></table></div>{data.items.length===0&&<p>Chưa có kết quả KKHT được công bố.</p>}<HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang kết quả đã công bố" onChange={setPage}/></div>}
  {selected&&<section aria-label="Danh sách KKHT đã công bố"><h2>{selected.roundName}</h2><PdfViewer client={pdfClient} fileId={selected.file.id} fileName={selected.file.fileName} expectedSha256={selected.file.sha256} title="Danh sách nhận học bổng đã công bố"/></section>}
 </div>;
}
