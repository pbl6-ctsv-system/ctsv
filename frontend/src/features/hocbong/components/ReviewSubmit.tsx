import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import type {ReviewContext} from '../types/review';
import type {CouncilDetail} from '../types/council';
import {readReviewContext} from '../api/review';
import {readCouncilRevision} from '../api/council';
import {readDocument,type HbDocument} from '../api/council-documents';
import {useHocBongAction} from '../access/HocBongPermissions';
import {useReviewCommand,reviewMessage} from '../hooks/useReviewCommand';
import {ReviewPending} from './ReviewPending';
import {HocBongDialog} from './HocBongDialog';
import {HocBongButton as Button} from './HocBongButton';
import {CouncilPdfPreview,useCouncilPdfPreview} from './CouncilPdfPreview';
import {exactDecimal} from '../api/data-presentation.mjs';
export function ReviewSubmit({client,roundId,runId,revisionId,onClose,onSent,onForbidden}:{client:AuthClient;roundId:string;runId:string;revisionId:string;onClose:()=>void;onSent:()=>void;onForbidden:()=>void}){
 const preview=useCouncilPdfPreview();
 const [context,setContext]=useState<ReviewContext|null>(null),[council,setCouncil]=useState<CouncilDetail|null>(null),[docs,setDocs]=useState<{body:HbDocument;etag:string}[]>([]),[chosen,setChosen]=useState(''),[error,setError]=useState(''),[tick,setTick]=useState(0),[loading,setLoading]=useState(true);
 const command=useReviewCommand(client,value=>{const r=value.body.review;if(r.roundId!==roundId||r.runId!==runId||r.revisionId!==revisionId){window.location.assign('/quan-ly/hoc-bong/kiem-tra?vongKiemTraId='+r.id);return;}onSent();},onForbidden),canSubmit=useHocBongAction(context,'review.submit','hocbong.kkht.decision.manage'),selected=docs.find(d=>d.body.id===chosen);
 useEffect(()=>{const a=new AbortController();setLoading(true);setError('');setContext(null);setCouncil(null);setDocs([]);setChosen('');preview.clear();void readReviewContext(client,roundId,runId,a.signal).then(async c=>{if(c.revisionId!==revisionId)throw Error('Có phiên Hội đồng mới. Đóng hộp thoại và đối chiếu phiên mới nhất trước khi gửi.');const v=await readCouncilRevision(client,roundId,runId,revisionId,a.signal),items=await Promise.all(v.documentIds.map(id=>readDocument(client,roundId,runId,id,a.signal)));if(!a.signal.aborted){setContext(c);setCouncil(v);const eligible=items.filter(d=>d.body.type==='BIEN_BAN_HOI_DONG'&&d.body.scope.kind==='round');setDocs(eligible);if(eligible.length===1)setChosen(eligible[0].body.id);}}).catch(e=>{if(!a.signal.aborted){setError(reviewMessage(e));if(e instanceof ApiError&&e.status===403)onForbidden();}}).finally(()=>{if(!a.signal.aborted)setLoading(false);});return()=>a.abort();},[client,roundId,runId,revisionId,tick]);
 return <><HocBongDialog open={!preview.version} size="wide" title="Gửi Phó phòng kiểm tra" onClose={onClose} busy={command.busy} error={command.error||error} footer={<><Button variant="secondary" disabled={command.busy} onClick={onClose}>Đóng</Button><Button icon="send" disabled={loading||!command.ready||!!command.intent||!selected||!canSubmit||command.busy} onClick={()=>{if(context&&selected)command.begin({kind:'submit',roundId,runId,etag:context.workflowEtag,input:{revisionId,documentId:selected.body.id,documentVersionId:selected.body.version.id,documentSha256:selected.body.version.file.sha256,documentEtag:selected.etag}});}}>Xác nhận gửi kiểm tra</Button></>}>
  {loading&&<p role="status">Đang đối chiếu phiên và biên bản…</p>}{command.notice&&<p role="status">{command.notice}</p>}<ReviewPending command={command}/>
  {council&&<p>Phiên Hội đồng {council.number} · {council.grantedCount} Cấp / {council.eligibleCount-council.grantedCount} Không cấp · Tổng {exactDecimal(council.totalAmount)} VND.</p>}
  <p>Mọi Phó phòng có quyền đều có thể kiểm tra hồ sơ này. Khi gửi, biên bản được giữ đúng phiên; đợt tạm ngừng chỉnh sửa đến khi Phó phòng yêu cầu sửa hoặc xác nhận.</p>
  {!loading&&!error&&council&&docs.length===0&&<p>Cần tải và gắn biên bản vào đúng phiên Hội đồng trước khi gửi. Đóng hộp thoại và mở “Biên bản phiên” để bổ sung.</p>}
  {docs.length>0&&<label>Biên bản gửi kiểm tra<select value={chosen} disabled={command.busy||!!command.intent} onChange={e=>{setChosen(e.target.value);preview.clear();}}><option value="">Chọn biên bản</option>{docs.map(d=><option key={d.body.id} value={d.body.id}>{d.body.version.file.fileName} · Phiên PDF {d.body.version.number}</option>)}</select></label>}
  {selected&&<Button icon="view" variant="secondary" disabled={command.busy} onClick={event=>preview.open(selected.body.version,event.currentTarget)}>Xem biên bản trước khi gửi</Button>}
  {context&&!context.canSubmit&&<p>{context.blockingReasons.map(r=>r==='ROUND_NOT_EDITABLE'?'Đợt đang được kiểm tra hoặc đã xác nhận.':r==='PREPARED_DATA_CHANGED'?'Đầu vào hoặc phiên quỹ đã thay đổi. Cần đối chiếu và chạy xét lại.':'Chưa có kết quả phù hợp để gửi.').join(' ')}</p>}
  {!loading&&<Button icon="reload" variant="secondary" disabled={command.busy||!!command.intent} onClick={()=>setTick(n=>n+1)}>Đối chiếu lại trước khi gửi</Button>}
 </HocBongDialog>{preview.version&&<CouncilPdfPreview client={client} version={preview.version} onClose={preview.close} returnFocus={preview.returnFocus}/>}</>;
}
