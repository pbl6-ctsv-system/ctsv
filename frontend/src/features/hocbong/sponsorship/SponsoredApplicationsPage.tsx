import {useEffect,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {Alert} from '../../../shared/ui/Alert';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {DataTable,PaginationBar} from '../../../shared/ui/kit/DataTable';
import {HocBongStatus} from '../components/HocBongStatus';
import {HocBongButton as Button} from '../components/HocBongButton';
import {SupplementPanel} from './supplements/SupplementPanel';
import {listApplications} from './supplements/api';
import type {ManagedPage} from './supplements/types';
import {APPLICATION_STATUS,studentError} from './student/student-model.mjs';
import styles from '../components/HocBongPageLayout.module.css';

export function SponsoredApplicationsPage({client}:FeaturePageProps){
 const [query,setQuery]=useState(''),[search,setSearch]=useState(''),[page,setPage]=useState(0),[reload,setReload]=useState(0),[data,setData]=useState<ManagedPage|null>(null),[id,setId]=useState<string|null>(null),[locked,setLocked]=useState(false),[loading,setLoading]=useState(false),[error,setError]=useState(''),[ended,setEnded]=useState(false);
 const heading=useRef<HTMLHeadingElement>(null);
 const owner=client.accountId();
 useEffect(()=>{heading.current?.focus({preventScroll:true});heading.current?.closest('[data-hb-viewport]')?.scrollTo({top:0});},[id]);
 useEffect(()=>{setEnded(false);return client.onSessionEnded?.(()=>{setEnded(true);setData(null);setId(null);setError('Phiên làm việc đã kết thúc.');});},[client,owner]);
 useEffect(()=>{const c=new AbortController();let active=true;if(ended)return;setLoading(true);setData(null);setError('');listApplications(client,search,page,c.signal).then(v=>{if(active&&client.accountId()===owner)setData(v);}).catch(e=>{if(active){if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setId(null);}setError(studentError(e));}}).finally(()=>{if(active)setLoading(false);});return()=>{active=false;c.abort();};},[client,owner,search,page,reload,ended]);
 return <section className={styles.page} data-hbtt-page><header className={styles.pageHeader}><div><h1 ref={heading} tabIndex={-1}>{id?'Chi tiết hồ sơ Tài trợ':'Hồ sơ và xét duyệt HB Tài trợ'}</h1><p className={styles.muted}>{id?'Kiểm tra thông tin đã nộp, yêu cầu bổ sung và đối chiếu lịch sử.':'Tìm hồ sơ theo mã sinh viên hoặc tên học bổng.'}</p></div>{id&&<Button icon="back" variant="secondary" disabled={locked} onClick={()=>{setId(null);setReload(v=>v+1);}}>Quay lại danh sách</Button>}</header>{error&&<Alert>{error}</Alert>}
  {!ended&&!id&&<><form className={styles.filters} onSubmit={e=>{e.preventDefault();if(!locked){setSearch(query.trim());setPage(0);setReload(v=>v+1);}}}><label className={styles.search}>Mã sinh viên hoặc tên học bổng<input maxLength={200} value={query} disabled={locked||ended} onChange={e=>setQuery(e.target.value)}/></label><Button type="submit" disabled={locked||ended}>Tìm hồ sơ</Button><Button variant="secondary" icon="clear" className={styles.reset} disabled={locked||ended} onClick={()=>{setQuery('');setSearch('');setPage(0);setReload(v=>v+1);}}>Xóa bộ lọc</Button></form>
   {loading&&<p role="status">Đang đọc hồ sơ…</p>}{data&&!data.items.length&&<div className={styles.emptyState}><h2>Chưa có hồ sơ phù hợp</h2><p>Điều chỉnh từ khóa hoặc chờ sinh viên nộp hồ sơ.</p></div>}
   {!!data?.items.length&&<DataTable ariaLabel="Hồ sơ học bổng Tài trợ" busy={loading}><thead><tr><th>MSSV</th><th>Họ tên</th><th>Lớp</th><th>Học bổng</th><th>Trạng thái</th><th>Thao tác</th></tr></thead><tbody>{data.items.map(r=><tr key={r.application.id}><td data-label="MSSV">{r.profile.mssv}</td><td data-label="Họ tên">{r.profile.fullName??'—'}</td><td data-label="Lớp">{r.profile.className??'—'}</td><td data-label="Học bổng">{r.application.title}</td><td data-label="Trạng thái"><HocBongStatus tone={r.application.status==='DA_RUT'?'neutral':'info'}>{APPLICATION_STATUS[r.application.status]}</HocBongStatus></td><td data-label="Thao tác"><Button icon="view" variant="secondary" aria-label={'Xem hồ sơ '+r.profile.mssv} disabled={locked} onClick={()=>setId(r.application.id)}>Xem hồ sơ</Button></td></tr>)}</tbody></DataTable>}{data&&<PaginationBar page={{number:page,size:data.size,totalElements:data.totalElements,totalPages:Math.ceil(data.totalElements/data.size)}} disabled={locked||loading} onPageChange={setPage}/>}</>}
  {!ended&&id&&<div className={styles.detailPage}><SupplementPanel key={id} client={client} id={id} management onLockedChange={setLocked} onAccessLost={message=>{setEnded(true);setId(null);setData(null);setError(message);}}/></div>}
 </section>;
}
