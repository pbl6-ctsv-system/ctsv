import {useEffect,useState} from 'react';
import {PdfViewer} from '../../../shared/ui/pdf';
import {SigningDialog} from '../signing/SigningDialog';
import {MetadataForm,Badge,day} from './EvidenceShared';
import {latestChecks,checkLabels,verificationInput} from './model.mjs';
import type {ChildProps,Row,Resource} from './types';
import css from './Evidence.module.css';
export function EvidenceVerificationPanel(props:ChildProps){
 const {api,client,resource,busy,run,changed,staff}=props,request=resource.data;
 const [selected,setSelected]=useState(request.items.find((x:Row)=>!x.reviewResult)?.id??request.items[0]?.id??''),[metadata,setMetadata]=useState<Row>({expiryKind:'unknown'}),[reason,setReason]=useState(''),[reject,setReject]=useState(false),[confirm,setConfirm]=useState(false);
 const item=request.items.find((x:Row)=>x.id===selected),doc=item?.documents?.[0],checks=latestChecks(item?.checks??[]);
 const frozen=!staff||request.status!=='responded'||request.sourceSealed||['satisfied','unsatisfied','not_applicable'].includes(item?.reviewResult);
 useEffect(()=>{setMetadata({expiryKind:'unknown',issuedOn:doc?.issuedOn??null});setReason('');setReject(false);},[selected]);
 if(!item)return <p className={css.empty}>Chưa có giấy phản hồi.</p>;
 const required=Object.keys(checkLabels).filter(kind=>kind!=='hard_copy'||item.duty.ruleSnapshot?.hardCopy);
 const canConfirm=!!doc&&required.every(kind=>checks[kind]?.result==='pass')&&metadata.expiryKind!=='unknown'&&metadata.proofFrom&&metadata.proofUntil&&(metadata.expiryKind!=='dated'||metadata.expiresOn);
 function apply(result:Resource){changed(result);const next=result.data.items.find((x:Row)=>!x.reviewResult);if(next)setSelected(next.id);}
 async function conclusion(result:string){await run(async()=>{const reply=await api.write('/minh-chung/muc/'+item.id+'/xac-nhan',verificationInput(item,metadata,result,reason),resource.tag);apply(reply);setConfirm(false);setReject(false);},result==='satisfied'?'Đã xác minh đúng bản giấy cho học kỳ này. Chưa tự công bố kết quả MGHP.':'Đã ghi nhận giấy chưa đáp ứng và giữ lý do xử lý.');}
 const verification=item.confirmations?.at(-1);
 return <>
  <div className={css.paperList} aria-label="Các giấy trong phản hồi">{request.items.map((x:Row)=><button key={x.id} aria-pressed={selected===x.id} onClick={()=>setSelected(x.id)} disabled={busy}><strong>{x.duty.typeName}</strong><br/><span>{x.reviewResult==='satisfied'?'✓ Đã xác minh':x.reviewResult==='unsatisfied'?'Chưa đáp ứng':x.receiptMode==='missing'?'Chưa cung cấp PDF':'Chờ xác minh'}</span></button>)}</div>
  <div className={css.split}><section className={css.card}><h3>{item.duty.typeName}</h3><p className={css.muted}>{item.duty.reason}</p>{doc?<PdfViewer key={doc.fileId} client={client} fileId={doc.fileId} title={item.duty.typeName}/>:<div className={css.empty}><h3>Sinh viên chưa cung cấp giấy này</h3><p>Đã ghi nhận trong phản hồi chính thức. Không có tệp PDF để kiểm tra.</p></div>}</section>
   <aside className={css.rail}><section className={css.card}><h3>Xác minh giấy bổ sung</h3><p className={css.muted}>{request.semester.academicYear} · {request.semester.name}</p>
    {item.reviewResult&&<Badge state={item.reviewResult}/>}
    {frozen?<>{verification&&<dl className={css.meta}><div><dt>Khoảng chứng minh</dt><dd>{day(verification.proofFrom)} – {day(verification.proofUntil)}</dd></div><div><dt>Hạn thực tế</dt><dd>{verification.expiryKind==='none'?'Không có ngày hết hạn':verification.expiryKind==='unknown'?'Chưa xác minh':day(verification.expiresOn)}</dd></div></dl>}{verification?.reason&&<p>{verification.reason}</p>}<p className={css.muted}>{!staff?'Kết quả do chuyên viên xác minh.':request.sourceSealed?'Nguồn đã chốt; giữ nguyên căn cứ lịch sử.':'Kết quả cuối đã được ghi nhận cho đúng bản giấy.'}</p></>:<>
     {doc&&<><p className={css.muted}>Ghi nhận các phần đã kiểm. Một xác nhận cuối khi đủ căn cứ, không tách thành hai quyết định PDF và bản cứng.</p><div className={css.checks}>{required.map(kind=><button className={css.checkButton} key={kind} disabled={busy} aria-pressed={checks[kind]?.result==='pass'} onClick={()=>void run(async()=>{changed(await api.write('/minh-chung/muc/'+item.id+'/kiem-tra',{kind,result:checks[kind]?.result==='pass'?'needs_verification':'pass',note:null},resource.tag));})}><span>{checkLabels[kind]}</span><span>{checks[kind]?.result==='pass'?'✓':'○'}</span></button>)}</div>
      <hr className={css.divider}/><MetadataForm value={metadata} change={setMetadata} semester={request.semester} disabled={busy}/>
      <p className={css.muted}>Ngày hết hạn và khoảng chứng minh được chuyên viên xác minh; không lấy hạn yêu cầu làm hạn của giấy.</p>
      <button className={css.primary} disabled={busy||!canConfirm} onClick={()=>setConfirm(true)}>Xác nhận giấy hợp lệ</button>{!canConfirm&&<p className={css.muted}>Kiểm đủ các mục và xác minh thông tin thời gian để tiếp tục.</p>}
     </>}
     <button className={css.danger} disabled={busy} onClick={()=>setReject(r=>!r)}>{doc?'Giấy chưa đáp ứng':'Ghi nhận giấy chưa cung cấp'}</button>
     {reject&&<div className={css.stack}><label>Lý do chưa đáp ứng<textarea required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)} placeholder="Nêu rõ giấy thiếu hoặc điểm chưa phù hợp"/></label><button disabled={busy||!reason.trim()} className={css.danger} onClick={()=>void conclusion('unsatisfied')}>Xác nhận chưa đáp ứng</button></div>}
    </>}
   </section></aside>
  </div>
  {confirm&&<SigningDialog title="Xác nhận cuối cho giấy bổ sung" busy={busy} onClose={()=>setConfirm(false)}><p><strong>{item.duty.typeName}</strong> · {request.student.name}</p><p>Áp dụng cho {request.semester.name}: {day(metadata.proofFrom)} – {day(metadata.proofUntil)}.</p><p>Giấy được ghi nhận đủ căn cứ sau các bước kiểm tra. Kết quả MGHP đã công bố trước đó không bị thay đổi.</p><div className={css.dialogActions}><button disabled={busy} onClick={()=>setConfirm(false)}>Kiểm tra lại</button><button disabled={busy} className={css.primary} onClick={()=>void conclusion('satisfied')}>Xác nhận giấy hợp lệ</button></div></SigningDialog>}
 </>;
}
