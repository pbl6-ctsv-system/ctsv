import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {signingBase,signingMedia,type SigningKind,type MinutesDetail} from '../../api/minutes-signing';
import {fileSha} from '../../api/council-documents';
import {studentError} from '../student/student-model.mjs';
import styles from './CouncilPanel.module.css';
type Intent={key:string;reviewId:string;etag:string;sha:string;kind:SigningKind};
export function SponsoredPdfUpload({client,detail,kind,blocked,onLock,onUpdated}:{client:AuthClient;detail:MinutesDetail;kind:SigningKind;blocked:boolean;onLock:(v:boolean)=>void;onUpdated:()=>void}){
 const [canUpload,setCanUpload]=useState(false),[minutes,setMinutes]=useState(true),[file,setFile]=useState<File|null>(null),[busy,setBusy]=useState(false),[intent,setIntent]=useState<Intent|null>(null),[error,setError]=useState(''),[retry,setRetry]=useState(false),[ready,setReady]=useState(false),[foreign,setForeign]=useState<string|null>(null);
 const input=useRef<HTMLInputElement>(null),alive=useRef(false),flight=useRef(false),owner=client.accountId(),identity=useRef({owner:client.accountId(),generation:client.sessionGeneration()}),callbacks=useRef({onLock,onUpdated});callbacks.current={onLock,onUpdated};const storageKey='ctsv:hbtt:pdf:'+kind+':'+owner;
 const valid=()=>alive.current&&client.accountId()===identity.current.owner&&client.sessionGeneration()===identity.current.generation;
 useEffect(()=>{
  alive.current=true;
  try{const raw=sessionStorage.getItem(storageKey);
   if(raw){const v=JSON.parse(raw) as Intent;
    if(v.kind!==kind||!/^[1-9][0-9]*$/.test(v.reviewId)||!/^[-0-9a-f]{36}$/i.test(v.key)||!/^"hb-tt-(?:minutes|awards)-[1-9][0-9]*-(?:new-)?[A-Za-z0-9_-]{11}"$/.test(v.etag)||!/[a-f0-9]{64}/.test(v.sha))throw Error();
    if(v.reviewId!==detail.reviewId){setForeign(v.reviewId);setError('Có PDF của hồ sơ ký khác chưa đối chiếu.');}
    else{setIntent(v);setReady(true);}
   }else setReady(true);
  }catch{setError('Có tệp đang tải chưa đối chiếu hoặc thông tin phục hồi không đọc được.');}
  return()=>{alive.current=false;};
 },[client,kind,detail.reviewId,storageKey]);
 useEffect(()=>{const c=new AbortController();client.request(signingBase(kind)+'/'+detail.reviewId+'/tai-pdf',{headers:signingMedia(kind),signal:c.signal}).then(r=>r.json()).then(v=>{if(!c.signal.aborted&&valid()){if(typeof v.canUpload!=='boolean'||typeof v.minutesCompleted!=='boolean')throw Error('Phản hồi tải tệp không hợp lệ.');setCanUpload(v.canUpload);setMinutes(v.minutesCompleted);}}).catch(e=>{if(!c.signal.aborted)setError(studentError(e));});return()=>c.abort();},[client,kind,detail]);
 useEffect(()=>{callbacks.current.onLock(busy||!!intent||!ready||!!file);return()=>callbacks.current.onLock(false);},[busy,intent,ready,file]);
 function clearFile(){setFile(null);if(input.current)input.current.value='';}
 function done(){if(!valid())return;sessionStorage.removeItem(storageKey);setIntent(null);setRetry(false);clearFile();callbacks.current.onUpdated();}
 async function send(v:Intent,bind=false){if(flight.current||!valid())return;flight.current=true;setBusy(true);setError('');try{let body:FormData|string='{}';if(!bind){if(!file||await fileSha(file)!==v.sha)throw Error('Chọn lại đúng PDF trước đó để gửi lại.');if(!valid())return;body=new FormData();body.append('file',file);}await client.request(signingBase(v.kind)+'/'+v.reviewId+(bind?'/gan-tep':'/tai-pdf'),{method:'POST',headers:{...signingMedia(v.kind),'If-Match':v.etag,'Idempotency-Key':v.key,...(bind?{'Content-Type':'application/json'}:{})},body});done();}catch(e){if(valid()){setError(studentError(e));if(e instanceof ApiError&&[400,403,404,409,412,413,415,422].includes(e.status)&&!['KEY_REUSED','FILE_UPLOAD_PENDING','NOT_FOUND'].includes(e.code)){sessionStorage.removeItem(storageKey);setIntent(null);setRetry(false);callbacks.current.onUpdated();}else if(bind&&e&&typeof e==='object'&&'status'in e&&[404,409].includes(Number(e.status)))setRetry(true);}}finally{flight.current=false;if(valid())setBusy(false);}}
 async function begin(){if(!file||blocked||busy||intent||!ready||!canUpload||!valid())return;setBusy(true);setError('');try{if(file.size>10*1024*1024||file.size===0||!file.name.toLowerCase().endsWith('.pdf'))throw Error('Chọn PDF có dung lượng tối đa 10 MB.');const sha=await fileSha(file);if(!valid())return;const v={kind,key:crypto.randomUUID(),reviewId:detail.reviewId,etag:detail.etag,sha};sessionStorage.setItem(storageKey,JSON.stringify(v));if(sessionStorage.getItem(storageKey)!==JSON.stringify(v))throw Error('Không lưu được thông tin phục hồi. Chưa gửi tệp.');setIntent(v);setBusy(false);void send(v);}catch(e){setError(studentError(e));setBusy(false);}}
 return <section className={styles.notice} aria-label="Tải PDF Hội đồng Tài trợ"><h2>{kind==='tt-minutes'?'Biên bản cuộc họp Hội đồng':'Danh sách nhận học bổng'}</h2>{error&&<Alert>{error}</Alert>}{foreign&&<a href={'/quan-ly/hoc-bong/tai-tro-ky-'+(kind==='tt-awards'?'danh-sach':'bien-ban')+'?hoSoKiemTraId='+foreign}>Đến hồ sơ PDF cần đối chiếu</a>}{!minutes&&<p>Hoàn tất ký biên bản CV → PHT trước khi tải PDF danh sách.</p>}
  {intent&&<><p>Tệp đang chờ đối chiếu; chưa chuẩn bị ký mới.</p><div className={styles.actions}><Button variant="secondary" disabled={busy||blocked} onClick={()=>send(intent,true)}>Đối chiếu tệp đã tải</Button>{retry&&<Button disabled={busy||blocked||!file} onClick={()=>send(intent)}>Gửi lại đúng tệp</Button>}</div></>}
  {(canUpload||!!intent)&&<><p>PDF do chuyên viên chuẩn bị, tối đa 10 MB. Khi đã chuẩn bị ký, tệp được giữ cố định.</p><label>Chọn PDF<input ref={input} data-hb-file-input type="file" accept="application/pdf,.pdf" disabled={busy||blocked||!ready} onChange={e=>setFile(e.target.files?.[0]??null)}/></label>{!intent&&<div className={styles.actions}><Button icon="save" busy={busy} disabled={busy||blocked||!ready||!file} onClick={begin}>{detail.original?'Thay PDF chưa ký':'Tải và gắn PDF'}</Button>{file&&<Button variant="secondary" disabled={busy||blocked} onClick={clearFile}>Bỏ chọn PDF</Button>}</div>}</>}
 </section>;
}
