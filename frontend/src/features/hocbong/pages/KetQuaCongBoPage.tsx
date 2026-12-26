import {useEffect,useMemo,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {PdfViewer} from '../../../shared/ui/pdf';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {listPublications,type Publication} from '../api/final-list';
import {HocBongPagination} from '../components/HocBongPagination';
import {HocBongButton as Button} from '../components/HocBongButton';
import {reviewMessage} from '../hooks/useReviewCommand';
import {HocBongPageHeader} from '../components/HocBongPageHeader';
import {HocBongDialog} from '../components/HocBongDialog';
import {HocBongListFilters} from '../components/HocBongListFilters';
import pdfStyles from '../components/CouncilPdfPreview.module.css';
import styles from './KyBienBanPage.module.css';
export function KetQuaCongBoPage({client}:{client:AuthClient}){
 const [filters,setFilters]=useState({academicYear:'',q:''}),[query,setQuery]=useState(''),[composing,setComposing]=useState(false),[ended,setEnded]=useState(false);
 const owner=client.accountId(),generation=client.sessionGeneration?.(),pending=composing||query.trim()!==filters.q;
 const [page,setPage]=useState(0),[data,setData]=useState<{items:Publication[];totalElements:number}|null>(null),[selected,setSelected]=useState<Publication|null>(null),[error,setError]=useState(''),[tick,setTick]=useState(0);
 useEffect(()=>{if(ended||composing||query.trim()===filters.q)return;const timer=setTimeout(()=>{setFilters(old=>({...old,q:query.trim()}));setPage(0);},300);return()=>clearTimeout(timer);},[query,filters.q,composing,ended]);
 useEffect(()=>{if(ended)return;const abort=new AbortController();setData(null);setSelected(null);setError('');void listPublications(client,page,abort.signal,filters).then(v=>{if(!abort.signal.aborted&&owner===client.accountId()&&generation===client.sessionGeneration?.())setData(v);}).catch(e=>{if(!abort.signal.aborted)setError(reviewMessage(e));});return()=>abort.abort();},[client,page,tick,filters.academicYear,filters.q,ended,owner,generation]);
 useEffect(()=>{setEnded(false);setData(null);setSelected(null);setQuery('');setFilters({academicYear:'',q:''});setPage(0);return client.onSessionEnded(()=>{setEnded(true);setData(null);setSelected(null);setError('Phiên đăng nhập đã kết thúc.');});},[client,owner,generation]);
 const fileId=selected?.file.id,publicationId=selected?.id;
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{if(!fileId||!publicationId||path!=='/api/ctsv/tep/'+fileId+'/noi-dung')throw Error('PDF không thuộc kết quả đang xem.');const headers=new Headers(init?.headers);headers.set('Accept','application/pdf');return client.request('/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo/'+publicationId+'/noi-dung',{...init,headers});}}),[client,fileId,publicationId]);
 return <div className={styles.page}><HocBongPageHeader title="Kết quả KKHT đã công bố" description="Xem danh sách nhận học bổng chính thức đã hoàn tất ký và công bố." actions={<Button variant="secondary" icon="reload" hint="Tải trạng thái công bố mới nhất từ hệ thống." onClick={()=>setTick(n=>n+1)}>Tải lại kết quả công bố</Button>}/>
  {!ended&&<HocBongListFilters year={filters.academicYear} onYearChange={academicYear=>{setFilters({academicYear,q:query.trim()});setPage(0);}} filtered={!!filters.academicYear||!!query||!!filters.q} onReset={()=>{setQuery('');setFilters({academicYear:'',q:''});setPage(0);}} label="Bộ lọc kết quả KKHT đã công bố"><label>Tên đợt xét<input type="search" autoComplete="off" placeholder="Nhập tên đợt xét…" maxLength={200} value={query} onChange={e=>setQuery(e.target.value)} onCompositionStart={()=>setComposing(true)} onCompositionEnd={()=>setComposing(false)} onKeyDown={e=>{if(e.key==='Enter'&&!e.nativeEvent.isComposing){setFilters(old=>({...old,q:query.trim()}));setPage(0);}}}/></label></HocBongListFilters>}
  {error&&<Alert>{error}</Alert>}{(!data||pending)&&!error&&!ended&&<p role="status">Đang tải kết quả đã công bố…</p>}
  {data&&!pending&&!ended&&<div className={styles.publicationsList}><div className={styles.table} data-hb-table-region role="region" aria-label="Danh sách kết quả KKHT đã công bố" tabIndex={0}><table><thead><tr><th>Đợt xét</th><th>Công bố lúc</th><th>Danh sách đã ký</th></tr></thead><tbody>{data.items.map(p=><tr key={p.id}><td>{p.roundName}</td><td>{new Date(p.publishedAt).toLocaleString('vi-VN')}</td><td><Button variant="secondary" icon="fileText" iconOnly aria-label={'Xem danh sách đã công bố '+p.id} onClick={()=>setSelected(p)}>Xem</Button></td></tr>)}</tbody></table></div>{data.items.length===0&&<p>Chưa có kết quả KKHT được công bố.</p>}<HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang kết quả đã công bố" onChange={setPage}/></div>}
  {selected&&!pending&&!ended&&<HocBongDialog size="wide" fillHeight title="Danh sách KKHT đã công bố" onClose={()=>setSelected(null)}><p className={pdfStyles.fileName}>{selected.roundName}</p><div className={pdfStyles.preview}><PdfViewer fillContainer client={pdfClient} fileId={selected.file.id} fileName={selected.file.fileName} expectedSha256={selected.file.sha256} title="Danh sách nhận học bổng đã công bố"/></div></HocBongDialog>}
 </div>;
}
