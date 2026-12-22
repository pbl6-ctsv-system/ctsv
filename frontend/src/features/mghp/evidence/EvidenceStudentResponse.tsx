import {useMghpCan} from '../api/MghpPermissions';
import {useEffect,useRef,useState} from 'react';
import {PdfViewer} from '../../../shared/ui/pdf';
import {SigningDialog} from '../signing/SigningDialog';
import {officialResponse,hasPreparedPdf} from './model.mjs';
import type {ChildProps,Row} from './types';
import css from './Evidence.module.css';
export function EvidenceStudentResponse({api,client,resource,busy,run,changed}:ChildProps){
 const canInteract=useMghpCan('mghp.self.interact');
 const request=resource.data;const [draft,setDraft]=useState<Record<string,Row>>({}),[confirm,setConfirm]=useState(false),[options,setOptions]=useState<Record<string,Row[]>>({}),[preview,setPreview]=useState<Row|null>(null);
 const op=useRef(crypto.randomUUID());const dirty=Object.keys(draft).length>0&&request.status==='open';
 useEffect(()=>{if(!dirty)return;const warn=(e:BeforeUnloadEvent)=>{e.preventDefault();e.returnValue='';};window.addEventListener('beforeunload',warn);return()=>window.removeEventListener('beforeunload',warn);},[dirty]);
 function change(id:string,delta:Row){setDraft(previous=>({...previous,[id]:{...(previous[id]??{}),...delta}}));}
 async function upload(item:Row,file:File){await run(async()=>{const stored=await api.upload(file);change(item.id,{mode:'provided',fileId:stored.id,name:file.name,sourceDocumentId:null});},'PDF đã được tải lên. Chưa gửi phản hồi chính thức.');}
 async function chooseExisting(item:Row){await run(async()=>{const r=await api.read('/minh-chung/nghia-vu/'+item.duty.id);setOptions(previous=>({...previous,[item.id]:r.data.availableDocuments??[]}));change(item.id,{mode:'reused',fileId:null,sourceDocumentId:null});});}
 async function send(){await run(async()=>{const body=officialResponse(request,draft,op.current);if(body.items.some((x:Row)=>x.mode==='provided'&&!x.fileId||x.mode==='reused'&&!x.sourceDocumentId))throw new Error('Chọn đủ PDF cho các mục đã đánh dấu cung cấp, hoặc chuyển mục đó sang Chưa có giấy.');
  const result=await api.write('/minh-chung/yeu-cau/'+request.id+'/phan-hoi',body,resource.tag);changed(result);setDraft({});setConfirm(false);
 },'Đã gửi phản hồi chính thức. Chuyên viên sẽ xác minh; giấy chưa tự chuyển thành hợp lệ.');}
 const provided=request.items.filter((item:Row)=>hasPreparedPdf(draft[item.id]));const missing=request.items.length-provided.length;
 if(!request.canRespond)return <div className={css.notice}>{request.status==='responded'||request.status==='completed'?'Bạn đã gửi phản hồi hoặc yêu cầu đã được xử lý. Nội dung đã gửi không thể sửa; xem lại từng giấy và kết quả bên dưới.':request.sourceSealed?'Nguồn đã chốt. Yêu cầu chỉ để xem lịch sử.':'Yêu cầu chưa cho phép nộp hoặc đã quá hạn. Chỉ có thể nộp tiếp sau khi chuyên viên gia hạn hợp lệ.'}</div>;
 return <>
  <div className={css.notice}>Chỉ cập nhật giấy được yêu cầu. Bạn có thể gửi thiếu giấy, nhưng chỉ có <strong>một lần gửi chính thức</strong> cho vòng này. Giấy thiếu hoặc không đạt có thể khiến bạn chưa đủ căn cứ cho kỳ đang xét; không mặc định có thêm vòng sau.</div>
  {request.items.map((item:Row)=>{const value=draft[item.id]??{mode:'missing'};return <section className={css.documentRow} key={item.id}><div className={css.bar}><h3>{item.duty.typeName}</h3><span className={css.badge}>{hasPreparedPdf(value)?'Đã chuẩn bị PDF':'Chưa cung cấp'}</span></div><p>{item.duty.reason}</p>
   <fieldset disabled={busy}><div className={css.actions}>
    <label>Tải PDF<input aria-label={'Tải PDF cho '+item.duty.typeName} type="file" accept=".pdf,application/pdf" onChange={e=>{const f=e.target.files?.[0];e.currentTarget.value='';if(f)void upload(item,f);}}/></label>
    <button type="button" onClick={()=>void chooseExisting(item)}>Chọn giấy đã có</button>
    <button type="button" onClick={()=>change(item.id,{mode:'missing',fileId:null,sourceDocumentId:null,name:null})}>Chưa có giấy này</button>
   </div>
   {value.mode==='reused'&&<label>PDF trong hồ sơ của bạn<select value={value.sourceDocumentId??''} onChange={e=>{const p=options[item.id]?.find(v=>v.id===e.target.value);change(item.id,{sourceDocumentId:e.target.value||null,name:p?.name});}}><option value="">Chọn bản giấy</option>{(options[item.id]??[]).map((p:Row)=><option key={p.id} value={p.id}>{p.name} · Bản nộp {p.revision}</option>)}</select></label>}
   {value.mode==='provided'&&<><p>✓ {value.name}</p><details><summary>Thông tin ghi trên giấy (nếu có)</summary><div className={css.grid}>{[['documentNumber','Số giấy'],['issuer','Cơ quan cấp'],['issuedOn','Ngày cấp'],['expiresOn','Ngày hết hạn thực tế']].map(([key,label])=><label key={key}>{label}<input type={key.endsWith('On')?'date':'text'} value={value[key]??''} onChange={e=>change(item.id,{[key]:e.target.value||null})}/></label>)}</div></details></>}
   {value.mode!=='missing'&&<button type="button" onClick={()=>{const fileId=value.fileId??options[item.id]?.find(p=>p.id===value.sourceDocumentId)?.fileId;if(fileId)setPreview({fileId,title:value.name??item.duty.typeName});}} disabled={value.mode==='reused'&&!value.sourceDocumentId}>Xem PDF đã chọn</button>}
   </fieldset>
  </section>;})}
  {preview&&<section className={css.card}><div className={css.head}><h3>{preview.title}</h3><button onClick={()=>setPreview(null)}>Đóng phần xem PDF</button></div><PdfViewer key={preview.fileId} client={client} fileId={preview.fileId} title={preview.title}/></section>}
  <p className={css.muted}>Bản đang soạn chưa được gửi; lựa chọn trên form không được lưu qua làm mới trang. PDF chỉ được gắn vào phản hồi khi bạn xác nhận Gửi.</p>
  <button className={css.primary} disabled={busy||!canInteract} onClick={()=>setConfirm(true)}>Xem lại và gửi bổ sung</button>
  {confirm&&<SigningDialog title="Gửi phản hồi bổ sung chính thức" busy={busy} onClose={()=>setConfirm(false)}><p><strong>{provided.length} / {request.items.length} giấy đã chuẩn bị.</strong></p>{missing>0&&<p className={css.notice+' '+css.warning}>Còn {missing} giấy chưa cung cấp. Hệ thống vẫn nhận một phản hồi thiếu giấy để chuyên viên xử lý; không tự coi nghĩa vụ đã đáp ứng.</p>}<ul>{request.items.map((item:Row)=><li key={item.id}>{item.duty.typeName}: {hasPreparedPdf(draft[item.id])?'Có PDF':'Chưa cung cấp'}</li>)}</ul><p>Sau khi gửi, bạn không thể sửa hoặc gửi thêm trong yêu cầu này. Chuyên viên có thể mở vòng mới khi còn điều kiện xử lý.</p><div className={css.dialogActions}><button disabled={busy} onClick={()=>setConfirm(false)}>Quay lại bổ sung</button><button disabled={busy||!canInteract} className={css.primary} onClick={()=>void send()}>{busy?'Đang gửi…':'Gửi chính thức'}</button></div></SigningDialog>}
 </>;
}
