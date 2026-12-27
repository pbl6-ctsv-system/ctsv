import {AcademicYearFilter} from '../sponsorship/components/AcademicYearFilter';
import {HocBongStatus} from '../components/HocBongStatus';
import {reviewTitle} from '../api/review-label.mjs';
import {useContext,useEffect,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import type {Review,ReviewView} from '../types/review';
import type {Page} from '../types/grouped-round';
import {readReview,listLatestReviews} from '../api/review';
import {ReviewHistory} from '../components/ReviewHistory';
import {id} from '../api/validation.mjs';
import {useReviewCommand,reviewMessage} from '../hooks/useReviewCommand';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {ReviewDetail,reviewLabels,reviewDate} from '../components/ReviewDetail';
import {ReviewPending} from '../components/ReviewPending';
import {HocBongPagination} from '../components/HocBongPagination';
import {usePageBreadcrumbs} from '../../../shared/ui/PageBreadcrumbs';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import styles from './KiemTraPage.module.css';
import palette from '../HocBongWorkspace.module.css';
const current=()=>new URLSearchParams(window.location.search).get('vongKiemTraId');
export function KiemTraPage({client}:FeaturePageProps){
 const [selected,setSelected]=useState(current),[page,setPage]=useState(0),[state,setState]=useState(''),[academicYear,setAcademicYear]=useState(''),[tick,setTick]=useState(0),[list,setList]=useState<Page<Review>|null>(null),[view,setView]=useState<ReviewView|null>(null),[error,setError]=useState(''),[denied,setDenied]=useState(false),[loading,setLoading]=useState(false),[history,setHistory]=useState<Review|null>(null);
 const permissions=useContext(HocBongPermissions),alive=useRef(true),heading=useRef<HTMLHeadingElement>(null);
 const canRead=permissions.some(p=>['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p));
 function navigate(key:string|null){setHistory(null);const u=new URL(window.location.href);u.search='';if(key)u.searchParams.set('vongKiemTraId',key);window.history.pushState(null,'',u.pathname+u.search);setSelected(key);setError('');}
 const command=useReviewCommand(client,async value=>{if(!alive.current)return;setView(value);navigate(value.body.review.id);setTick(n=>n+1);},()=>{setDenied(true);setView(null);setList(null);setHistory(null);});
 useEffect(()=>{alive.current=true;const back=()=>{setSelected(current());setError('');};window.addEventListener('popstate',back);const off=client.onSessionEnded(()=>{setDenied(true);setView(null);setList(null);setHistory(null);});return()=>{alive.current=false;window.removeEventListener('popstate',back);off();};},[client]);
 useEffect(()=>{if(!canRead||denied)return;const a=new AbortController();setError('');setLoading(true);if(selected){if(!id(selected)){setError('Đường dẫn hồ sơ không hợp lệ. Hãy quay về danh sách.');setLoading(false);return;}void readReview(client,selected,a.signal).then(v=>{if(!a.signal.aborted)setView(v);}).catch(failure).finally(()=>{if(!a.signal.aborted)setLoading(false);});}else{setList(null);void listLatestReviews(client,page,state,a.signal,academicYear).then(v=>{if(!a.signal.aborted)setList(v);}).catch(failure).finally(()=>{if(!a.signal.aborted)setLoading(false);});}function failure(e:unknown){if(a.signal.aborted)return;setError(reviewMessage(e));if(e instanceof ApiError&&e.status===403){setDenied(true);setView(null);setList(null);setHistory(null);}}return()=>a.abort();},[client,selected,page,state,academicYear,tick,denied,canRead]);
 useEffect(()=>{heading.current?.focus();},[selected]);
 usePageBreadcrumbs(selected?[{label:'Học bổng'},{label:'Kiểm tra kết quả KKHT',href:window.location.pathname,onSelect:()=>navigate(null)},{label:'Hồ sơ gửi kiểm tra'}]:null);
 return <div className={`${palette.workspace} ${styles.page}`}><header className={styles.header} data-hb-page-header><h1 ref={heading} tabIndex={-1}>{selected?'Hồ sơ gửi kiểm tra':'Kiểm tra kết quả KKHT'}</h1>{selected&&<div className={styles.toolbar}>{view?.body.review.id===selected&&<Button icon="history" variant="secondary" onClick={()=>setHistory(view.body.review)}>Lịch sử kiểm tra</Button>}<Button icon="back" variant="secondary" disabled={command.busy} onClick={()=>navigate(null)}>Quay lại danh sách</Button></div>}</header>
  {!canRead||denied?<Alert>Bạn không có quyền đọc hoặc xử lý hồ sơ kiểm tra Học bổng.</Alert>:<>
   {error&&<><Alert>{error}</Alert><Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Thử tải hồ sơ</Button></>}{command.error&&<Alert>{command.error}</Alert>}{command.notice&&<p role="status">{command.notice}</p>}<ReviewPending command={command}/>
   {selected?view?.body.review.id===selected?<ReviewDetail key={view.body.review.id} client={client} view={view} refreshing={loading||!!error} command={command} canOpenRound={permissions.includes('hocbong.kkht.round.read')} onRefresh={()=>setTick(n=>n+1)} onForbidden={()=>{setDenied(true);setView(null);setList(null);setHistory(null);}}/>:!error&&<p role="status">Đang tải hồ sơ…</p>:<>
    <div className={styles.filters} data-hb-filter-panel role="group" aria-label="Bộ lọc hồ sơ kiểm tra"><AcademicYearFilter value={academicYear} onChange={year=>{setAcademicYear(year);setPage(0);}}/><label>Trạng thái hồ sơ<select aria-label="Trạng thái hồ sơ" value={state} onChange={e=>{setState(e.target.value);setPage(0);}}><option value="">Tất cả trạng thái</option><option value="submitted">Chờ kiểm tra</option><option value="changes_requested">Yêu cầu sửa</option><option value="confirmed">Đã xác nhận</option></select></label><Button icon="filterClear" variant="secondary" disabled={!academicYear&&!state} onClick={()=>{setAcademicYear('');setState('');setPage(0);}}>Xóa bộ lọc</Button><Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Làm mới danh sách</Button></div>
    <p>Mỗi đợt/lần xét chỉ hiện vòng gửi mới nhất. Các vòng trước được giữ trong Lịch sử kiểm tra.</p>{!list&&!error&&<p role="status">Đang tải danh sách…</p>}{list&&<><p role="status">{list.totalElements} hồ sơ</p>{!list.items.length?<p>Không có hồ sơ phù hợp.</p>:<div className={styles.table} role="region" aria-label="Danh sách hồ sơ kiểm tra" tabIndex={0}><table><thead><tr><th scope="col">Năm học</th><th scope="col">Gửi lúc</th><th scope="col">Đợt / lần xét tham chiếu</th><th scope="col">Trạng thái</th><th scope="col">Xử lý lúc</th><th scope="col">Nội dung cần sửa</th><th scope="col">Thao tác</th></tr></thead><tbody>{list.items.map(v=><tr key={v.id}><td className={styles.academicYear}>{v.display?.academicYear??'—'}</td><td>{reviewDate(v.submittedAt)}</td><td>{reviewTitle(v)}</td><td><HocBongStatus tone={v.state==='confirmed'?'success':v.state==='changes_requested'?'warning':'info'}>{reviewLabels[v.state]}</HocBongStatus></td><td>{v.reviewedAt?reviewDate(v.reviewedAt):'—'}</td><td className={styles.reason}>{v.reason??'—'}</td><td><div className={styles.reviewActions}><Button icon="fileText" iconOnly hint="Xem hồ sơ" variant="secondary" aria-label={'Xem hồ sơ '+v.id} onClick={()=>navigate(v.id)}>Xem hồ sơ</Button><Button icon="history" iconOnly hint="Lịch sử kiểm tra" variant="secondary" aria-label={'Lịch sử kiểm tra '+v.id} onClick={()=>setHistory(v)}>Lịch sử kiểm tra</Button></div></td></tr>)}</tbody></table></div>}<HocBongPagination page={page} total={list.totalElements} size={20} label="Phân trang hồ sơ kiểm tra" onChange={setPage}/></>}
   </>}
   {history&&<ReviewHistory client={client} review={history} onClose={()=>setHistory(null)} onInspect={navigate} onForbidden={()=>{setDenied(true);setView(null);setList(null);setHistory(null);}}/>}
  </>}
 </div>;
}
