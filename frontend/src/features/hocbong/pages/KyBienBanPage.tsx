import {useContext,useEffect,useMemo,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {readCurrentAccount} from '../../auth';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {PdfViewer,type PdfGeometry} from '../../../shared/ui/pdf';
import {Alert} from '../../../shared/ui/Alert';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongDialog} from '../components/HocBongDialog';
import {HocBongPagination} from '../components/HocBongPagination';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {listMinutes,readMinutes,sendMinutes,lookupMinutes,recoverMinutes,saveMinutesIntent,restoreMinutesIntent,clearMinutesIntent,type MinutesPage,type MinutesDetail,type MinutesFile,type MinutesIntent} from '../api/minutes-signing';
import {reviewMessage} from '../hooks/useReviewCommand';
import styles from './KyBienBanPage.module.css';
import palette from '../HocBongWorkspace.module.css';
const roles=['Chuyên viên','Phó phòng','Phó Hiệu trưởng'];
const labels:Record<string,string>={unprepared:'Chưa chuẩn bị ký',waiting:'Chờ ký',queued:'Đã tiếp nhận',upload_intent:'Đang gửi PDF',uploaded:'Đang chuẩn bị ký',sign_intent:'Đang ký',receipt:'Đang lưu PDF đã ký',completed:'Đã ký xong',unknown:'Cần đối soát',stopped:'Cần xử lý'};
function message(e:unknown){const m:Record<string,string>={SIGNING_CONFIGURATION_REQUIRED:'Dịch vụ ký chưa được cấu hình đầy đủ. Cần bật CA và cấu hình loại văn bản ký.',SIGNING_STEP_NOT_READY:'Chưa đến lượt ký hoặc bước này đã được tiếp nhận. Hãy tải trạng thái mới.',SIGNING_RECONCILIATION_REQUIRED:'Chưa rõ kết quả ký. Cần đối soát dịch vụ ký trước khi tiếp tục.',CA_GEOMETRY_OVERLAP:'Vùng ký trùng với chữ ký trước. Hãy chọn vùng khác.',KEY_REUSED:'Mã thao tác đã được dùng cho một yêu cầu khác. Cần kiểm tra yêu cầu đã gửi.'};return e instanceof ApiError?m[e.code]??reviewMessage(e):reviewMessage(e);}
export function KyBienBanPage({client}:FeaturePageProps){
 const permission=useContext(HocBongPermissions).includes('hocbong.kkht.signing.sign');
 const [page,setPage]=useState(0),[selected,setSelected]=useState<string|null>(()=>new URLSearchParams(location.search).get('hoSoKiemTraId')),[tick,setTick]=useState(0),[list,setList]=useState<MinutesPage|null>(null),[detail,setDetail]=useState<MinutesDetail|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[loading,setLoading]=useState(false),[denied,setDenied]=useState(false),[ready,setReady]=useState(false),[pending,setPending]=useState<MinutesIntent|null>(null),[retry,setRetry]=useState(false),[pdf,setPdf]=useState<MinutesFile|null>(null),[signMode,setSignMode]=useState(false),[box,setBox]=useState<PdfGeometry|null>(null),[ack,setAck]=useState(false),[pdfReady,setPdfReady]=useState(false);
 const actor=useRef<string|null>(null),generation=useRef(0),alive=useRef(false),flight=useRef(false),authorized=useRef(false);authorized.current=permission&&!denied;
 const valid=()=>alive.current&&authorized.current&&actor.current===client.accountId()&&generation.current===client.sessionGeneration();
 const fail=(e:unknown)=>{setError(message(e));if(e instanceof ApiError&&e.status===403){setDenied(true);setDetail(null);setList(null);setPdf(null);}};
 useEffect(()=>{let cancelled=false;alive.current=true;const off=client.onSessionEnded(()=>{setDenied(true);setReady(false);setPdf(null);setDetail(null);setList(null);});
  void readCurrentAccount(client).then(me=>{if(cancelled||!alive.current)return;actor.current=me.accountId;generation.current=client.sessionGeneration();try{setPending(restoreMinutesIntent(sessionStorage,me.accountId));setReady(true);}catch{setError('Không đọc được thông tin phục hồi. Chưa thể gửi thao tác ký mới.');}}).catch(e=>{if(!cancelled&&alive.current)fail(e);});
  return()=>{cancelled=true;alive.current=false;off();};
 },[client]);
 useEffect(()=>{if(!permission||denied)return;const abort=new AbortController();setLoading(true);setError('');setDetail(null);setList(null);
  void (selected?readMinutes(client,selected,abort.signal):listMinutes(client,page,abort.signal)).then(v=>{if(abort.signal.aborted)return;if('steps'in v)setDetail(v);else setList(v);}).catch(e=>{if(!abort.signal.aborted)fail(e);}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[client,permission,denied,selected,page,tick]);
 useEffect(()=>{if(!detail||!['queued','upload_intent','uploaded','sign_intent','receipt'].includes(detail.state)||pending||busy)return;const timer=setTimeout(()=>setTick(n=>n+1),3000);return()=>clearTimeout(timer);},[detail,pending,busy]);
 useEffect(()=>{setBox(null);setAck(false);setPdfReady(false);},[pdf?.id,pdf?.sha256,signMode]);
 const pdfClient=useMemo(()=>({...client,request:(path:string,init?:RequestInit)=>{if(!pdf||!detail||path!=='/api/ctsv/tep/'+pdf.id+'/noi-dung')throw Error('PDF không thuộc hồ sơ ký.');return client.request('/api/ctsv/hoc-bong/kkht/ky-bien-ban/'+detail.reviewId+'/tep/'+pdf.id+'/noi-dung',{...init,headers:{Accept:'application/pdf'}});}}),[client,pdf,detail?.reviewId]);
 function open(review:string|null){setPdf(null);setSelected(review);setError('');const url=new URL(location.href);if(review)url.searchParams.set('hoSoKiemTraId',review);else url.searchParams.delete('hoSoKiemTraId');history.replaceState(null,'',url);}
 function completed(v:MinutesDetail){if(!valid())return;clearMinutesIntent(sessionStorage,actor.current!);setPending(null);setRetry(false);setSelected(v.reviewId);setDetail(v);setPdf(null);}
 async function send(v:MinutesIntent){if(flight.current||!valid())return;flight.current=true;setBusy(true);setError('');setRetry(false);try{completed(await sendMinutes(client,v));}catch(e){if(valid()){if(e instanceof ApiError&&e.status<500&&e.code!=='KEY_REUSED'){clearMinutesIntent(sessionStorage,actor.current!);setPending(null);fail(e);setTick(n=>n+1);}else setError('Chưa rõ máy chủ đã tiếp nhận hay chưa. Kiểm tra thao tác đã gửi trước khi ký tiếp.');}}finally{flight.current=false;if(alive.current)setBusy(false);}}
 function begin(order:number){if(!detail||!ready||pending||busy||!valid())return;const v:MinutesIntent={accountId:actor.current!,key:crypto.randomUUID(),reviewId:detail.reviewId,order,etag:detail.etag,...(order>0&&box?{geometry:box}:{})};
  try{saveMinutesIntent(sessionStorage,v);setPending(v);void send(v);}catch{setError('Không lưu được thông tin phục hồi. Chưa gửi thao tác ký.');}
 }
 async function checkPending(){if(!pending||!valid()||flight.current)return;flight.current=true;setBusy(true);setError('');try{const v=await lookupMinutes(client,pending);if(!valid())return;if(v)completed(v);else{setRetry(true);setError('Chưa tìm thấy yêu cầu. Có thể kiểm tra lại hoặc gửi lại đúng yêu cầu đã lưu.');}}catch(e){if(valid())fail(e);}finally{flight.current=false;if(alive.current)setBusy(false);}}
 async function recover(){if(!detail||!valid()||busy)return;setBusy(true);setError('');try{const v=await recoverMinutes(client,detail);if(valid())setDetail(v);}catch(e){if(valid())fail(e);}finally{if(alive.current)setBusy(false);}}
 const blocked=busy||!!pending||loading||!ready||!permission||denied;
 if(!permission||denied)return <Alert>Bạn chưa có quyền ký biên bản Học bổng hoặc quyền vừa thay đổi.</Alert>;
 return <div className={`${palette.workspace} ${styles.page}`}>
  <header className={styles.header}><h1>Ký biên bản KKHT</h1><div className={styles.actions}>{selected&&<Button variant="secondary" disabled={busy} onClick={()=>open(null)}>Quay lại danh sách</Button>}<Button icon="reload" variant="secondary" disabled={busy||loading} onClick={()=>setTick(n=>n+1)}>Tải trạng thái mới</Button></div></header>
  {error&&<Alert>{error}</Alert>}
  {pending&&<section className={styles.notice} aria-label="Thao tác ký cần kiểm tra"><p>Có thao tác chưa rõ kết quả của hồ sơ {pending.reviewId}, {pending.order?'bước '+pending.order:'chuẩn bị ký'}. Giữ nguyên yêu cầu để kiểm tra.</p><div className={styles.actions}><Button disabled={busy} onClick={checkPending}>Kiểm tra thao tác đã gửi</Button>{retry&&<Button variant="secondary" disabled={busy} onClick={()=>send(pending)}>Gửi lại đúng yêu cầu</Button>}</div></section>}
  {loading&&<p role="status">Đang tải hồ sơ ký…</p>}
  {list&&<><p>Chỉ hiển thị biên bản đã xác nhận thuộc hồ sơ và lượt ký của bạn.</p><div className={styles.table}><table><thead><tr><th>Đợt xét</th><th>Lần xét</th><th>Trạng thái ký</th><th>Đang chờ</th><th>Thao tác</th></tr></thead><tbody>{list.items.map(v=><tr key={v.reviewId}><td>{v.roundName}</td><td>{v.runId}</td><td>{labels[v.state]}</td><td>{v.currentStep?roles[v.currentStep-1]:'Hoàn tất'}</td><td><button type="button" className={styles.link} onClick={()=>open(v.reviewId)}>Mở biên bản {v.reviewId}</button></td></tr>)}</tbody></table></div>{list.items.length===0&&<p>Chưa có biên bản đến lượt bạn.</p>}<HocBongPagination page={page} size={20} total={list.totalElements} label="Phân trang hồ sơ ký" onChange={setPage}/></>}
  {detail&&<><section className={styles.panel}><h2>{detail.roundName}</h2><p>Chuyên viên → Phó phòng → Phó Hiệu trưởng · {labels[detail.state]}</p><p>Chế độ thử nghiệm: Chuyên viên và Phó Hiệu trưởng dùng chứng thư officer.e@dut.udn.vn; Phó phòng dùng staff.c@dut.udn.vn. Từng người tự xác nhận bước của mình.</p>
   {!detail.configured&&<Alert>Dịch vụ ký chưa sẵn sàng. Cần cấu hình CA, loại văn bản và kho tệp ở backend.</Alert>}
   <div className={styles.actions}><Button icon="view" variant="secondary" onClick={()=>{setSignMode(false);setPdf(detail.original);}}>Xem biên bản gốc</Button>{detail.canPrepare&&<Button disabled={blocked||!detail.configured} onClick={()=>begin(0)}>Chuẩn bị ba bước ký</Button>}{detail.canSign&&<Button disabled={blocked} onClick={()=>{setSignMode(true);setPdf(detail.input);}}>Mở PDF để ký · {roles[detail.currentStep-1]}</Button>}{detail.canRecover&&<Button variant="secondary" disabled={blocked} onClick={recover}>Tiếp tục hoàn tất bước ký</Button>}</div>
  </section>
  <div className={styles.table}><table><thead><tr><th>Bước</th><th>Người ký</th><th>Email chứng thư thử nghiệm</th><th>Trạng thái</th><th>PDF đã ký</th></tr></thead><tbody>{(detail.steps.length?detail.steps:[1,2,3].map(order=>({order,email:order===2?'staff.c@dut.udn.vn':'officer.e@dut.udn.vn',state:'waiting',actorId:null,signedAt:null,errorCode:null,output:null}))).map(s=><tr key={s.order}><td>{s.order}</td><td>{roles[s.order-1]}{s.signedAt&&<p>{new Date(s.signedAt).toLocaleString('vi-VN')}</p>}</td><td>{s.email}</td><td>{labels[s.state]}{s.errorCode&&<p role="status">Cần kiểm tra dịch vụ ký ({s.errorCode}).{s.state==='unknown'?' Chưa gửi lại lệnh ký.':''}</p>}</td><td>{s.output&&<Button icon="view" variant="secondary" onClick={()=>{setSignMode(false);setPdf(s.output);}}>Xem PDF sau bước {s.order}</Button>}</td></tr>)}</tbody></table></div>
  {detail.state==='completed'&&<p role="status">Biên bản đã đủ ba chữ ký. Ký danh sách kết quả và công bố là các bước tiếp theo.</p>}
  </>}
  {pdf&&detail&&<HocBongDialog title={signMode?'Ký biên bản · '+roles[detail.currentStep-1]:'Xem biên bản đã lưu'} size="wide" fillHeight busy={busy} unresolved={!!pending} unsaved={signMode&&!!box&&!pending} onClose={()=>setPdf(null)} onHold={()=>setPdf(null)} error={error}
   footer={close=><><Button variant="secondary" disabled={busy} onClick={close}>Đóng</Button>{signMode&&<Button icon="check" disabled={blocked||!detail.canSign||!pdfReady||!box||!ack} onClick={()=>begin(detail.currentStep)}>Xác nhận ký PDF này</Button>}</>}>
   <p>{pdf.fileName}</p>{signMode&&<><p>Chọn vùng chữ ký trên đúng trang PDF. Bước này dùng kết quả đã lưu của người ký trước.</p><label className={styles.check}><input type="checkbox" checked={ack} disabled={blocked} onChange={e=>setAck(e.target.checked)}/>Tôi đã xem đúng biên bản và đồng ý ký tại vùng đã chọn.</label></>}
   <div className={styles.preview}><PdfViewer key={pdf.id+':'+signMode} client={pdfClient} fileId={pdf.id} fileName={pdf.fileName} expectedSha256={pdf.sha256} title="Biên bản ký số" fillContainer compact selectable={signMode&&!blocked} selection={box} onSelectionChange={setBox} onReady={()=>setPdfReady(true)}/></div>
  </HocBongDialog>}
 </div>;
}
