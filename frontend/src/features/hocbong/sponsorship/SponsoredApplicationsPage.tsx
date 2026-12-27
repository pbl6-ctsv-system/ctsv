import {HocBongSortHeader} from '../components/HocBongSortHeader';
import {nextOrder,type TableOrder} from '../components/table-order.mjs';
import {formatAcademicScore,academicIssue} from './components/application-context.mjs';
import {SponsoredOverview} from './SponsoredOverview';
import {useCallback,useContext,useEffect,useLayoutEffect,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {Icon} from '../../../shared/ui/Icon';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {DataTable,PaginationBar} from '../../../shared/ui/kit/DataTable';
import {HocBongModalDialog as ModalDialog} from '../components/HocBongModalDialog';
import {HocBongTabs as EditorialTabs} from '../components/HocBongTabs';
import {HocBongStatus} from '../components/HocBongStatus';
import {HocBongButton as Button} from '../components/HocBongButton';
import {SupplementPanel} from './supplements/SupplementPanel';
import {listScholarships} from './supplements/api';
import {reviewList as listApplications} from './review/api';
import {ReviewPanel} from './review/ReviewPanel';
import {ProfileIdentity} from './components/ProfileIdentity';
import {SponsoredWorkflowPage} from './council/SponsoredWorkflowPage';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {sponsoredNavigationStorage,rememberedSponsoredLocation,forgetSponsoredLocation} from '../api/sponsored-navigation.mjs';
import {STAGES,newerRootTag} from './review/review-model.mjs';
import type {ReviewPage as ManagedPage} from './review/types';
import type {ScholarshipOption} from './supplements/types';
import {APPLICATION_STATUS,studentError} from './student/student-model.mjs';
import styles from '../components/HocBongPageLayout.module.css';
import workspace from '../components/HocBongWorkspace.module.css';

const INBOX_TABS=[{id:'ALL',label:'Tất cả'},{id:'CHUA_SO_DUYET',label:'Chờ sơ duyệt'},{id:'CAN_BO_SUNG',label:'Chờ bổ sung'},{id:'CAN_SO_DUYET_LAI',label:'Có bổ sung mới'},{id:'DU_HO_SO',label:'Đủ hồ sơ'},{id:'DA_HEN',label:'Đã hẹn đối chiếu'},{id:'DA_DOI_CHIEU',label:'Đã đối chiếu'},{id:'CO_KET_QUA_DU_KIEN',label:'Có kết quả dự kiến'},{id:'DA_RUT',label:'Đã rút'}] as const;
type InboxStage=typeof INBOX_TABS[number]['id'];

export function SponsoredApplicationsPage(props:FeaturePageProps){
 return <AccountApplications key={props.client.accountId()??'anonymous'} {...props}/>;
}
function AccountApplications(props:FeaturePageProps){
 const [entrySearch]=useState(()=>rememberedSponsoredLocation(sponsoredNavigationStorage(),props.client.accountId(),location.search,props.client.sessionGeneration()));
 const fromUrl=(search=location.search)=>{const value=new URLSearchParams(search).get('hocBongId');return value&&/^[1-9][0-9]*$/.test(value)?value:null;};
 const [notice,setNotice]=useState<string|null>(()=>fromUrl(entrySearch));
 const [initialStage,setInitialStage]=useState<InboxStage>('ALL');
 useLayoutEffect(()=>{if(entrySearch!==location.search)history.replaceState(null,'',location.pathname+entrySearch+location.hash);},[entrySearch]);
 const workflowBlocked=useRef(false),workflowUrl=useRef(location.href);
 const blockWorkflow=useCallback((blocked:boolean)=>{workflowBlocked.current=blocked;workflowUrl.current=location.href;},[]);
 useEffect(()=>{const restore=()=>{if(workflowBlocked.current){history.pushState(null,'',workflowUrl.current);return;}const current=fromUrl();if(!current)forgetSponsoredLocation(sponsoredNavigationStorage(),props.client.accountId());setNotice(current);};window.addEventListener('popstate',restore);return()=>window.removeEventListener('popstate',restore);},[props.client]);
 function open(id:string|null,stage:InboxStage='ALL'){setInitialStage(stage);const url=new URL(location.href);if(id){url.searchParams.set('hocBongId',id);url.searchParams.set('buoc','ho-so');}else{url.searchParams.delete('hocBongId');url.searchParams.delete('buoc');forgetSponsoredLocation(sponsoredNavigationStorage(),props.client.accountId());}history.pushState(null,'',url);setNotice(id);}
 return <><div hidden={!!notice}><SponsoredOverview {...props} active={!notice} onOpenWorkflow={open}/></div>{notice&&<SponsoredWorkflowPage key={notice} {...props} noticeId={notice} initialStep={new URLSearchParams(location.search||entrySearch).get('buoc')??'ho-so'} onClose={()=>open(null)} onBlockedChange={blockWorkflow} renderApplications={onBlocked=><SponsoredApplicationsInbox {...props} scopedNoticeId={notice} initialStage={initialStage} onBlockedChange={onBlocked}/>}/>}</>;
}

function SponsoredApplicationsInbox({client,scopedNoticeId,onOpenWorkflow,onBlockedChange,initialStage='ALL'}:FeaturePageProps&{scopedNoticeId?:string;initialStage?:InboxStage;onOpenWorkflow?:(id:string)=>void;onBlockedChange?:(v:boolean)=>void}){
 const permissions=useContext(HocBongPermissions);
 const [stage,setStage]=useState<InboxStage>(initialStage);
 const [order,setOrder]=useState<TableOrder<'average'|'conduct'>>(null);
 const sortScores=(column:'average'|'conduct')=>{if(locked||reviewLocked||loading)return;setOrder(old=>nextOrder(old,column));setPage(0);};
 const [recordIssue,setRecordIssue]=useState(''),[reviewIssue,setReviewIssue]=useState('');
 const [composing,setComposing]=useState(false);
 const [query,setQuery]=useState(''),[search,setSearch]=useState(''),[page,setPage]=useState(0),[reload,setReload]=useState(0),[data,setData]=useState<ManagedPage|null>(null),[id,setId]=useState<string|null>(null),[locked,setLocked]=useState(false),[loading,setLoading]=useState(false),[error,setError]=useState(''),[ended,setEnded]=useState(false);
 const [noticeId,setNoticeId]=useState(scopedNoticeId??''),[scholarships,setScholarships]=useState<ScholarshipOption[]>([]),[catalogPage,setCatalogPage]=useState(0),[catalogReload,setCatalogReload]=useState(0),[catalogLoading,setCatalogLoading]=useState(false),[catalogMore,setCatalogMore]=useState(false),[catalogError,setCatalogError]=useState('');
 const listKey=useRef('');
 const previousStep=useRef(false),knownListTag=useRef<string|undefined>(undefined);
 function refreshCountsOnAdvance(tag:string){if(knownListTag.current&&newerRootTag(knownListTag.current,tag)!==knownListTag.current){knownListTag.current=tag;setReload(v=>v+1);}}
 const [tab,setTab]=useState<'record'|'review'>('record'),[recordStep,setRecordStep]=useState(false),[reviewStep,setReviewStep]=useState(false);
 const recordDialog=useCallback((open:boolean)=>{setRecordStep(open);if(open)setTab('record');},[]);
 const reviewDialog=useCallback((open:boolean)=>{setReviewStep(open);if(open)setTab('review');},[]);
 useEffect(()=>{const step=recordStep||reviewStep;if(previousStep.current&&!step&&id){const target=document.getElementById('hbtt-profile-tab-'+tab);target?.focus({preventScroll:true});target?.scrollIntoView({block:'nearest'});}previousStep.current=step;},[recordStep,reviewStep,id,tab]);
 const [reviewLocked,setReviewLocked]=useState(false),[rootTag,setRootTag]=useState<string|undefined>(),[reviewTag,setReviewTag]=useState<string|undefined>(),[supplementTag,setSupplementTag]=useState<string|undefined>();
 const queueId=scopedNoticeId?'hbtt-workflow-queue':'hbtt-queue';
 const owner=client.accountId();
 useEffect(()=>{if(locked||reviewLocked||ended||composing)return;const timer=setTimeout(()=>{const next=query.trim();if(next!==search){setSearch(next);setPage(0);}},250);return()=>clearTimeout(timer);},[query,search,composing,locked,reviewLocked,ended]);
 useEffect(()=>{setEnded(false);setScholarships([]);setCatalogPage(0);setCatalogMore(false);setNoticeId(scopedNoticeId??'');setStage(initialStage);return client.onSessionEnded?.(()=>{setEnded(true);setData(null);setId(null);setScholarships([]);setCatalogError('');setError('Phiên làm việc đã kết thúc.');});},[client,owner,scopedNoticeId,initialStage]);
 useEffect(()=>{onBlockedChange?.(!!id||locked||reviewLocked);return()=>onBlockedChange?.(false);},[id,locked,reviewLocked,onBlockedChange]);
 useEffect(()=>{const c=new AbortController();let active=true;if(ended)return;setLoading(true);const key=JSON.stringify([owner,search,page,noticeId,stage,order]);if(listKey.current!==key){setData(null);listKey.current=key;}setError('');listApplications(client,search,page,c.signal,noticeId,stage==='ALL'?'':stage,order).then(v=>{if(active&&client.accountId()===owner)setData(v);}).catch(e=>{if(active){if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setId(null);}setError(studentError(e));}}).finally(()=>{if(active)setLoading(false);});return()=>{active=false;c.abort();};},[client,owner,search,page,reload,ended,noticeId,stage,order]);
 useEffect(()=>{const c=new AbortController();let active=true;if(ended||scopedNoticeId)return;setCatalogLoading(true);setCatalogError('');
  listScholarships(client,catalogPage,c.signal).then(v=>{if(active&&client.accountId()===owner){setScholarships(old=>catalogPage===0?v.items:[...old,...v.items.filter(n=>!old.some(o=>o.id===n.id))]);setCatalogMore((v.page+1)*v.size<v.totalElements);}}).catch(e=>{if(active&&client.accountId()===owner){if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setId(null);setData(null);setScholarships([]);setError(studentError(e));}setCatalogError(studentError(e));}}).finally(()=>{if(active)setCatalogLoading(false);});return()=>{active=false;c.abort();};
 },[client,owner,catalogPage,catalogReload,ended]);
 const selectedRow=data?.items.find(row=>row.application.id===id);
 useEffect(()=>{setRecordIssue('');setReviewIssue('');},[id]);
 return <section className={styles.page} data-hbtt-page>{!scopedNoticeId&&<header className={styles.pageHeader} data-hb-page-header><div><h1>Hồ sơ và xét duyệt HB Tài trợ</h1><p className={styles.muted}>Xử lý hồ sơ hoặc chọn một học bổng để mở toàn bộ quy trình Hội đồng và ký kết quả.</p></div></header>}{error&&<Alert>{error}</Alert>}
  {!ended&&<div className={styles.collection} data-hb-collection><form className={styles.filters} data-hb-filter-toolbar role="search" aria-label="Tìm và lọc hồ sơ Tài trợ" onSubmit={e=>{e.preventDefault();if(!locked&&!reviewLocked&&!composing){setSearch(query.trim());setPage(0);}}}><div className={styles.workflowPicker}>{!scopedNoticeId&&<label>Học bổng Tài trợ<select id="hbtt-application-filter" aria-label="Học bổng Tài trợ" value={noticeId} disabled={locked||reviewLocked||ended||catalogLoading&&!scholarships.length} onChange={e=>{setNoticeId(e.target.value);setPage(0);}}><option value="">Tất cả học bổng</option>{scholarships.map(n=><option key={n.id} value={n.id}>{n.title} · {n.academicYear}</option>)}</select></label>}{!scopedNoticeId&&permissions.includes('hocbong.taitro.decision.manage')&&<Button hint="Chọn một học bổng để theo dõi hồ sơ, Hội đồng, ký và công bố theo từng bước." disabled={!noticeId||locked||reviewLocked||ended} onClick={()=>noticeId&&onOpenWorkflow?.(noticeId)}>Mở quy trình học bổng<Icon name="arrow" size={18}/></Button>}</div><div className={styles.searchTools}><label className={styles.search}>Mã sinh viên hoặc tên học bổng<input type="search" maxLength={200} value={query} disabled={locked||reviewLocked||ended} onChange={e=>setQuery(e.target.value)} onCompositionStart={()=>setComposing(true)} onCompositionEnd={e=>{setQuery(e.currentTarget.value);setComposing(false);}} onKeyDown={e=>{if(e.key==='Enter'&&e.nativeEvent.isComposing)e.preventDefault();}}/></label></div></form>{catalogLoading&&<p role="status">Đang đọc danh mục học bổng…</p>}{catalogError&&<Alert>Không tải được danh mục học bổng. {catalogError}</Alert>}{(catalogMore||catalogError)&&<div className={styles.actions}><Button variant="secondary" icon="reload" disabled={locked||reviewLocked||ended||catalogLoading} onClick={()=>catalogError?setCatalogReload(v=>v+1):setCatalogPage(v=>v+1)}>{catalogError?'Tải lại danh mục học bổng':'Tải thêm học bổng'}</Button></div>}
   {query.trim()!==search&&<p className={styles.muted}>Từ khóa chưa áp dụng. Nhấn Tìm hồ sơ để cập nhật danh sách và số lượng trên các tab.</p>}<EditorialTabs baseId={queueId} ariaLabel="Tiến độ xử lý hồ sơ" scrollable tabs={INBOX_TABS.map(t=>({...t,disabled:ended,count:data?.stageCounts[t.id]??null}))} activeTab={stage} onSelect={next=>{setStage(next);setPage(0);}}/>
   <section className={styles.listPage} id={queueId+'-panel-'+stage} role="tabpanel" aria-labelledby={queueId+'-tab-'+stage}>{loading&&<p role="status">Đang đọc hồ sơ…</p>}{data&&!data.items.length&&<div className={styles.emptyState}><h2>Chưa có hồ sơ phù hợp</h2><p>Điều chỉnh từ khóa hoặc chờ sinh viên nộp hồ sơ.</p></div>}
   {!!data?.items.length&&<DataTable ariaLabel="Hồ sơ học bổng Tài trợ" busy={loading}><thead><tr><th>MSSV</th><th>Họ tên</th><th>Lớp</th><HocBongSortHeader label="ĐTB" column="average" order={order} onSort={sortScores} disabled={locked||reviewLocked||loading}/><HocBongSortHeader label="ĐRL" column="conduct" order={order} onSort={sortScores} disabled={locked||reviewLocked||loading}/><th>Học bổng</th><th>Trạng thái</th><th>Tiến độ xử lý</th><th>Thao tác</th></tr></thead><tbody>{data.items.map(r=><tr key={r.application.id}><td data-label="MSSV">{r.profile.mssv}</td><td data-label="Họ tên">{r.profile.fullName??'—'}</td><td data-label="Lớp">{r.profile.className??'—'}</td><td data-label="ĐTB" className={styles.scoreCell} title={r.academic?(academicIssue(r.academic.status)||r.academic.semesterName||undefined):"Chưa có dữ liệu điểm"}>{formatAcademicScore(r.academic?.average)}</td><td data-label="ĐRL" className={styles.scoreCell} title={r.academic?(academicIssue(r.academic.status)||r.academic.semesterName||undefined):"Chưa có dữ liệu điểm"}>{formatAcademicScore(r.academic?.conduct)}</td><td data-label="Học bổng">{r.application.title}</td><td data-label="Trạng thái"><HocBongStatus tone={r.application.status==='DA_RUT'?'neutral':'info'}>{APPLICATION_STATUS[r.application.status]}</HocBongStatus></td><td data-label="Tiến độ xử lý">{STAGES[r.review.stage]}</td><td data-label="Thao tác"><Button icon="fileText" iconOnly variant="secondary" aria-label={'Xem hồ sơ '+r.profile.mssv} disabled={locked||reviewLocked} onClick={()=>{knownListTag.current=r.application.etag;setRootTag(r.application.etag);setReviewTag(undefined);setSupplementTag(undefined);setTab('record');setId(r.application.id);}}>Xem hồ sơ</Button></td></tr>)}</tbody></DataTable>}{data&&<div className={styles.collectionFooter}><PaginationBar page={{number:page,size:data.size,totalElements:data.totalElements,totalPages:Math.ceil(data.totalElements/data.size)}} disabled={locked||reviewLocked||loading} onPageChange={setPage}/></div>}</section></div>}
  {!ended&&id&&<ModalDialog returnFocusId={scopedNoticeId?undefined:"hbtt-application-filter"} title="Chi tiết hồ sơ Tài trợ" size="xl" busy={recordStep||reviewStep} onClose={()=>{if(!recordStep&&!reviewStep){setLocked(false);setReviewLocked(false);setId(null);setReload(v=>v+1);}}} footer={<div className={workspace.footer}><span className={workspace.help}>{recordStep||reviewStep?'Hoàn tất hoặc hủy thao tác đang mở để trở về hồ sơ.':'Đóng để trở về danh sách; bộ lọc và trang hiện tại được giữ lại.'}</span><Button variant="secondary" disabled={recordStep||reviewStep} onClick={()=>{setLocked(false);setReviewLocked(false);setId(null);setReload(v=>v+1);}}>Đóng hồ sơ</Button></div>}>
   <div className={`${workspace.profile} ${workspace.inspector}`} data-hb-profile-inspector data-task={recordStep||reviewStep}>
    {((tab!=='record'&&recordIssue)||(tab!=='review'&&reviewIssue))&&<div className={workspace.profileFeedback}>{tab!=='record'&&recordIssue&&<Alert>{recordIssue}<Button variant="secondary" disabled={recordStep||reviewStep} onClick={()=>setTab('record')}>Mở thông tin và bổ sung</Button></Alert>}{tab!=='review'&&reviewIssue&&<Alert>{reviewIssue}<Button variant="secondary" disabled={recordStep||reviewStep} onClick={()=>setTab('review')}>Mở sơ duyệt và đối chiếu</Button></Alert>}</div>}
    <aside className={workspace.profileSidebar} aria-label="Thông tin sinh viên">{selectedRow&&<ProfileIdentity profile={selectedRow.profile} title={selectedRow.application.title} status={selectedRow.application.status} submittedAt={selectedRow.application.submittedAt} compact={recordStep||reviewStep}/>}</aside><div className={workspace.profileContent}><div hidden={recordStep||reviewStep}><EditorialTabs baseId="hbtt-profile" ariaLabel="Nội dung hồ sơ" tabs={[{id:'record',label:'Thông tin và bổ sung'},{id:'review',label:'Sơ duyệt và đối chiếu'}]} activeTab={tab} onSelect={setTab}/></div>
    <div id="hbtt-profile-panel-record" role="tabpanel" aria-labelledby="hbtt-profile-tab-record" hidden={tab!=='record'}><SupplementPanel onIssue={setRecordIssue} key={id} client={client} id={id} management embedded etag={rootTag} externalBlocked={reviewLocked||reviewTag!==rootTag||supplementTag!==rootTag} onUpdated={a=>{refreshCountsOnAdvance(a.etag);setSupplementTag(a.etag);setRootTag(old=>newerRootTag(old,a.etag));}} onLockedChange={setLocked} onDialogChange={recordDialog} onAccessLost={message=>{setEnded(true);setId(null);setData(null);setScholarships([]);setCatalogError('');setError(message);}}/></div>
    <div id="hbtt-profile-panel-review" role="tabpanel" aria-labelledby="hbtt-profile-tab-review" hidden={tab!=='review'}><ReviewPanel onIssue={setReviewIssue} key={id+'review'} client={client} id={id} embedded etag={rootTag} externalBlocked={locked||supplementTag!==rootTag||reviewTag!==rootTag} onUpdated={tag=>{refreshCountsOnAdvance(tag);setReviewTag(tag);setRootTag(old=>newerRootTag(old,tag));}} onLockedChange={setReviewLocked} onDialogChange={reviewDialog} onAccessLost={message=>{setEnded(true);setId(null);setData(null);setError(message);}}/></div>
   </div></div>
  </ModalDialog>}
 </section>;
}
