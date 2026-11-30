import {useState} from 'react';
import {SigningDialog} from '../signing/SigningDialog';
import {vietnamInput,vietnamInstant} from '../configuration/model.mjs';
import {dateTime} from '../presentation.mjs';
import {EvidenceCompose} from './EvidenceContext';
import {EvidenceStudentResponse} from './EvidenceStudentResponse';
import {EvidenceVerificationPanel} from './EvidenceVerificationPanel';
import {History,RequestState} from './EvidenceShared';
import type {ChildProps,Resource,Row} from './types';
import css from './Evidence.module.css';
export function EvidenceRequest(props:ChildProps){
 const {api,resource,staff,busy,run,go,changed}=props,r=resource.data;
 const [tab,setTab]=useState(r.status==='responded'||r.status==='completed'?'papers':'content'),[edit,setEdit]=useState<Resource|null>(null),[dialog,setDialog]=useState(''),[deadline,setDeadline]=useState(''),[reason,setReason]=useState('');
 const overdue=r.overdue??(['open','expired'].includes(r.status)&&new Date(r.deadline)<new Date());
 const terminal=['completed','cancelled'].includes(r.status),canWrite=staff&&!terminal&&!r.sourceSealed;
 const allFinal=r.items.every((x:Row)=>['satisfied','unsatisfied','not_applicable'].includes(x.reviewResult));
 const completed=r.items.filter((x:Row)=>x.reviewResult==='satisfied').length;
 const noticeRevision=new URLSearchParams(location.search).get('phien-ban');
 if(edit)return <EvidenceCompose context={edit} props={props} request={resource} onClose={()=>setEdit(null)}/>;
 async function command(){await run(async()=>{const path='/minh-chung/yeu-cau/'+r.id;
  if(dialog==='extend')changed(await api.write(path+'/han-nop',{deadline:vietnamInstant(deadline),reason:reason.trim(),exceptional:overdue},resource.tag,'PUT'));
  else changed(await api.write(path+(dialog==='cancel'?'/huy':'/hoan-tat'),{reason:reason.trim()},resource.tag));
  setDialog('');setReason('');
 },dialog==='extend'?'Đã gia hạn và gửi thông báo. Mốc hạn cũ được giữ trong lịch sử.':dialog==='cancel'?'Đã hủy yêu cầu theo lý do, không coi nghĩa vụ là đã đáp ứng.':'Đã kết thúc yêu cầu. Xem kết quả từng giấy; kết quả MGHP cũ giữ nguyên.');}
 function openDialog(kind:string){setDialog(kind);setReason('');setDeadline(vietnamInput(r.deadline));}
 return <>
  <section className={css.card}><div className={css.head}><div><h2>{r.student.name}</h2><p>{r.student.code} · {r.semester.academicYear} · {r.semester.name}</p></div><a href={(staff?'/mghp/tiep-nhan-ho-so':'/mghp/ho-so')+'?ho-so='+r.application.id}>Xem hồ sơ gốc</a></div><RequestState value={r}/>
   <div className={css.steps}><span>1. Yêu cầu đã gửi</span><span>→</span><strong>2. {r.respondedAt?'Đã nhận phản hồi':'Chờ sinh viên'}</strong><span>→</span><span>3. {completed}/{r.items.length} giấy đủ căn cứ</span><span>→</span><span>4. {terminal?'Đã kết thúc':'Chưa kết thúc yêu cầu'}</span></div>
   {r.sourceSealed&&<p className={css.readOnly}>Nguồn của đợt đã chốt. Chỉ xem lại nội dung và căn cứ đúng phiên bản.</p>}
   {noticeRevision&&noticeRevision!==r.revisionId&&<p className={css.notice+' '+css.warning}>Thông báo bạn mở thuộc một nội dung cũ. Yêu cầu hiện đã được cập nhật. Xem nội dung hiện tại bên dưới và đối chiếu ở Lịch sử.</p>}
   <nav className={css.tabs} aria-label="Nội dung yêu cầu bổ sung">{[['content','Nội dung yêu cầu'],['papers',staff?'Giấy đã phản hồi':'Phản hồi của tôi'],['history','Lịch sử và phiên bản']].map(([key,label])=><button key={key} onClick={()=>setTab(key)} aria-pressed={tab===key}>{label}</button>)}</nav>
  </section>
  {tab==='content'&&<section className={css.card}><h2>Nội dung chuyên viên yêu cầu</h2><p style={{whiteSpace:'pre-wrap'}}>{r.reason}</p><div className={css.stack}>{r.items.map((x:Row)=><div key={x.id} className={css.selection}><strong>{x.duty.typeName}</strong><p>{x.duty.reason}</p>{staff&&<button onClick={()=>go('duty',x.duty.id)}>Xem giấy cũ và căn cứ</button>}</div>)}</div>
   {canWrite&&<div className={css.actions}>
    {r.canEdit&&<button onClick={()=>void run(async()=>{setEdit(await api.read('/ngu-canh-minh-chung/'+r.contextId));})}>Sửa nội dung / thêm giấy</button>}
    {['open','expired'].includes(r.status)&&<button onClick={()=>openDialog('extend')}>{overdue?'Gia hạn ngoại lệ sau hạn':'Gia hạn nộp'}</button>}
    {overdue&&<p className={css.notice+' '+css.warning}>Đã hết hạn nhưng chưa nhận phản hồi. Chuyên viên có thể xem xét gia hạn ngoại lệ, hoặc kết thúc với kết quả không phản hồi. Không tự sửa ngày nộp hay kết quả công bố cũ.</p>}
    <button onClick={()=>go('context',r.contextId)}>Mở công việc của hồ sơ</button>
   </div>}
   {!staff&&r.canRespond&&<button className={css.primary} onClick={()=>setTab('papers')}>Chuẩn bị và gửi giấy →</button>}
  </section>}
  {tab==='papers'&&(!staff&&r.status==='open'?<section className={css.card}><h2>Chuẩn bị phản hồi bổ sung</h2><EvidenceStudentResponse {...props}/></section>:r.respondedAt?<EvidenceVerificationPanel {...props}/>:<section className={css.card}><h2>Chưa có phản hồi chính thức</h2><p>Sinh viên chưa gửi. Các PDF đang chuẩn bị chưa được coi là bản nộp.</p>{!staff&&<EvidenceStudentResponse {...props}/>}</section>)}
  {tab==='history'&&<section className={css.card}><h2>Nội dung đã phát hành</h2>{r.revisions.map((v:Row)=><details key={v.id} open={v.id===noticeRevision}><summary>Nội dung lần {v.number} · {dateTime(v.issuedAt)}{v.id===r.revisionId?' · Hiện tại':''}</summary><p style={{whiteSpace:'pre-wrap'}}>{v.reason}</p><p>Hạn được thông báo: {dateTime(v.deadline)}</p><ul>{v.items.map((x:Row)=><li key={x.id}>{r.items.find((a:Row)=>a.duty.id===x.dutyId)?.duty.typeName??'Giấy theo phiên bản yêu cầu'} · {x.reason}</li>)}</ul><p className={css.muted}>Nội dung này được giữ nguyên theo thời điểm phát hành.</p></details>)}<hr className={css.divider}/><h2>Nhật ký xử lý</h2><History rows={r.history.filter((e:Row)=>e.requestId===r.id)}/></section>}
  {canWrite&&<section className={css.card}><h2>Kết thúc hoặc xử lý tiếp</h2><p>{completed} giấy đã đủ căn cứ / {r.items.length} giấy được yêu cầu.</p><div className={css.actions}>{(r.status==='responded'&&allFinal||overdue)&&<button className={css.primary} disabled={busy} onClick={()=>openDialog('complete')}>{overdue&&!r.respondedAt?'Kết thúc: không phản hồi đúng hạn':'Kết thúc yêu cầu đã xử lý'}</button>}<button disabled={busy} onClick={()=>go('context',r.contextId)}>Xem công việc còn lại</button><details><summary>Hủy khi không còn cần yêu cầu</summary><p>Không dùng hủy để thay cho kết luận thiếu giấy hoặc quá hạn.</p><button className={css.danger} disabled={busy} onClick={()=>openDialog('cancel')}>Hủy yêu cầu có lý do</button></details></div>{r.status==='responded'&&!allFinal&&<p className={css.muted}>Xác minh hoặc ghi nhận chưa đáp ứng cho từng giấy trước khi kết thúc.</p>}</section>}
  {terminal&&staff&&<section className={css.card}><p>Kết thúc yêu cầu không tự kết luận mọi giấy đều đạt. Nếu còn cần bổ sung và còn thời gian xử lý, chuyên viên có thể phát hành vòng tiếp từ công việc của hồ sơ.</p><button className={css.primary} onClick={()=>go('context',r.contextId)}>Mở công việc để xử lý tiếp</button></section>}
  {dialog&&<SigningDialog title={dialog==='extend'?overdue?'Gia hạn ngoại lệ sau hạn':'Gia hạn nộp bổ sung':dialog==='cancel'?'Hủy yêu cầu bổ sung':'Kết thúc yêu cầu bổ sung'} busy={busy} onClose={()=>setDialog('')}>
   {dialog==='extend'&&<><p>Hạn cũ: {dateTime(r.deadline)}. Áp dụng một hạn chung cho tất cả giấy trong yêu cầu.</p>{overdue&&<p className={css.notice+' '+css.warning}>Chỉ gia hạn khi nguồn tương ứng chưa chốt và vẫn có thể tiếp nhận hợp lệ. Không thay đổi kết quả đã công bố hoặc sửa ngược ngày nộp.</p>}<label>Hạn mới (giờ Việt Nam)<input type="datetime-local" step="1" value={deadline} onChange={e=>setDeadline(e.target.value)}/></label></>}
   {dialog==='complete'&&<p>{overdue&&!r.respondedAt?'Kết thúc với kết quả không phản hồi đúng hạn, không tạo bản nộp giả.':`${completed}/${r.items.length} giấy đủ căn cứ. Kết quả từng giấy vẫn được giữ riêng.`}</p>}
   <label>Lý do<textarea required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)}/></label><div className={css.dialogActions}><button disabled={busy} onClick={()=>setDialog('')}>Quay lại</button><button disabled={busy||!reason.trim()||dialog==='extend'&&!deadline} className={css.primary} onClick={()=>void command()}>{busy?'Đang lưu…':dialog==='extend'?'Xác nhận gia hạn':dialog==='cancel'?'Xác nhận hủy':'Xác nhận kết thúc'}</button></div>
  </SigningDialog>}
 </>;
}
