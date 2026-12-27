import {useEffect,useId,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../../shared/types/module';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {DataTable,PaginationBar} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {AcademicYearFilter} from '../components/AcademicYearFilter';
import {FilterChip,FilterGlyph} from '../components/FilterPopover';
import filters from '../components/ReportFilters.module.css';
import {studentError} from '../student/student-model.mjs';
import {getLedgerBook} from './api';
import type {LedgerBookPage} from './types';
import styles from '../../components/HocBongPageLayout.module.css';

const money=(amount:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(amount))+' VND';
type ReadState={key:string;data:LedgerBookPage|null;error:string};
export function AwardLedgerBookPage({client}:FeaturePageProps){
 const owner=client.accountId(),generation=client.sessionGeneration?.(),inputId=useId(),input=useRef<HTMLInputElement>(null);
 const [query,setQuery]=useState(''),[composing,setComposing]=useState(false),[filter,setFilter]=useState({q:'',year:'',entryType:''}),[page,setPage]=useState(0),[reload,setReload]=useState(0);
 const [state,setState]=useState<ReadState|null>(null),[ended,setEnded]=useState(false),[accessError,setAccessError]=useState('');
 const key=JSON.stringify([owner,generation,filter,page,reload]),current=state?.key===key?state:null,data=current?.data,error=accessError||current?.error;
 const pending=composing||query.trim()!==filter.q,loading=!ended&&(pending||!current),filtered=!!filter.q||!!filter.year||!!filter.entryType;
 useEffect(()=>{setEnded(false);setState(null);setQuery('');setAccessError('');setFilter({q:'',year:'',entryType:''});setPage(0);return client.onSessionEnded?.(()=>{setEnded(true);setState(null);setQuery('');setAccessError('Phiên làm việc đã kết thúc. Đăng nhập lại để tiếp tục.');});},[client,owner,generation]);
 useEffect(()=>{
  if(ended||composing||query.trim()===filter.q)return;
  const timer=window.setTimeout(()=>{setFilter(old=>({...old,q:query.trim()}));setPage(0);},300);
  return()=>window.clearTimeout(timer);
 },[query,filter.q,ended,composing]);
 useEffect(()=>{
  if(ended)return;
  const c=new AbortController();
  void getLedgerBook(client,filter.q,filter.year,page,c.signal,filter.entryType).then(value=>{
   if(!c.signal.aborted&&owner===client.accountId()&&generation===client.sessionGeneration?.())setState({key,data:value,error:''});
  }).catch(e=>{
   if(c.signal.aborted||owner!==client.accountId()||generation!==client.sessionGeneration?.())return;
   if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setState(null);setQuery('');setAccessError('Bạn không còn quyền đọc sổ Học bổng. Hãy đăng nhập hoặc tải lại quyền.');return;}
   setState({key,data:null,error:studentError(e)});
  });
  return()=>c.abort();
 },[client,key,ended,owner,generation]);
 function applyQuery(value=query){setQuery(value);setFilter(old=>({...old,q:value.trim()}));setPage(0);}
 function reset(){setQuery('');setFilter({q:'',year:'',entryType:''});setPage(0);}
 return <section className={styles.page} data-hbtt-page>
  <header className={styles.pageHeader} data-hb-page-header><div><h1>Sổ học bổng đã nhận</h1><p className={styles.muted}>Tra cứu các khoản Tài trợ đã ghi sổ và điều chỉnh theo sinh viên, năm học.</p></div></header>
  {!ended&&<section className={filters.region} aria-label="Bộ lọc sổ học bổng">
   <form className={filters.bar} data-hb-filter-toolbar role="search" aria-label="Tìm khoản học bổng đã ghi sổ" onSubmit={event=>{event.preventDefault();if(!composing)applyQuery();}}>
    <div className={`${filters.field} ${filters.search}`}><label htmlFor={inputId}>Mã sinh viên hoặc tên học bổng</label><div className={filters.searchBox}><FilterGlyph kind="search"/><input data-hb-search-integrated ref={input} id={inputId} type="search" autoComplete="off" placeholder="Nhập MSSV hoặc tên học bổng…" maxLength={200} value={query} onChange={e=>setQuery(e.target.value)} onCompositionStart={()=>setComposing(true)} onCompositionEnd={e=>{setQuery(e.currentTarget.value);setComposing(false);}} onKeyDown={e=>{if(e.key==='Enter'&&e.nativeEvent.isComposing)e.preventDefault();}}/>{query&&<button type="button" className={filters.clearInput} aria-label="Xóa từ khóa tìm kiếm" onClick={()=>{applyQuery('');input.current?.focus();}}><FilterGlyph kind="close"/></button>}</div></div>
    <AcademicYearFilter value={filter.year} onChange={year=>{setFilter(old=>({...old,q:query.trim(),year}));setPage(0);}}/>
    <label className={filters.field}>Loại ghi sổ<select aria-label="Loại ghi sổ" value={filter.entryType} onChange={e=>{setFilter(old=>({...old,q:query.trim(),entryType:e.target.value}));setPage(0);}}><option value="">Tất cả loại ghi sổ</option><option value="grant">Khoản cấp</option><option value="adjustment">Điều chỉnh</option></select></label>
    <Button type="button" variant="secondary" icon="filterClear" tone="danger" disabled={!query&&!filtered} onClick={reset}>Xóa bộ lọc</Button>
   </form>
   <div className={filters.summary}><div className={filters.chips} aria-label="Bộ lọc sổ đang áp dụng">
    {filter.q&&<FilterChip label="Bỏ lọc từ khóa" onRemove={()=>applyQuery('')}>Từ khóa: {filter.q}</FilterChip>}
    {filter.year&&<FilterChip label="Bỏ lọc năm học" onRemove={()=>{setFilter(old=>({...old,year:''}));setPage(0);}}>Năm học: {filter.year}</FilterChip>}
    {filter.entryType&&<FilterChip label="Bỏ lọc loại ghi sổ" onRemove={()=>{setFilter(old=>({...old,entryType:''}));setPage(0);}}>{filter.entryType==='grant'?'Khoản cấp':'Điều chỉnh'}</FilterChip>}
    {!filtered&&<span>Tất cả năm học · Tất cả khoản ghi sổ</span>}
   </div><span role="status">{loading?'Đang tìm khoản ghi sổ…':data?data.totalElements+' khoản ghi sổ':''}</span></div>
  </section>}
  {error&&<Alert>{error}{!ended&&<Button variant="secondary" onClick={()=>setReload(v=>v+1)}>Thử tải lại sổ</Button>}</Alert>}
  {!ended&&data&&<>
   {!data.items.length&&<div className={styles.emptyState}><h2>{filtered?'Không tìm thấy khoản ghi sổ phù hợp':'Chưa có khoản học bổng được ghi sổ'}</h2><p>{filtered?'Thử đổi từ khóa, năm học hoặc xóa bộ lọc để xem tất cả khoản ghi sổ.':'Các khoản cấp sẽ xuất hiện tại đây sau khi kết quả chính thức được công bố.'}</p>{filtered&&<Button variant="secondary" onClick={reset}>Xem tất cả khoản ghi sổ</Button>}</div>}
   {!!data.items.length&&<DataTable ariaLabel="Sổ học bổng Tài trợ đã nhận"><thead><tr><th>MSSV</th><th>Năm học</th><th>Học bổng</th><th>Ghi sổ lúc</th><th>Số tiền</th><th>Loại ghi sổ</th></tr></thead><tbody>{data.items.map(row=><tr key={row.entry.id}>
    <td data-label="MSSV">{row.studentCode}</td><td data-label="Năm học">{row.academicYear}</td><td data-label="Học bổng">{row.entry.title}</td><td data-label="Ghi sổ lúc">{new Date(row.entry.recordedAt).toLocaleString('vi-VN')}</td><td data-hb-numeric data-label="Số tiền">{money(row.entry.amount)}</td><td data-label="Loại ghi sổ">{row.entry.adjustmentForId?'Điều chỉnh':'Khoản cấp'}{row.entry.adjustmentReason&&<p className={styles.muted}>{row.entry.adjustmentReason}</p>}</td>
   </tr>)}</tbody></DataTable>}
   <PaginationBar page={{number:data.page,size:data.size,totalElements:data.totalElements,totalPages:Math.ceil(data.totalElements/data.size)}} disabled={loading} onPageChange={setPage}/>
  </>}
 </section>;
}
