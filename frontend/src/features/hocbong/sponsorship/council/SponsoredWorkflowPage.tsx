import {useCallback,useContext,useEffect,useRef,useState,type ReactNode} from 'react';
import type {FeaturePageProps} from '../../../../shared/types/module';
import {HocBongProcessNavigation} from '../../components/HocBongProcessNavigation';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {HocBongPermissions} from '../../access/HocBongPermissions';
import {KyBienBanPage} from '../../pages/KyBienBanPage';
import {readMinutes,type MinutesDetail} from '../../api/minutes-signing';
import {readPublicationStatus} from '../publication/api';
import {PublicationPanel} from '../publication/PublicationPanel';
import {CouncilPanel} from './CouncilPanel';
import {exportCouncil,type CouncilSummary} from './api';
import {workflowProgress} from './workflow-progress.mjs';
import {studentError} from '../student/student-model.mjs';
import {sponsoredNavigationStorage,rememberSponsoredLocation,forgetSponsoredLocation} from '../../api/sponsored-navigation.mjs';
import layout from '../../components/HocBongPageLayout.module.css';
import styles from './SponsoredWorkflowPage.module.css';

const steps=[
 {id:'ho-so',label:'1. Hồ sơ và sơ duyệt',title:'Hồ sơ và sơ duyệt',help:'Kiểm tra hồ sơ, yêu cầu bổ sung, đối chiếu bản gốc và lưu kết quả dự kiến cho từng sinh viên.'},
 {id:'trinh-hoi-dong',label:'2. Danh sách trình Hội đồng',title:'Danh sách trình Hội đồng',help:'Rà soát kết quả dự kiến, chốt danh sách và xuất Excel mang đến cuộc họp. Các quyết định cuối được cập nhật ở bước tiếp theo.'},
 {id:'ket-qua-hoi-dong',label:'3. Kết quả Hội đồng',title:'Kết quả sau cuộc họp Hội đồng',help:'Đối chiếu với danh sách dự kiến, cập nhật Cấp / Không cấp và lý do theo kết luận cuộc họp. Lưu thay đổi rồi xác nhận trước khi ký biên bản.'},
 {id:'ky-bien-ban',label:'4. Ký biên bản',title:'Ký biên bản cuộc họp',help:'Sau khi xác nhận kết quả Hội đồng, chuyên viên tải PDF biên bản đã chuẩn bị. Chuyên viên ký trước, Phó Hiệu trưởng ký sau.'},
 {id:'danh-sach-nhan',label:'5. Danh sách nhận học bổng',title:'Danh sách nhận học bổng',help:'Khi biên bản đủ chữ ký, xuất Excel kết quả cuối và chuẩn bị PDF danh sách. Tải PDF lên để Phó phòng rồi Phó Hiệu trưởng ký.'},
 {id:'cong-bo',label:'6. Công bố',title:'Công bố kết quả',help:'Danh sách nhận học bổng phải đủ chữ ký trước khi chuyên viên công bố và hệ thống ghi sổ học bổng đã nhận.'},
] as const;
type Step=typeof steps[number]['id'];
const fromUrl=():Step=>{const id=new URLSearchParams(location.search).get('buoc');return steps.find(s=>s.id===id)?.id??'ho-so';};

export function SponsoredWorkflowPage({client,noticeId,onClose,renderApplications,onBlockedChange,initialStep}:FeaturePageProps&{noticeId:string;onClose:()=>void;renderApplications:(onBlocked:(v:boolean)=>void)=>ReactNode;onBlockedChange:(v:boolean)=>void;initialStep?:string}){
 const permissions=useContext(HocBongPermissions),[step,setStep]=useState<Step>(()=>steps.find(s=>s.id===initialStep)?.id??fromUrl()),[data,setData]=useState<CouncilSummary|null>(null);
 const [councilIssue,setCouncilIssue]=useState('');
 const [councilBlocked,setCouncilBlocked]=useState(false),[profileBlocked,setProfileBlocked]=useState(false),[signingBlocked,setSigningBlocked]=useState(false);
 const [minutes,setMinutes]=useState<MinutesDetail|null>(null),[awards,setAwards]=useState<MinutesDetail|null>(null),[progressError,setProgressError]=useState(''),[exporting,setExporting]=useState(false),[error,setError]=useState(''),[foreignCouncil,setForeignCouncil]=useState<string|null>(null),[publicationBlocked,setPublicationBlocked]=useState(false),[published,setPublished]=useState(false);
 const blocked=councilBlocked||profileBlocked||signingBlocked||publicationBlocked||exporting,confirmed=!!data?.current?.confirmedAt,canSign=permissions.includes('hocbong.taitro.signing.sign');
 const locationRef=useRef(location.href),blockedRef=useRef(blocked);blockedRef.current=blocked;
 const onView=useCallback((v:CouncilSummary)=>setData(v),[]),onMinutes=useCallback((v:MinutesDetail)=>setMinutes(v),[]),onAwards=useCallback((v:MinutesDetail)=>setAwards(v),[]);
 const owner=client.accountId(),generation=client.sessionGeneration();
 const unavailable=useCallback(()=>{forgetSponsoredLocation(sponsoredNavigationStorage(),owner);setData(null);setMinutes(null);setAwards(null);},[owner]);
 useEffect(()=>{if(data?.noticeId===noticeId)rememberSponsoredLocation(sponsoredNavigationStorage(),owner,location.search,generation);},[data,step,noticeId,owner,generation]);
 const recoverCouncil=useCallback((target:string)=>{if(target!==noticeId){setForeignCouncil(target);return;}setStep('ket-qua-hoi-dong');const url=new URL(location.href);url.searchParams.set('buoc','ket-qua-hoi-dong');history.replaceState(null,'',url);locationRef.current=url.href;},[noticeId]);
 useEffect(()=>{onBlockedChange(blocked);return()=>onBlockedChange(false);},[blocked,onBlockedChange,step]);
 useEffect(()=>{const restore=()=>{if(blockedRef.current)return;locationRef.current=location.href;setStep(fromUrl());};window.addEventListener('popstate',restore);return()=>window.removeEventListener('popstate',restore);},[]);
 useEffect(()=>{setMinutes(null);setAwards(null);setProgressError('');if(!confirmed||!data?.current||!canSign)return;const c=new AbortController();
  const read=async()=>{try{const [m,a]=await Promise.all([readMinutes(client,data.current!.id,c.signal,'tt-minutes'),readMinutes(client,data.current!.id,c.signal,'tt-awards')]);if(!c.signal.aborted){setMinutes(m);setAwards(a);}}catch(e){if(!c.signal.aborted)setProgressError(studentError(e));}};void read();return()=>c.abort();
 },[client,data?.current?.id,confirmed,canSign]);
 useEffect(()=>client.onSessionEnded(()=>{unavailable();setError('Phiên làm việc đã kết thúc. Đăng nhập lại để tiếp tục.');}),[client,unavailable]);
 function go(next:Step){if(blockedRef.current)return;setStep(next);const url=new URL(location.href);url.searchParams.set('hocBongId',noticeId);url.searchParams.set('buoc',next);history.pushState(null,'',url);locationRef.current=url.href;}
 const active=steps.find(s=>s.id===step)!;
 useEffect(()=>{if(data?.noticeId!==noticeId)return;const c=new AbortController();setPublished(false);void readPublicationStatus(client,noticeId,c.signal).then(v=>{if(!c.signal.aborted)setPublished(old=>old||!!v.publication);}).catch(()=>{/* Publication panel provides the actionable status error. */});return()=>c.abort();},[client,noticeId,data?.noticeId,data?.current?.id]);
 const onPublished=useCallback(()=>setPublished(true),[]);
 const signedMinutes=minutes?.state==='completed'||!!data?.canExport;
 const progress=workflowProgress({available:data?.noticeId===noticeId,published,awardsSigned:awards?.reviewId===data?.current?.id&&awards?.state==='completed',minutesSigned:!!data?.canExport||minutes?.reviewId===data?.current?.id&&minutes?.state==='completed',confirmed,frozen:!!data?.current});
 return <section className={layout.page} data-hbtt-page data-hbtt-workflow>
  <div className={styles.stickyHeader} data-hbtt-workflow-header>
  <header className={layout.pageHeader} data-hb-page-header><div><h1>{data?.title??'Quy trình xử lý học bổng'}</h1><p className={layout.muted}>{data?.academicYear??'Đang đọc thông tin'} · Theo dõi hồ sơ, kết quả Hội đồng và tài liệu ký.</p></div><Button variant="secondary" icon="back" disabled={blocked} onClick={onClose}>Về tổng quan hồ sơ</Button></header>
  <HocBongProcessNavigation baseId="hbtt-workflow" label="Quy trình xử lý học bổng Tài trợ" items={steps.map(s=>({id:s.id,label:s.label,disabled:blocked&&s.id!==step}))} active={step} onSelect={next=>go(next as Step)} progressId={progress?.id} progressLabel={progress?.label} completedThrough={progress?.completed}/>
  </div>
  {blocked&&<p className={layout.muted}>Hoàn tất hoặc hủy thao tác đang mở trước khi chuyển bước.</p>}
  {error&&<Alert>{error}</Alert>}{councilIssue&&!['trinh-hoi-dong','ket-qua-hoi-dong'].includes(step)&&<Alert>{councilIssue}<Button variant="secondary" disabled={blocked} onClick={()=>go('ket-qua-hoi-dong')}>Mở Hội đồng để kiểm tra</Button></Alert>}
  {foreignCouncil&&<Alert>Có thao tác Hội đồng của học bổng khác chưa đối chiếu. <a href={'/quan-ly/hoc-bong/tai-tro-ho-so?hocBongId='+foreignCouncil+'&buoc=ket-qua-hoi-dong'}>Đến học bổng cần đối chiếu</a> trước khi tạo thao tác Hội đồng mới.</Alert>}
  <section id={'hbtt-workflow-panel-'+step} role="tabpanel" aria-labelledby={'hbtt-workflow-tab-'+step} className={styles.content}>
   <header className={styles.stepHeading}><span className={styles.stepNumber} aria-hidden="true">{steps.indexOf(active)+1}</span><div><h2>{active.title}</h2><p>{active.help}</p></div></header>
   {step==='ho-so'&&renderApplications(setProfileBlocked)}
   <div hidden={!['trinh-hoi-dong','ket-qua-hoi-dong'].includes(step)}><CouncilPanel client={client} noticeId={noticeId} refreshKey={step} mode={step==='ket-qua-hoi-dong'?'results':'premeeting'} embedded onIssue={setCouncilIssue} onBusy={setCouncilBlocked} onViewChange={onView} onUnavailable={unavailable} onRecoveryRequired={recoverCouncil} onContinue={()=>go('ky-bien-ban')}/></div>
   {['ky-bien-ban','danh-sach-nhan'].includes(step)&&(!confirmed?<div className={layout.emptyState}><h3>Cần xác nhận kết quả Hội đồng</h3><p>Hoàn tất danh sách và cập nhật kết quả sau cuộc họp trước khi tải tài liệu ký.</p><Button variant="secondary" onClick={()=>go('ket-qua-hoi-dong')}>Đến kết quả Hội đồng</Button></div>:<>
    {step==='danh-sach-nhan'&&<section className={styles.export}><div><h3>Excel danh sách nhận học bổng</h3><p>Chỉ gồm sinh viên được Cấp theo kết quả đã xác nhận. PDF danh sách do chuyên viên chuẩn bị từ kết quả này.</p></div><Button icon="download" variant="secondary" disabled={!signedMinutes||blocked} onClick={()=>{setExporting(true);setError('');void exportCouncil(client,noticeId).catch(e=>setError(studentError(e))).finally(()=>setExporting(false));}}>Xuất danh sách nhận HB</Button>{!signedMinutes&&<p>Hoàn tất ký biên bản trước khi xuất danh sách cuối và tải PDF danh sách.</p>}</section>}
    {canSign?<KyBienBanPage key={step+data!.current!.id} client={client} view="sponsored-signing" kind={step==='ky-bien-ban'?'tt-minutes':'tt-awards'} dossierId={data!.current!.id} embedded onProgress={step==='ky-bien-ban'?onMinutes:onAwards} onBlockedChange={setSigningBlocked}/>:<Alert>Bạn chưa có quyền ký tài liệu HB Tài trợ. Liên hệ quản trị viên để được cấp quyền phù hợp.</Alert>}
   </>)}
   {step==='cong-bo'&&<PublicationPanel key={noticeId} client={client} noticeId={noticeId} canPublish={permissions.includes('hocbong.taitro.result.publish')} onBlockedChange={setPublicationBlocked} onPublished={onPublished} onUnavailable={unavailable}/>}
   {progressError&&<Alert>Chưa đọc được tiến độ ký: {progressError} Mở bước ký tương ứng để đối chiếu trạng thái mới.</Alert>}
  </section>
  <footer className={styles.footer}><p>{step==='ho-so'?'Khi mọi hồ sơ còn hiệu lực đã có kết quả dự kiến, tiếp tục chuẩn bị danh sách họp.':step==='trinh-hoi-dong'?'Sau cuộc họp offline, chuyển sang Kết quả Hội đồng để cập nhật kết luận.':step==='ket-qua-hoi-dong'?'Kết quả đã xác nhận được giữ cố định làm căn cứ ký biên bản.':'Tài liệu được lưu và ký bằng chức năng ký chung của CTSV.'}</p>{steps.indexOf(active)<steps.length-1&&<Button variant="secondary" disabled={blocked} onClick={()=>go(steps[steps.indexOf(active)+1].id)}>Tiếp: {steps[steps.indexOf(active)+1].title}</Button>}</footer>
 </section>;
}
