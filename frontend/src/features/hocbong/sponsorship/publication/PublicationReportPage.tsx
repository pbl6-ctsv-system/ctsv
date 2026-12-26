import {useEffect,useState} from 'react';
import type {FeaturePageProps} from '../../../../shared/types/module';
import {Alert} from '../../../../shared/ui/Alert';
import {DataTable} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {HocBongPagination} from '../../components/HocBongPagination';
import {listScholarships} from '../supplements/api';
import type {ScholarshipOption} from '../supplements/types';
import {readReport,type Report,type Publication} from './api';
import {publicationError} from './publication-model.mjs';
import {PublishedPdf} from './PublishedPdf';
import layout from '../../components/HocBongPageLayout.module.css';
import styles from './Publication.module.css';
const money=(v:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(v));
export function PublicationReportPage({client}:FeaturePageProps){
 const [data,setData]=useState<Report|null>(null),[year,setYear]=useState(''),[notice,setNotice]=useState(''),[filter,setFilter]=useState({year:'',notice:''}),[page,setPage]=useState(0),[tick,setTick]=useState(0),[catalogPage,setCatalogPage]=useState(0),[options,setOptions]=useState<ScholarshipOption[]>([]),[more,setMore]=useState(false),[selected,setSelected]=useState<Publication|null>(null),[error,setError]=useState(''),[catalogError,setCatalogError]=useState(''),[ended,setEnded]=useState(false);
 const owner=client.accountId();
 useEffect(()=>client.onSessionEnded(()=>{setEnded(true);setData(null);setOptions([]);setSelected(null);setError('Phiên làm việc đã kết thúc.');}),[client]);
 useEffect(()=>{const c=new AbortController();if(ended)return;void listScholarships(client,catalogPage,c.signal).then(v=>{if(!c.signal.aborted&&client.accountId()===owner){setOptions(old=>catalogPage===0?v.items:[...old,...v.items.filter(o=>!old.some(x=>x.id===o.id))]);setMore((v.page+1)*v.size<v.totalElements);}}).catch(e=>{if(!c.signal.aborted)setCatalogError(publicationError(e));});return()=>c.abort();},[client,catalogPage,ended,owner]);
 useEffect(()=>{const c=new AbortController();if(ended)return;setData(null);setSelected(null);setError('');void readReport(client,filter.year,filter.notice,page,c.signal).then(v=>{if(!c.signal.aborted&&client.accountId()===owner)setData(v);}).catch(e=>{if(!c.signal.aborted)setError(publicationError(e));});return()=>c.abort();},[client,filter,page,tick,ended,owner]);
 function reset(){setYear('');setNotice('');setFilter({year:'',notice:''});setPage(0);}
 return <section className={layout.page}><header className={layout.pageHeader}><div><h1>Báo cáo HB Tài trợ</h1><p className={layout.muted}>Theo dõi kết quả đã công bố và các khoản cấp chính thức đã ghi sổ theo học bổng, năm học.</p></div></header>
  {!ended&&<form className={styles.filters} onSubmit={e=>{e.preventDefault();setFilter({year:year.trim(),notice});setPage(0);}}><label>Năm học<input aria-label="Năm học" placeholder="Ví dụ: 2026-2027" value={year} maxLength={9} onChange={e=>setYear(e.target.value)}/></label><label>Học bổng Tài trợ<select aria-label="Học bổng Tài trợ" value={notice} onChange={e=>setNotice(e.target.value)}><option value="">Tất cả học bổng</option>{options.map(o=><option key={o.id} value={o.id}>{o.title} · {o.academicYear}</option>)}</select></label><Button type="submit" icon="view">Xem báo cáo</Button><Button variant="secondary" tone="danger" icon="close" disabled={!year&&!notice&&!filter.year&&!filter.notice} onClick={reset}>Xóa bộ lọc</Button>{more&&<Button variant="secondary" onClick={()=>setCatalogPage(v=>v+1)}>Tải thêm học bổng</Button>}</form>}
  {catalogError&&<Alert>{catalogError}</Alert>}{error&&<Alert>{error}{!ended&&<Button variant="secondary" onClick={()=>setTick(v=>v+1)}>Thử lại</Button>}</Alert>}{!data&&!error&&<p role="status">Đang tổng hợp báo cáo…</p>}
  {data&&<div className={styles.panel}><div className={styles.stats} aria-label="Tổng hợp theo bộ lọc"><div><span>Học bổng đã công bố</span><strong>{data.summary.publications}</strong></div><div><span>Số lượt sinh viên được cấp</span><strong>{data.summary.recipients}</strong></div><div><span>Tổng giá trị đã ghi sổ</span><strong>{money(data.summary.totalAmount)} VND</strong></div></div>{!data.items.length?<div className={layout.emptyState}><h2>Chưa có kết quả phù hợp</h2><p>Chỉ tổng hợp học bổng đã công bố và các khoản cấp chính thức.</p></div>:<DataTable ariaLabel="Báo cáo công bố HB Tài trợ"><thead><tr><th>Học bổng</th><th>Năm học</th><th>Công bố lúc</th><th>Được cấp</th><th>Giá trị ghi sổ</th><th>Danh sách</th></tr></thead><tbody>{data.items.map(p=><tr key={p.id}><td data-label="Học bổng">{p.title}</td><td data-label="Năm học">{p.academicYear}</td><td data-label="Công bố lúc">{new Date(p.publishedAt).toLocaleString('vi-VN')}</td><td data-label="Được cấp">{p.recipients}</td><td data-label="Giá trị ghi sổ">{money(p.totalAmount)} VND</td><td data-label="Danh sách"><Button icon="view" variant="secondary" onClick={()=>setSelected(p)}>Xem PDF</Button></td></tr>)}</tbody></DataTable>}<HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang báo cáo HB Tài trợ" onChange={setPage}/></div>}{selected&&!ended&&<PublishedPdf client={client} value={selected} management onClose={()=>setSelected(null)}/>}
 </section>;
}
