import {useEffect,useRef,useState} from 'react';
import type {MutableRefObject} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {readCurrentAccount} from '../../auth';
import type {MinutesDetail} from '../api/minutes-signing';
import {readMinutes} from '../api/minutes-signing';
import {readCompletion,uploadFinalPdf,bindStoredFinalPdf,publishFinal,storeFinalIntent,restoreFinalIntent,clearFinalIntent,type Completion,type FinalIntent} from '../api/final-list';
import {fileSha,lookupUpload} from '../api/council-documents';
import {reviewMessage} from '../hooks/useReviewCommand';
import {HocBongButton as Button} from './HocBongButton';
import {HocBongDialog} from './HocBongDialog';
import styles from './FinalListActions.module.css';
import {HocBongFeedback as Alert} from './HocBongFeedback';

export function FinalListActions({client,detail,flight,blocked,onLock,onRefresh,onDenied}:{client:AuthClient;detail:MinutesDetail;flight:MutableRefObject<boolean>;blocked:boolean;onLock:(v:boolean)=>void;onRefresh:()=>void;onDenied:()=>void}){
 const [status,setStatus]=useState<Completion|null>(null),[ready,setReady]=useState(false),[busy,setBusy]=useState(false),[reading,setReading]=useState(true),[error,setError]=useState(''),[notice,setNotice]=useState(''),[file,setFile]=useState<File|null>(null),[intent,setIntent]=useState<FinalIntent|null>(null),[retry,setRetry]=useState(false),[stored,setStored]=useState(false),[confirm,setConfirm]=useState(false);
 const owner=useRef<string|null>(null),generation=useRef(0),alive=useRef(false),callbacks=useRef({onLock,onRefresh,onDenied});callbacks.current={onLock,onRefresh,onDenied};
 const valid=()=>alive.current&&owner.current===client.accountId()&&generation.current===client.sessionGeneration();
 const locked=busy||reading||!ready||!!intent;
 useEffect(()=>{callbacks.current.onLock(locked);return()=>callbacks.current.onLock(false);},[locked]);
 useEffect(()=>{alive.current=true;let stopped=false;void readCurrentAccount(client).then(me=>{if(stopped)return;owner.current=me.accountId;generation.current=client.sessionGeneration();try{setIntent(restoreFinalIntent(sessionStorage,me.accountId));setReady(true);}catch{setError('Không đọc được thông tin phục hồi. Chưa thể gửi thao tác mới.');}}).catch(e=>{if(!stopped)setError(reviewMessage(e));});const off=client.onSessionEnded(()=>{setReady(false);setStatus(null);setConfirm(false);});return()=>{stopped=true;alive.current=false;off();};},[client]);
 useEffect(()=>{const abort=new AbortController();setReading(true);void readCompletion(client,detail.reviewId,abort.signal).then(v=>{if(!abort.signal.aborted)setStatus(v);}).catch(e=>{if(!abort.signal.aborted){setStatus(null);failure(e);}}).finally(()=>{if(!abort.signal.aborted)setReading(false);});return()=>abort.abort();},[client,detail]);
 function failure(e:unknown){setError(e instanceof ApiError&&e.code==='MINUTES_NOT_SIGNED'?'Biên bản cuộc họp chưa đủ ba chữ ký đã lưu. Hoàn tất ký biên bản trước khi tải danh sách.':reviewMessage(e));if(e instanceof ApiError&&(e.status===401||e.status===403))callbacks.current.onDenied();}
 function remember(v:FinalIntent){storeFinalIntent(sessionStorage,v);setIntent(v);}
 function done(){if(!valid())return;clearFinalIntent(sessionStorage,owner.current!);setIntent(null);setRetry(false);setStored(false);setFile(null);setConfirm(false);setNotice('Đã hoàn tất thao tác. Trạng thái được đọc lại từ hệ thống.');callbacks.current.onRefresh();}
 async function send(v:FinalIntent,hasStored=false){
  if(flight.current||!valid())return;flight.current=true;callbacks.current.onLock(true);setBusy(true);setError('');setRetry(false);
  try{
   if(v.action==='publish')await publishFinal(client,v);
   else if(hasStored)await bindStoredFinalPdf(client,v);
   else{if(!file||await fileSha(file)!==v.sha)throw Error('Chọn lại đúng PDF của yêu cầu trước để gửi lại.');if(!valid())return;await uploadFinalPdf(client,v,file);}
   done();
  }catch(e){if(valid()){failure(e);if(e instanceof ApiError&&e.status<500&&![401,403].includes(e.status)&&!['KEY_REUSED','IDEMPOTENCY_KEY_REUSED','FILE_UPLOAD_PENDING'].includes(e.code)){clearFinalIntent(sessionStorage,v.accountId);setIntent(null);callbacks.current.onRefresh();}else setError('Chưa rõ thao tác đã hoàn tất hay chưa. Kiểm tra yêu cầu đã gửi trước khi thao tác tiếp.');}}
  finally{flight.current=false;if(alive.current)setBusy(false);}
 }
 async function begin(action:'upload'|'publish'){
  if(!valid()||!ready||blocked||locked||flight.current||!status||(action==='upload'?!status.canUpload:!status.canPublish))return;
  flight.current=true;callbacks.current.onLock(true);setBusy(true);setError('');
  try{if(action==='upload'&&!file)throw Error('Chọn PDF danh sách cần tải lên.');const v:FinalIntent={accountId:owner.current!,reviewId:detail.reviewId,key:crypto.randomUUID(),etag:detail.etag,action,...(action==='upload'?{sha:await fileSha(file!)}:{})};if(!valid())return;remember(v);flight.current=false;await send(v);}
  catch(e){if(valid())failure(e);}finally{flight.current=false;if(alive.current)setBusy(false);}
 }
 async function recover(){
  if(!intent||flight.current||!valid())return;flight.current=true;setBusy(true);setError('');setRetry(false);
  try{if(intent.action==='publish'){const v=await readCompletion(client,intent.reviewId);if(v.publication){done();return;}}
   else{const uploaded=await lookupUpload(client,intent.key);if(!valid())return;if(uploaded){if(uploaded.sha256!==intent.sha)throw Error('PDF đã tải không khớp yêu cầu được lưu.');const d=await readMinutes(client,intent.reviewId,undefined,'awards');if(d.original?.id===uploaded.id&&d.original.sha256===intent.sha){done();return;}setStored(true);}}
   if(valid()){setRetry(true);setError('Chưa thấy thao tác hoàn tất. Có thể kiểm tra lại hoặc gửi lại đúng yêu cầu đã lưu.');}
  }catch(e){if(valid())failure(e);}finally{flight.current=false;if(alive.current)setBusy(false);}
 }
 return <section aria-label="PDF danh sách và công bố" className={styles.workflow}>
  <header><h2>Danh sách cuối và công bố</h2></header>
  {error&&<Alert>{error}</Alert>}{notice&&<p role="status">{notice}</p>}
  {reading&&<p role="status">Đang kiểm tra điều kiện tải PDF và công bố…</p>}
  {status&&!status.minutesCompleted&&<p className={styles.notice}>Hoàn tất ký biên bản trước khi tải PDF danh sách. <a href={'/quan-ly/hoc-bong/ky-bien-ban?hoSoKiemTraId='+detail.reviewId}>Về ký biên bản</a></p>}
  {status?.canUpload&&!intent&&<section className={styles.upload} aria-label="Chuẩn bị PDF danh sách"><h3>Chuẩn bị PDF danh sách</h3><label>PDF danh sách do chuyên viên chuẩn bị (tối đa 10 MB)<input data-hb-file-input type="file" accept="application/pdf,.pdf" disabled={blocked||locked} onChange={e=>setFile(e.target.files?.[0]??null)}/></label><div><Button icon="save" disabled={blocked||locked||!file} onClick={()=>void begin('upload')}>{detail.original?'Tải PDF thay thế':'Tải PDF danh sách lên'}</Button></div><p>Có thể thay PDF trước khi chuẩn bị ký.</p></section>}
  {intent&&<section aria-label="Phục hồi thao tác danh sách" className={styles.recovery}><p>Chưa xác định kết quả {intent.action==='upload'?'tải PDF':'công bố'}. Kiểm tra trước khi thử lại.</p>{intent.action==='upload'&&!stored&&<label>Chọn lại đúng PDF nếu cần gửi lại<input data-hb-file-input type="file" accept="application/pdf,.pdf" disabled={busy} onChange={e=>setFile(e.target.files?.[0]??null)}/></label>}<Button disabled={busy} onClick={()=>void recover()}>Kiểm tra yêu cầu danh sách đã gửi</Button>{retry&&<Button variant="secondary" disabled={busy||intent.action==='upload'&&!stored&&!file} onClick={()=>void send(intent,stored)}>{stored?'Tiếp tục gắn PDF đã tải':'Gửi lại đúng yêu cầu danh sách'}</Button>}</section>}
  {status?.publication?<p role="status" className={styles.published}>Đã công bố lúc {new Date(status.publication.publishedAt).toLocaleString('vi-VN')}. <a href="/quan-ly/hoc-bong/ket-qua-cong-bo">Xem kết quả đã công bố</a></p>:<section className={styles.publish} aria-label="Công bố danh sách đã ký"><div><h3>Công bố kết quả</h3><p>Đối chiếu PDF danh sách đã ký trước khi cho sinh viên xem.</p>{status?.minutesCompleted&&!status.canPublish&&<p>Công bố sau khi danh sách đã đủ chữ ký PP → PHT và lưu PDF thành công.</p>}</div><Button icon="send" disabled={blocked||locked||!status?.canPublish} onClick={()=>setConfirm(true)}>Công bố kết quả</Button></section>}
  {confirm&&<HocBongDialog size="compact" title="Công bố kết quả KKHT" busy={busy} unresolved={!!intent} onClose={()=>setConfirm(false)} onHold={()=>setConfirm(false)} error={error} footer={close=><><Button variant="secondary" disabled={busy} onClick={close}>Đóng</Button><Button tone="success" disabled={blocked||locked||!status?.canPublish} onClick={()=>void begin('publish')}>Xác nhận công bố</Button></>}><p>Công bố kết quả đã xác nhận và PDF danh sách đã đủ chữ ký PP → PHT cho sinh viên xem. </p></HocBongDialog>}
 </section>;
}
