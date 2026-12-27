import {useEffect,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import type {Stage} from './review/types';
import type {ScholarshipOption} from './supplements/types';
import {readOverview,type Overview} from './review/overview-api';
import {listScholarships} from './supplements/api';
import {AcademicYearFilter} from './components/AcademicYearFilter';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {HocBongModalDialog as Modal} from '../components/HocBongModalDialog';
import {studentError} from './student/student-model.mjs';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {Icon} from '../../../shared/ui/Icon';
import layout from '../components/HocBongPageLayout.module.css';
import styles from './SponsoredOverview.module.css';
const tasks:[Stage,string,string][]=[
 ['CHUA_SO_DUYET','Chờ sơ duyệt','Kiểm tra các hồ sơ nộp lần đầu.'],
 ['CAN_SO_DUYET_LAI','Có bổ sung mới','Xem lại hồ sơ sau khi sinh viên bổ sung.'],
 ['CAN_BO_SUNG','Chờ bổ sung','Theo dõi các yêu cầu đang chờ sinh viên phản hồi.'],
 ['DU_HO_SO','Đủ hồ sơ','Chuẩn bị lịch đối chiếu bản gốc.'],
 ['DA_HEN','Đã hẹn đối chiếu','Kiểm tra lịch hẹn và ghi nhận kết quả đối chiếu.'],
 ['DA_DOI_CHIEU','Đã đối chiếu','Lưu kết quả dự kiến cho các hồ sơ đã kiểm tra.'],
 ['CO_KET_QUA_DU_KIEN','Có kết quả dự kiến','Rà soát danh sách để trình Hội đồng.'],
 ['DA_RUT','Đã rút','Tra cứu hồ sơ sinh viên đã rút.'],
];
const taskGroups = [
 {id:'review',title:'Sơ duyệt',description:'Kiểm tra và hoàn thiện hồ sơ.',icon:'clipboard-check',tasks:tasks.slice(0,4)},
 {id:'verification',title:'Đối chiếu bản gốc',description:'Theo dõi lịch hẹn và đối chiếu.',icon:'calendar',tasks:tasks.slice(4,6)},
 {id:'results',title:'Kết quả và lưu trữ',description:'Rà soát kết quả, tra cứu hồ sơ.',icon:'folder',tasks:tasks.slice(6)},
] as const;
export function SponsoredOverview({client,active,onOpenWorkflow}:FeaturePageProps&{active:boolean;onOpenWorkflow:(id:string,stage:'ALL'|Stage)=>void}){
 const [year,setYear]=useState(''),[notice,setNotice]=useState(''),[tick,setTick]=useState(0),[ended,setEnded]=useState(false),[error,setError]=useState('');
 const [catalogPage,setCatalogPage]=useState(0),[more,setMore]=useState(false);
 const [pinned,setPinned]=useState<ScholarshipOption>();
 const [catalog,setCatalog]=useState<ScholarshipOption[]>([]),[catalogError,setCatalogError]=useState(''),[catalogLoading,setCatalogLoading]=useState(true);
 const [result,setResult]=useState<{key:string;body:Overview}|null>(null),[pick,setPick]=useState<Stage|null>(null);
 const owner=client.accountId(),key=JSON.stringify([owner,year,notice,tick,active]),data=result?.key===key?result.body:null;
 useEffect(()=>client.onSessionEnded(()=>{setEnded(true);setResult(null);setCatalog([]);setPick(null);}),[client]);
 useEffect(()=>{if(!active||ended){setCatalogLoading(false);return;}const a=new AbortController();setCatalogLoading(true);setCatalogError('');
  void listScholarships(client,catalogPage,a.signal,year).then(value=>{
   if(a.signal.aborted||client.accountId()!==owner)return;
   setCatalog(old=>Array.from(new Map([...(catalogPage?old:[]),...value.items].map(n=>[n.id,n])).values()));
   setMore((catalogPage+1)*value.size<value.totalElements);
  }).catch(e=>{if(!a.signal.aborted){setCatalogError(studentError(e));if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setResult(null);}}}).finally(()=>{if(!a.signal.aborted)setCatalogLoading(false);});
  return()=>a.abort();
 },[client,owner,tick,ended,active,year,catalogPage]);
 useEffect(()=>{if(!active||ended)return;const a=new AbortController();setResult(null);setError('');
  void readOverview(client,notice,year,a.signal).then(body=>{if(!a.signal.aborted&&client.accountId()===owner)setResult({key,body});}).catch(e=>{if(!a.signal.aborted){setError(studentError(e));if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setCatalog([]);setPick(null);}}});return()=>a.abort();
 },[client,owner,active,ended,key,notice,year]);
 const names=new Map(catalog.map(n=>[n.id,n]));
 if(pinned&&notice===pinned.id&&!names.has(notice))names.set(notice,pinned);
 const options=[...names.values()];
 const candidates=pick&&data?data.scholarships.filter(n=>n.stageCounts[pick]>0):[];
 function open(stage:Stage){if(!data)return;const matching=data.scholarships.filter(n=>n.stageCounts[stage]>0);if(matching.length===1)onOpenWorkflow(matching[0].noticeId,stage);else if(matching.length>1)setPick(stage);}
 return <section className={`${layout.page} ${styles.overview}`} data-hbtt-page>
  <header className={layout.pageHeader} data-hb-page-header><div><h1>Hồ sơ và xét duyệt HB Tài trợ</h1><p className={layout.muted}>Theo dõi công việc và mở quy trình của học bổng cần xử lý.</p></div></header>
  {!ended&&<div className={styles.filters} data-hb-filter-toolbar><AcademicYearFilter value={year} onChange={v=>{setYear(v);setCatalogPage(0);setCatalog([]);setMore(false);setPick(null);}}/>
   <label className={styles.scholarship}>Học bổng Tài trợ<select id="hbtt-overview-scholarship" aria-label="Học bổng Tài trợ" value={notice} disabled={catalogLoading} onChange={e=>{setPinned(names.get(e.target.value));setNotice(e.target.value);setPick(null);}}><option value="">Tất cả học bổng</option>{options.map(n=><option key={n.id} value={n.id}>{n.title} · {n.academicYear}</option>)}</select></label>
   {more&&<Button variant="secondary" disabled={catalogLoading} onClick={()=>setCatalogPage(p=>p+1)}>Tải thêm học bổng</Button>}
   <Button icon="filterClear" variant="secondary" disabled={!year&&!notice} onClick={()=>{setYear('');setNotice('');setPinned(undefined);setCatalogPage(0);setMore(false);setPick(null);}}>Xóa bộ lọc</Button>
   <Button className={styles.openWorkflow} icon="next" disabled={!notice||catalogLoading} onClick={()=>onOpenWorkflow(notice,'ALL')}>Mở quy trình học bổng</Button>
  </div>}
  {(error||catalogError)&&<Alert>{error||catalogError}<Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Thử lại</Button></Alert>}
  {ended?<Alert>Phiên làm việc hoặc quyền truy cập đã thay đổi. Vui lòng đăng nhập lại.</Alert>:!data&&!error?<div className={styles.loading} role="status" aria-busy="true"><p>Đang tổng hợp hồ sơ…</p><div aria-hidden="true"/><div aria-hidden="true"/><div aria-hidden="true"/></div>:data&&<>
   <div className={styles.summaryRow}>
    <p role="status" className={styles.summary}><strong>{data.stageCounts.ALL}</strong> hồ sơ trong phạm vi đang chọn <span className={styles.summaryScope}>· {data.scholarships.length} học bổng có hồ sơ</span></p>
    <span className={styles.guide}><Icon name="arrow" size={14}/> Chọn trạng thái có hồ sơ để xử lý</span>
   </div>
   {year&&notice&&names.has(notice)&&names.get(notice)!.academicYear!==year&&<p className={layout.muted}>Học bổng đã chọn thuộc năm {names.get(notice)!.academicYear}. Đổi hoặc xóa một bộ lọc để xem hồ sơ.</p>}
   {data.stageCounts.ALL===0&&<div className={styles.empty} role="status"><Icon name="folder" size={20}/><div><strong>Chưa có hồ sơ trong phạm vi này</strong><p>Chọn năm học, học bổng khác hoặc xóa bộ lọc để xem lại.</p></div></div>}
   <div className={styles.board} aria-label="Tổng quan tiến độ hồ sơ">{taskGroups.map(group=><section key={group.id} className={styles.taskGroup} aria-labelledby={'hbtt-group-'+group.id}>
    <div className={styles.groupHeading}><Icon name={group.icon} size={20}/><div><h2 id={'hbtt-group-'+group.id}>{group.title}</h2><p>{group.description}</p></div></div>
    <div className={styles.tasks}>{group.tasks.map(([stage,title,description])=><article key={stage} className={styles.task} data-hb-task-active={data.stageCounts[stage]>0||undefined}>
     <div className={styles.metric}><strong>{data.stageCounts[stage]}</strong><small>hồ sơ</small></div>
     <div className={styles.taskContent}><h3>{title}</h3><p>{description}</p></div>
     <Button id={'hbtt-task-'+stage} className={styles.taskLink} icon="next" variant="secondary" aria-label={'Xem hồ sơ '+title.toLocaleLowerCase('vi')} title={data.stageCounts[stage]===0?'Chưa có hồ sơ ở trạng thái này':'Xem hồ sơ '+title.toLocaleLowerCase('vi')} disabled={data.stageCounts[stage]===0} onClick={()=>open(stage)}><span className={styles.srOnly}>Xem hồ sơ</span></Button>
    </article>)}</div>
   </section>)}</div>
  </>}
  {pick&&data&&<Modal title={'Chọn học bổng — '+tasks.find(t=>t[0]===pick)![1]} onClose={()=>setPick(null)} size="lg" returnFocusId={'hbtt-task-'+pick} footer={<Button variant="secondary" onClick={()=>setPick(null)}>Đóng</Button>}><p>Chọn học bổng để mở đúng danh sách hồ sơ cần xử lý.</p><div className={styles.choices}>{candidates.map(n=><article key={n.noticeId}><div><strong>{n.title??names.get(n.noticeId)?.title??'Học bổng #'+n.noticeId}</strong><p>{n.academicYear??names.get(n.noticeId)?.academicYear??'—'} · {n.stageCounts[pick]} hồ sơ</p></div><Button icon="next" onClick={()=>{const stage=pick;setPick(null);onOpenWorkflow(n.noticeId,stage);}}>Mở hồ sơ</Button></article>)}</div></Modal>}
 </section>;
}
