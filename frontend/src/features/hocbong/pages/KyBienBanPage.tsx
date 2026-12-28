import {useContext,useEffect,useMemo,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {readCurrentAccount} from '../../auth';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import type {PdfGeometry} from '../../../shared/ui/pdf';
import {PdfSigningWorkspace,SigningPanel,SigningProgress,SigningConfirmation} from '../../../shared/ui/signing';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {useDirtyGuard} from '../../../shared/hooks/useDirtyGuard';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongPagination} from '../components/HocBongPagination';
import {HocBongStatus} from '../components/HocBongStatus';
import {HocBongListFilters} from '../components/HocBongListFilters';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {signingBase,signingRoles,sponsoredSigning,awardsSigning,signingApi,type SigningKind,type MinutesPage,type MinutesDetail,type MinutesFile,type MinutesIntent} from '../api/minutes-signing';
import {SponsoredPdfUpload} from '../sponsorship/council/SponsoredPdfUpload';
import {FinalListActions} from '../components/FinalListActions';
import {reviewMessage} from '../hooks/useReviewCommand';
import styles from './KyBienBanPage.module.css';
import palette from '../HocBongWorkspace.module.css';
const minutesRoles=['Chuyên viên','Phó phòng','Phó Hiệu trưởng'];
const labels:Record<string,string>={unprepared:'Chưa chuẩn bị ký',waiting:'Chờ ký',queued:'Đã tiếp nhận',upload_intent:'Đang gửi PDF',uploaded:'Đang chuẩn bị ký',sign_intent:'Đang ký',receipt:'Đang lưu PDF đã ký',completed:'Đã ký xong',unknown:'Cần đối soát',stopped:'Cần xử lý'};
const primarySigningStates=['unprepared','waiting','completed','unknown','stopped'];
const statusTone=(state:string)=>state==='completed'?'success':state==='stopped'?'danger':['unknown','unprepared'].includes(state)?'warning':'info';
function message(e:unknown){const m:Record<string,string>={SIGNING_CONFIGURATION_REQUIRED:'Dịch vụ ký chưa sẵn sàng. Liên hệ quản trị viên để kiểm tra.',SIGNING_STEP_NOT_READY:'Chưa đến lượt ký hoặc bước này đã được tiếp nhận. Hãy tải trạng thái mới.',SIGNING_RECONCILIATION_REQUIRED:'Chưa rõ kết quả ký. Cần đối soát dịch vụ ký trước khi tiếp tục.',CA_GEOMETRY_OVERLAP:'Vùng ký trùng với chữ ký trước. Hãy chọn vùng khác.',KEY_REUSED:'Mã thao tác đã được dùng cho một yêu cầu khác. Cần kiểm tra yêu cầu đã gửi.'};return e instanceof ApiError?m[e.code]??reviewMessage(e):reviewMessage(e);}
export function KyBienBanPage({client,kind='minutes',dossierId,embedded=false,onProgress,onBlockedChange}:FeaturePageProps&{kind?:SigningKind;dossierId?:string;embedded?:boolean;onProgress?:(v:MinutesDetail)=>void;onBlockedChange?:(v:boolean)=>void}){
 const [filters,setFilters]=useState({academicYear:'',state:''});
 function changeFilters(next:typeof filters){setFilters(next);setPage(0);}
 const sponsored=sponsoredSigning(kind),awards=awardsSigning(kind);const roles=signingRoles(kind).map(i=>minutesRoles[i]);
 const {listMinutes,readMinutes,sendMinutes,lookupMinutes,recoverMinutes,saveMinutesIntent,restoreMinutesIntent,clearMinutesIntent}=useMemo(()=>signingApi(kind),[kind]);
 const [finalLocked,setFinalLocked]=useState(false);const finalLock=useRef(false);
 const lockFinal=(v:boolean)=>{finalLock.current=v;setFinalLocked(v);};
 const permissions=useContext(HocBongPermissions),permission=permissions.includes(sponsored?'hocbong.taitro.signing.sign':'hocbong.kkht.signing.sign'),canPublishResults=permissions.includes('hocbong.kkht.result.publish');
 const [page,setPage]=useState(0),[selected,setSelected]=useState<string|null>(()=>dossierId??new URLSearchParams(location.search).get('hoSoKiemTraId')),[tick,setTick]=useState(0),[list,setList]=useState<MinutesPage|null>(null),[detail,setDetail]=useState<MinutesDetail|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[loading,setLoading]=useState(false),[denied,setDenied]=useState(false),[ready,setReady]=useState(false),[pending,setPending]=useState<MinutesIntent|null>(null),[retry,setRetry]=useState(false),[preview,setPreview]=useState<MinutesFile|null>(null),[confirmation,setConfirmation]=useState<{context:string;order:number;geometry:PdfGeometry}|null>(null),[readFailed,setReadFailed]=useState(false),[box,setBox]=useState<PdfGeometry|null>(null),[ack,setAck]=useState(false),[pdfReady,setPdfReady]=useState(false);
 const callbacks=useRef({onProgress,onBlockedChange});callbacks.current={onProgress,onBlockedChange};
 useEffect(()=>{if(sponsored&&filters.state&&!primarySigningStates.includes(filters.state)){setFilters(v=>({...v,state:''}));setPage(0);}},[sponsored,filters.state]);
 useEffect(()=>{if(detail)callbacks.current.onProgress?.(detail);},[detail]);
 useEffect(()=>{callbacks.current.onBlockedChange?.(busy||!!pending||finalLocked||!!confirmation);return()=>callbacks.current.onBlockedChange?.(false);},[busy,pending,finalLocked,confirmation]);
 const actor=useRef<string|null>(null),generation=useRef(0),alive=useRef(false),flight=useRef(false),authorized=useRef(false);authorized.current=permission&&!denied;
 const valid=()=>alive.current&&authorized.current&&actor.current===client.accountId()&&generation.current===client.sessionGeneration();
 const fail=(e:unknown)=>{setError(message(e));if(e instanceof ApiError&&e.status===403){setDenied(true);setDetail(null);setList(null);setPreview(null);}};
 useEffect(()=>{let cancelled=false;alive.current=true;const off=client.onSessionEnded(()=>{setDenied(true);setReady(false);setPreview(null);setDetail(null);setList(null);});
  void readCurrentAccount(client).then(me=>{if(cancelled||!alive.current)return;actor.current=me.accountId;generation.current=client.sessionGeneration();try{setPending(restoreMinutesIntent(sessionStorage,me.accountId));setReady(true);}catch{setError('Không đọc được thông tin phục hồi. Chưa thể gửi thao tác ký mới.');}}).catch(e=>{if(!cancelled&&alive.current)fail(e);});
  return()=>{cancelled=true;alive.current=false;off();};
 },[client]);
 useEffect(()=>{if(!permission||denied)return;const abort=new AbortController();setLoading(true);setError('');setDetail(v=>v?.reviewId===selected?v:null);setList(null);
  void (selected?readMinutes(client,selected,abort.signal):listMinutes(client,page,abort.signal,filters)).then(v=>{if(abort.signal.aborted)return;setReadFailed(false);if('steps'in v)setDetail(v);else setList(v);}).catch(e=>{if(!abort.signal.aborted){setReadFailed(true);fail(e);}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[client,permission,denied,selected,page,tick,filters.academicYear,filters.state]);
 useEffect(()=>{if(!detail||!['queued','upload_intent','uploaded','sign_intent','receipt'].includes(detail.state)||pending||busy)return;const timer=setTimeout(()=>setTick(n=>n+1),3000);return()=>clearTimeout(timer);},[detail,pending,busy]);
 const pdf=preview??detail?.input;
 // Consent is bound to the exact review, ETag, step, input and displayed file.
 const context=JSON.stringify([detail?.reviewId,detail?.etag,detail?.currentStep,detail?.input?.id,detail?.input?.sha256,pdf?.id,pdf?.sha256,!!preview]);
 const consentContext=context+JSON.stringify(box);
 useEffect(()=>{setBox(null);setAck(false);setConfirmation(null);},[context]);
 useEffect(()=>{setPdfReady(false);},[pdf?.id,pdf?.sha256,detail?.reviewId]);
 const pdfId=pdf?.id,reviewId=detail?.reviewId;
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{if(!pdfId||!reviewId||path!=='/api/ctsv/tep/'+pdfId+'/noi-dung')throw Error('PDF không thuộc hồ sơ ký.');return client.request(signingBase(kind)+'/'+reviewId+'/tep/'+pdfId+'/noi-dung',{...init,headers:{Accept:'application/pdf'}});}}),[client,pdfId,reviewId,kind]);
 function open(review:string|null){setPreview(null);setDetail(null);setConfirmation(null);setSelected(review);setError('');const url=new URL(location.href);if(review)url.searchParams.set('hoSoKiemTraId',review);else url.searchParams.delete('hoSoKiemTraId');history.replaceState(null,'',url);}
 function completed(v:MinutesDetail){if(!valid()||dossierId&&v.reviewId!==dossierId)return;clearMinutesIntent(sessionStorage,actor.current!);setPending(null);setRetry(false);setSelected(v.reviewId);setDetail(v);setPreview(null);setConfirmation(null);}
 async function send(v:MinutesIntent){if(flight.current||!valid()||dossierId&&v.reviewId!==dossierId)return;flight.current=true;setBusy(true);setError('');setRetry(false);try{completed(await sendMinutes(client,v));}catch(e){if(valid()){if(e instanceof ApiError&&e.status<500&&e.code!=='KEY_REUSED'){clearMinutesIntent(sessionStorage,actor.current!);setPending(null);fail(e);setTick(n=>n+1);}else setError('Chưa xác định thao tác đã hoàn tất. Kiểm tra yêu cầu đã gửi trước khi ký tiếp.');}}finally{flight.current=false;if(alive.current)setBusy(false);}}
 function begin(order:number){if(!detail||blocked||finalLock.current||!valid())return;
  if(order===0?(!detail.canPrepare||!detail.configured):(!detail.canSign||!!preview||!pdfReady||!ack||!confirmation||confirmation.context!==consentContext||confirmation.order!==order||order!==detail.currentStep))return;
  const v:MinutesIntent={...(kind!=='minutes'?{kind}:{}),accountId:actor.current!,key:crypto.randomUUID(),reviewId:detail.reviewId,order,etag:detail.etag,...(order>0&&confirmation?{geometry:confirmation.geometry}:{})};
  try{saveMinutesIntent(sessionStorage,v);setPending(v);void send(v);}catch{setError('Không lưu được thông tin phục hồi. Chưa gửi thao tác ký.');}
 }
 async function checkPending(){if(!pending||!valid()||flight.current||dossierId&&pending.reviewId!==dossierId)return;flight.current=true;setBusy(true);setError('');try{const v=await lookupMinutes(client,pending);if(!valid())return;if(v)completed(v);else{setRetry(true);setError('Chưa tìm thấy yêu cầu. Có thể kiểm tra lại hoặc gửi lại đúng yêu cầu đã lưu.');}}catch(e){if(valid())fail(e);}finally{flight.current=false;if(alive.current)setBusy(false);}}
 async function recover(){if(!detail||!valid()||busy)return;setBusy(true);setError('');try{const v=await recoverMinutes(client,detail);if(valid())setDetail(v);}catch(e){if(valid())fail(e);}finally{if(alive.current)setBusy(false);}}
 const blocked=finalLocked||busy||!!pending||loading||readFailed||!ready||!permission||denied;
 useDirtyGuard(embedded&&(finalLocked||busy||!!pending||!!confirmation));
 if(!permission||denied)return <Alert>Bạn chưa có quyền ký biên bản Học bổng hoặc quyền vừa thay đổi.</Alert>;
 return <div className={`${palette.workspace} ${styles.page}`} data-hbtt-page={sponsored&&!embedded||undefined}>
  <header className={styles.header} data-hb-page-header={!embedded||undefined}>{!embedded&&<h1>{sponsored?(awards?'Ký danh sách HB Tài trợ':'Ký biên bản HB Tài trợ'):(awards?'Ký danh sách và công bố KKHT':'Ký biên bản KKHT')}</h1>}<div className={styles.actions}>{selected&&!embedded&&<Button icon="back" variant="secondary" disabled={busy} onClick={()=>open(null)}>Quay lại danh sách</Button>}<Button icon="reload" variant="secondary" disabled={busy||loading} onClick={()=>setTick(n=>n+1)}>Tải trạng thái mới</Button></div></header>
  {error&&<Alert>{error}</Alert>}
  {!selected&&!embedded&&<HocBongListFilters year={filters.academicYear} onYearChange={academicYear=>changeFilters({...filters,academicYear})} state={filters.state} onStateChange={state=>changeFilters({...filters,state})} states={Object.entries(labels).filter(([state])=>!sponsored||primarySigningStates.includes(state)).map(([value,label])=>({value,label}))} disabled={busy||!!pending} filtered={!!filters.academicYear||!!filters.state} onReset={()=>changeFilters({academicYear:'',state:''})} label="Bộ lọc hồ sơ ký"/>}
  {pending&&<section className={styles.notice} aria-label="Thao tác ký cần kiểm tra"><p>Chưa xác định kết quả {pending.order?'ký bước '+pending.order:'chuẩn bị ký'}. Kiểm tra trước khi thực hiện tiếp.</p>{dossierId&&pending.reviewId!==dossierId?<p>Thao tác này thuộc hồ sơ ký khác. <a href={'/quan-ly/hoc-bong/tai-tro-ky-'+(kind==='tt-awards'?'danh-sach':'bien-ban')+'?hoSoKiemTraId='+pending.reviewId}>Đến hồ sơ ký cần đối chiếu</a>. Tài liệu của học bổng đang mở được giữ nguyên.</p>:<div className={styles.actions}><Button disabled={busy} onClick={checkPending}>Kiểm tra thao tác đã gửi</Button>{retry&&<Button variant="secondary" disabled={busy} onClick={()=>send(pending)}>Gửi lại đúng yêu cầu</Button>}</div>}</section>}
  {loading&&<p role="status">Đang tải hồ sơ ký…</p>}
  {list&&<><p>{sponsored?'Chỉ hiển thị phiên Hội đồng đã xác nhận thuộc quyền và lượt ký của bạn.':'Chỉ hiển thị hồ sơ đã xác nhận thuộc quyền và lượt ký của bạn.'}</p><div className={styles.table} data-hb-table-region role="region" aria-label="Hồ sơ chờ ký Học bổng" tabIndex={0}><table><thead><tr><th>{sponsored?'Thông báo học bổng':'Đợt xét'}</th><th>Trạng thái ký</th><th>Đang chờ</th><th>Thao tác</th></tr></thead><tbody>{list.items.map(v=><tr key={v.reviewId}><td>{v.roundName}</td><td><HocBongStatus tone={statusTone(v.state)}>{labels[v.state]}</HocBongStatus></td><td>{v.currentStep?roles[v.currentStep-1]:'Hoàn tất'}</td><td><Button icon="fileText" variant="secondary" aria-label={(awards?'Mở danh sách: ':'Mở biên bản: ')+v.roundName} onClick={()=>open(v.reviewId)}>{awards?'Mở danh sách':'Mở biên bản'}</Button></td></tr>)}</tbody></table></div>{list.items.length===0&&<p>{awards?'Chưa có danh sách đến lượt bạn.':'Chưa có biên bản đến lượt bạn.'}</p>}<HocBongPagination page={page} size={20} total={list.totalElements} label="Phân trang hồ sơ ký" onChange={setPage}/></>}
  {detail&&<><section className={styles.panel}><div className={styles.detailHeading}><h2>{detail.roundName}</h2><HocBongStatus tone={statusTone(detail.state)}>{labels[detail.state]}</HocBongStatus></div><p>{roles.join(' → ')} · Ký thử nghiệm</p>
   {!detail.configured&&<Alert>Dịch vụ ký chưa sẵn sàng. Liên hệ quản trị viên để kiểm tra.</Alert>}
  </section>
  {pdf&&<PdfSigningWorkspace pdf={{client:pdfClient,fileId:pdf.id,fileName:pdf.fileName,expectedSha256:pdf.sha256,title:awards?'Danh sách ký số':'Biên bản ký số',
   selectable:detail.canSign&&!preview&&!blocked,selection:box,onSelectionChange:v=>{setBox(v);setConfirmation(null);setAck(false);},onReady:()=>setPdfReady(true)}}
   notice={preview&&<div className={styles.notice}><p>Đang xem bản đã lưu, chỉ đọc: {pdf.fileName}.</p><Button variant="secondary" onClick={()=>setPreview(null)}>Về PDF hiện hành</Button></div>}
   sidebar={<>
    <SigningPanel title="Tiến trình ký">
     <SigningProgress steps={(detail.steps.length?detail.steps:Array.from({length:roles.length},(_,i)=>i+1).map(order=>({order,state:'waiting',signedAt:null,errorCode:null,output:null}))).map(s=>({
      id:String(s.order),order:s.order,label:roles[s.order-1],state:s.state==='completed'?'completed':s.order===detail.currentStep?'current':'waiting',
      description:(detail.state==='unprepared'?'Chưa chuẩn bị ký':s.state==='waiting'&&s.order!==detail.currentStep?'Chưa đến lượt':labels[s.state])+(s.signedAt?' · '+new Date(s.signedAt).toLocaleString('vi-VN'):'')
     }))}/>
     <p className={styles.notice}>{labels[detail.state]}</p>
     {detail.canPrepare&&<Button icon="check" busy={busy} tone="signature" hint="Giữ cố định PDF hiện tại và thiết lập thứ tự người ký trước khi đặt chữ ký." disabled={blocked||!detail.configured} onClick={()=>begin(0)}>{roles.length===2?'Chuẩn bị hai bước ký':'Chuẩn bị ba bước ký'}</Button>}
     {detail.canSign&&!preview&&<><p>{box?'Đã chọn trang '+box.page+'. Xem lại khung trước khi ký.':'Chọn trang và kéo vùng chữ ký trên PDF.'}</p>
      <Button icon="edit" tone="signature" disabled={blocked||!pdfReady||!box} onClick={()=>{if(box){setAck(false);setError('');setConfirmation({context:consentContext,order:detail.currentStep,geometry:{...box}});}}}>Ký số</Button></>}
     {!detail.canSign&&!detail.canPrepare&&detail.currentStep>0&&<p>Đang chờ {roles[detail.currentStep-1]} hoàn tất bước của mình.</p>}
     {detail.canRecover&&<Button tone="signature" variant="secondary" disabled={blocked} onClick={recover}>Tiếp tục hoàn tất bước ký</Button>}
     {detail.steps.filter(s=>s.errorCode).map(s=><p key={s.order} role="status">Bước {s.order}: Chưa hoàn tất ký. Tải lại trạng thái hoặc liên hệ quản trị viên.{s.state==='unknown'?' Chưa gửi lại lệnh ký.':''}</p>)}
    </SigningPanel>
    <SigningPanel title="PDF tại CTSV"><details className={styles.pdfHistory} data-hb-pdf-history><summary>Các bản PDF đã lưu ({detail.steps.filter(s=>s.output).length+1})</summary><div>
     <Button icon="fileText" variant="secondary" onClick={()=>setPreview(detail.original)}>{awards?'Xem danh sách gốc':'Xem biên bản gốc'}</Button>
     {detail.steps.filter(s=>s.output).map(s=><Button key={s.order} icon="fileText" variant="secondary" onClick={()=>setPreview(s.output)}>Xem PDF sau bước {s.order}</Button>)}
    </div></details></SigningPanel>
   </>}/>}
  {!sponsored&&awards&&canPublishResults&&<FinalListActions key={detail.reviewId} client={client} detail={detail} flight={flight} blocked={busy||!!pending||loading||!ready||denied} onLock={lockFinal} onRefresh={()=>setTick(n=>n+1)} onDenied={()=>setDenied(true)}/>}
  {sponsored&&permissions.includes('hocbong.taitro.decision.manage')&&<SponsoredPdfUpload key={kind+detail.reviewId} client={client} detail={detail} kind={kind} blocked={busy||!!pending||loading} onLock={lockFinal} onUpdated={()=>setTick(n=>n+1)}/>}
  {detail.state==='completed'&&<p role="status">{sponsored?(awards?'Danh sách đã đủ hai chữ ký.':'Biên bản đã đủ hai chữ ký; chuyên viên có thể tải PDF danh sách để ký PP → PHT.'):<>{awards?(canPublishResults?'Danh sách đã đủ hai chữ ký. Chuyên viên có thể kiểm tra và công bố kết quả.':'Danh sách đã đủ hai chữ ký.'):'Biên bản đã đủ ba chữ ký. Ký danh sách kết quả và công bố là các bước tiếp theo.'}</>}</p>}
  </>}
  {confirmation&&detail&&box&&confirmation.context===consentContext&&<SigningConfirmation title="Xác nhận ký số" busy={busy} disabled={blocked||!detail.canSign||!!preview||!pdfReady}
   onClose={()=>{setConfirmation(null);setAck(false);}} onConfirm={()=>begin(confirmation.order)} confirmLabel="Xác nhận ký PDF này"
   acknowledgment={{label:awards?'Tôi đã xem đúng danh sách và đồng ý ký tại vùng đã chọn.':'Tôi đã xem đúng biên bản và đồng ý ký tại vùng đã chọn.',checked:ack,onChange:setAck}}>
   {error&&<Alert>{error}</Alert>}<p><strong>{detail.roundName}</strong></p><p>{pdf?.fileName}</p><p>Người ký: {roles[confirmation.order-1]}</p>
   <p>Hệ thống dùng email trong tài khoản CTSV của bạn để tìm chứng thư. Chỉ xác nhận khi email đã khớp với chứng thư được phép sử dụng.</p>
   <p>Trang {confirmation.geometry.page}, tại vùng chữ ký đã chọn.</p>
  </SigningConfirmation>}
 </div>;
}
