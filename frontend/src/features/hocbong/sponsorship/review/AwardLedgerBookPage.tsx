import {useEffect,useState} from 'react';
import type {FeaturePageProps} from '../../../../shared/types/module';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {Alert} from '../../../../shared/ui/Alert';
import {DataTable,PaginationBar} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {studentError} from '../student/student-model.mjs';
import {getLedgerBook} from './api';
import type {LedgerBookPage} from './types';
import styles from '../../components/HocBongPageLayout.module.css';

const money=(amount:string)=>new Intl.NumberFormat('vi-VN').format(BigInt(amount))+' VND';
export function AwardLedgerBookPage({client}:FeaturePageProps){
 const owner=client.accountId(),generation=client.sessionGeneration?.();
 const [query,setQuery]=useState(''),[year,setYear]=useState(''),[filter,setFilter]=useState({q:'',year:''}),[page,setPage]=useState(0),[reload,setReload]=useState(0);
 const [data,setData]=useState<LedgerBookPage|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState(''),[ended,setEnded]=useState(false),[invalidYear,setInvalidYear]=useState(false);
 useEffect(()=>{setEnded(false);setData(null);setQuery('');setYear('');setFilter(old=>old.q||old.year?{q:'',year:''}:old);setPage(0);return client.onSessionEnded?.(()=>{setEnded(true);setData(null);setError('Phiên làm việc đã kết thúc.');});},[client,owner]);
 useEffect(()=>{if(ended)return;const c=new AbortController();let active=true;setLoading(true);setData(null);setError('');
  getLedgerBook(client,filter.q,filter.year,page,c.signal).then(v=>{if(active&&owner===client.accountId()&&generation===client.sessionGeneration?.())setData(v);}).catch(e=>{if(!active)return;if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setData(null);}setError(studentError(e));}).finally(()=>{if(active)setLoading(false);});
  return()=>{active=false;c.abort();};
 },[client,owner,generation,filter,page,reload,ended]);
 function search(e:React.FormEvent){e.preventDefault();const nextYear=year.trim();if(nextYear&&(!/^[0-9]{4}-[0-9]{4}$/.test(nextYear)||Number(nextYear.slice(0,4))<1||Number(nextYear.slice(5))!==Number(nextYear.slice(0,4))+1)){setInvalidYear(true);setError('Nhập năm học theo dạng 2026-2027, gồm hai năm liên tiếp.');return;}setInvalidYear(false);setFilter({q:query.trim(),year:nextYear});setPage(0);setReload(v=>v+1);}
 return <section className={styles.page}><header className={styles.pageHeader}><div><h1>Sổ học bổng đã nhận</h1><p className={styles.muted}>Tra cứu các khoản Tài trợ đã ghi sổ và điều chỉnh theo sinh viên, năm học.</p></div></header>
  {error&&<Alert>{error}</Alert>}
  {!ended&&<><form className={styles.filters} onSubmit={search}><label className={styles.search}>Mã sinh viên hoặc tên học bổng<input value={query} maxLength={200} onChange={e=>setQuery(e.target.value)}/></label><label>Năm học<input value={year} maxLength={9} placeholder="2026-2027" aria-invalid={invalidYear||undefined} onChange={e=>{setYear(e.target.value);setInvalidYear(false);}}/></label><Button type="submit">Tra cứu</Button><Button variant="secondary" icon="clear" className={styles.reset} disabled={!query&&!year&&!filter.q&&!filter.year} onClick={()=>{setQuery('');setYear('');setFilter({q:'',year:''});setInvalidYear(false);setPage(0);setReload(v=>v+1);}}>Xóa bộ lọc</Button></form>
   {loading&&<p role="status">Đang đọc sổ học bổng…</p>}{error&&!invalidYear&&<Button variant="secondary" onClick={()=>setReload(v=>v+1)}>Thử tải lại sổ</Button>}
   {data&&!data.items.length&&<div className={styles.emptyState}><h2>Chưa có khoản ghi sổ phù hợp</h2><p>Các khoản cấp được ghi vào sổ khi kết quả chính thức được công bố. Kết quả dự kiến chưa được cộng vào đây.</p></div>}
   {!!data?.items.length&&<DataTable ariaLabel="Sổ học bổng Tài trợ đã nhận"><thead><tr><th>MSSV</th><th>Năm học</th><th>Học bổng</th><th>Ghi sổ lúc</th><th>Số tiền</th><th>Loại ghi sổ</th></tr></thead><tbody>{data.items.map(row=><tr key={row.entry.id}>
    <td data-label="MSSV">{row.studentCode}</td><td data-label="Năm học">{row.academicYear}</td><td data-label="Học bổng">{row.entry.title}</td><td data-label="Ghi sổ lúc">{new Date(row.entry.recordedAt).toLocaleString('vi-VN')}</td><td data-label="Số tiền">{money(row.entry.amount)}</td><td data-label="Loại ghi sổ">{row.entry.adjustmentForId?'Điều chỉnh':'Khoản cấp'}{row.entry.adjustmentReason&&<p className={styles.muted}>{row.entry.adjustmentReason}</p>}</td>
   </tr>)}</tbody></DataTable>}
   {data&&<PaginationBar page={{number:data.page,size:data.size,totalElements:data.totalElements,totalPages:Math.ceil(data.totalElements/data.size)}} disabled={loading} onPageChange={setPage}/>}
  </>}
 </section>;
}
