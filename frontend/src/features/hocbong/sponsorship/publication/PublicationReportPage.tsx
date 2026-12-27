import {useEffect,useState} from 'react';
import type {FeaturePageProps} from '../../../../shared/types/module';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {DataTable} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {HocBongPagination} from '../../components/HocBongPagination';
import {HocBongListFilters} from '../../components/HocBongListFilters';
import {FilterChip} from '../components/FilterPopover';
import filters from '../components/ReportFilters.module.css';
import {readReport,type Report,type Publication} from './api';
import {publicationError} from './publication-model.mjs';
import {PublishedPdf} from './PublishedPdf';
import layout from '../../components/HocBongPageLayout.module.css';
import styles from './Publication.module.css';

const money=(v:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(v));
type Filter={year:string;q:string};
type ReadState={key:string;data:Report|null;error:string};
export function PublicationReportPage({client}:FeaturePageProps){
 const owner=client.accountId(),generation=client.sessionGeneration?.();
 const [query,setQuery]=useState(''),[composing,setComposing]=useState(false);
 const [filter,setFilter]=useState<Filter>({year:'',q:''}),[page,setPage]=useState(0),[tick,setTick]=useState(0);
 const [state,setState]=useState<ReadState|null>(null),[selected,setSelected]=useState<Publication|null>(null),[ended,setEnded]=useState(false),[accessError,setAccessError]=useState('');
 const key=JSON.stringify([owner,generation,filter.year,filter.q,page,tick]),current=state?.key===key?state:null,data=!composing&&query.trim()===filter.q?current?.data:null,error=accessError||current?.error;
 const filtered=!!filter.year||!!filter.q,loading=!ended&&(composing||query.trim()!==filter.q||!current);
 function accessLost(){setEnded(true);setState(null);setSelected(null);setAccessError('Phiên làm việc hoặc quyền đọc Học bổng đã thay đổi. Hãy đăng nhập lại.');}
 useEffect(()=>{setEnded(false);setState(null);setSelected(null);setAccessError('');setQuery('');setFilter({year:'',q:''});setPage(0);return client.onSessionEnded(accessLost);},[client,owner,generation]);
 useEffect(()=>{
  if(ended)return;
  const c=new AbortController();setSelected(null);
  void readReport(client,filter.year,'',page,c.signal,filter.q).then(value=>{
   if(!c.signal.aborted&&client.accountId()===owner&&client.sessionGeneration?.()===generation)setState({key,data:value,error:''});
  }).catch(e=>{
   if(c.signal.aborted||client.accountId()!==owner||client.sessionGeneration?.()!==generation)return;
   if(e instanceof ApiError&&[401,403].includes(e.status)){accessLost();return;}
   setState({key,data:null,error:publicationError(e)});
  });
  return()=>c.abort();
 },[client,key,ended,owner,generation]);
 useEffect(()=>{if(ended||composing||query.trim()===filter.q)return;const timer=setTimeout(()=>{setFilter(old=>({...old,q:query.trim()}));setPage(0);},300);return()=>clearTimeout(timer);},[query,filter.q,composing,ended]);
 function apply(next:Filter){setSelected(null);setFilter(next);setPage(0);}
 function yearChanged(year:string){apply({year,q:query.trim()});}
 function reset(){setQuery('');apply({year:'',q:''});}
 return <section className={layout.page} data-hbtt-page>
  <header className={layout.pageHeader} data-hb-page-header><div><h1>Báo cáo HB Tài trợ</h1><p className={layout.muted}>Theo dõi kết quả đã công bố và các khoản cấp chính thức đã ghi sổ theo học bổng, năm học.</p></div></header>
  {!ended&&<section className={filters.region} aria-label="Bộ lọc báo cáo HB Tài trợ">
   <HocBongListFilters year={filter.year} onYearChange={yearChanged} filtered={filtered||!!query} onReset={reset} label="Lọc báo cáo Tài trợ"><label>Tên học bổng<input type="search" autoComplete="off" placeholder="Nhập tên học bổng…" maxLength={200} value={query} onChange={e=>setQuery(e.target.value)} onCompositionStart={()=>setComposing(true)} onCompositionEnd={()=>setComposing(false)} onKeyDown={e=>{if(e.key==='Enter'&&!e.nativeEvent.isComposing)apply({...filter,q:query.trim()});}}/></label></HocBongListFilters>
   <div className={filters.summary}><div className={filters.chips} aria-label="Bộ lọc báo cáo đang áp dụng">
    {filter.year&&<FilterChip label="Bỏ lọc năm học" onRemove={()=>yearChanged('')}>Năm học: {filter.year}</FilterChip>}
    {filter.q&&<FilterChip label="Bỏ lọc từ khóa" onRemove={()=>{setQuery('');apply({...filter,q:''});}}>Từ khóa: {filter.q}</FilterChip>}
    {!filtered&&<span>Tất cả năm học · Tất cả học bổng</span>}
   </div><span role="status">{loading?'Đang cập nhật báo cáo…':data?data.totalElements+' kết quả công bố':''}</span></div>
  </section>}
  {error&&<Alert>{error}{!ended&&<Button variant="secondary" onClick={()=>setTick(v=>v+1)}>Thử lại</Button>}</Alert>}
  {data&&!ended&&<div className={styles.panel}>
   <div className={styles.stats} aria-label="Tổng hợp theo bộ lọc"><div><span>Học bổng đã công bố</span><strong>{data.summary.publications}</strong></div><div><span>Số lượt sinh viên được cấp</span><strong>{data.summary.recipients}</strong></div><div><span>Tổng giá trị đã ghi sổ</span><strong>{money(data.summary.totalAmount)} VND</strong></div></div>
   {!data.items.length?<div className={layout.emptyState}><h2>{filtered?'Chưa có kết quả phù hợp':'Chưa có học bổng được công bố'}</h2><p>{filtered?'Thử đổi năm học, học bổng hoặc xóa bộ lọc để xem tất cả kết quả.':'Kết quả sẽ xuất hiện tại đây sau khi học bổng được công bố chính thức.'}</p>{filtered&&<Button variant="secondary" onClick={reset}>Xem tất cả kết quả</Button>}</div>:<DataTable ariaLabel="Báo cáo công bố HB Tài trợ"><thead><tr><th>Học bổng</th><th>Năm học</th><th>Công bố lúc</th><th>Được cấp</th><th>Giá trị ghi sổ</th><th>Danh sách</th></tr></thead><tbody>{data.items.map(p=><tr key={p.id}><td data-label="Học bổng">{p.title}</td><td data-label="Năm học">{p.academicYear}</td><td data-label="Công bố lúc">{new Date(p.publishedAt).toLocaleString('vi-VN')}</td><td data-label="Được cấp">{p.recipients}</td><td data-hb-numeric data-label="Giá trị ghi sổ">{money(p.totalAmount)} VND</td><td data-label="Danh sách"><Button icon="fileText" iconOnly variant="secondary" aria-label={'Xem PDF '+p.title} onClick={()=>setSelected(p)}>Xem PDF</Button></td></tr>)}</tbody></DataTable>}
   <HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang báo cáo HB Tài trợ" onChange={setPage}/>
  </div>}
  {selected&&!ended&&<PublishedPdf client={client} value={selected} management onClose={()=>setSelected(null)}/>}
 </section>;
}
