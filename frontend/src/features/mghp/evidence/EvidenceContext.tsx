import {useMghpCan} from '../api/MghpPermissions';
import {useEffect,useRef,useState,type FormEvent} from 'react';
import {PdfViewer} from '../../../shared/ui/pdf';
import {RoundFilterBar} from '../filters/RoundFilterBar';
import {SigningDialog} from '../signing/SigningDialog';
import {vietnamInput,vietnamInstant} from '../configuration/model.mjs';
import {dateTime} from '../presentation.mjs';
import {Badge,day,History,MetadataForm} from './EvidenceShared';
import {ruleLabels,checkLabels,latestChecks} from './model.mjs';
import {EvidenceSourceEditor} from './EvidenceSourceEditor';
import {EvidenceTabs,EvidencePanel} from './EvidenceTabs';
import type {ChildProps,Resource,Row} from './types';
import css from './Evidence.module.css';
export function EvidenceCompose({context,props,request,onClose}:{context:Resource;props:ChildProps;request?:Resource;onClose:()=>void}){
 const canAdjust=useMghpCan('mghp.record.adjust');
 const {api,busy,run,go,changed}=props,ctx=context.data;
 const required=request?.data.items.map((x:Row)=>x.duty.id)??[];
 const [selected,setSelected]=useState<string[]>(required),[reason,setReason]=useState(request?.data.reason??''),[deadline,setDeadline]=useState(vietnamInput(request?.data.deadline)),[confirm,setConfirm]=useState(false);
 const operation=useRef(crypto.randomUUID());const blocked=ctx.activeRequest&&ctx.activeRequest.id!==request?.data.id;
 const choices=ctx.duties.filter((d:Row)=>d.status!=='satisfied'||required.includes(d.id));
 async function submit(){await run(async()=>{const body={reason:reason.trim(),deadline:vietnamInstant(deadline),dutyIds:selected};const result=request?await api.write('/minh-chung/yeu-cau/'+request.data.id+'/noi-dung',body,request.tag,'PUT'):await api.write('/ngu-canh-minh-chung/'+ctx.id+'/yeu-cau',{operationId:operation.current,...body},context.tag);
  setConfirm(false);if(request){changed(result);onClose();}else go('request',result.data.id);
 },request?'Đã cập nhật nội dung. Sinh viên nhận thông báo mới, nội dung cũ vẫn được giữ.':'Đã gửi yêu cầu bổ sung cho sinh viên.');}
 return <section className={css.card}><h2>{request?'Cập nhật yêu cầu đang mở':'Soạn yêu cầu bổ sung'}</h2><p className={css.muted}>{ctx.student.name} · {ctx.semester.academicYear} · {ctx.semester.name}. </p>
  {blocked&&<div className={css.notice+' '+css.warning}><strong>Đang có yêu cầu khác trên hồ sơ này</strong><p>{ctx.activeRequest.semesterName??'Yêu cầu trước'} · hạn {dateTime(ctx.activeRequest.deadline)}. Có thể chuẩn bị, nhưng chỉ gửi sau khi yêu cầu trước kết thúc hợp lệ. Không tự gia hạn hoặc kết luận sinh viên nộp muộn khi chưa được nhận yêu cầu.</p><button onClick={()=>go('request',ctx.activeRequest.id)}>Mở yêu cầu đang hoạt động</button></div>}
  <form onSubmit={e=>{e.preventDefault();if(selected.length)setConfirm(true);}} className={css.stack}><fieldset disabled={busy}>
   <h3>Giấy cần sinh viên cập nhật</h3>{choices.map((d:Row)=><label className={css.check} key={d.id}><input type="checkbox" checked={selected.includes(d.id)} disabled={required.includes(d.id)} onChange={e=>setSelected(ids=>e.target.checked?[...ids,d.id]:ids.filter(id=>id!==d.id))}/><span><strong>{d.typeName}</strong><span className={css.muted}> · {d.reason}</span></span></label>)}
   {!choices.length&&<p>Chưa có giấy trong danh sách yêu cầu.</p>}
   <label>Nội dung gửi sinh viên<textarea required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)} placeholder="Nêu rõ các giấy cần nộp và điểm cần cập nhật"/></label>
   <label>Hạn nộp chung<input type="datetime-local" required step="1" value={deadline} onChange={e=>setDeadline(e.target.value)}/></label><p className={css.muted}>Giờ Việt Nam; áp dụng cho tất cả giấy trong yêu cầu.</p>
  </fieldset><div className={css.actions}><button type="button" onClick={onClose} disabled={busy}>Quay lại</button><button className={css.primary} disabled={busy||!canAdjust||!selected.length||!!blocked}>{request?'Xem lại nội dung cập nhật':'Xem lại và gửi yêu cầu'}</button></div></form>
  {confirm&&<SigningDialog title={request?'Xác nhận cập nhật yêu cầu':'Xác nhận gửi yêu cầu bổ sung'} busy={busy} onClose={()=>setConfirm(false)}><p><strong>{ctx.student.name}</strong> · {ctx.semester.name}</p><p>{selected.length} loại giấy · hạn {dateTime(vietnamInstant(deadline))}</p><p style={{whiteSpace:'pre-wrap'}}>{reason}</p><p>Sinh viên sẽ nhận thông báo nội dung này. Kết quả đã công bố của hồ sơ không thay đổi.</p><div className={css.dialogActions}><button onClick={()=>setConfirm(false)} disabled={busy}>Kiểm tra lại</button><button className={css.primary} disabled={busy||!canAdjust} onClick={()=>void submit()}>{busy?'Đang gửi…':request?'Xác nhận cập nhật':'Gửi yêu cầu'}</button></div></SigningDialog>}
 </section>;
}
export function EvidenceContext(props:ChildProps){
 const canAdjust=useMghpCan('mghp.record.adjust');
 const {api,client,resource,busy,run,go,changed,staff}=props,ctx=resource.data;
 const [tab,setTab]=useState('papers');
 const [compose,setCompose]=useState(false),[requirement,setRequirement]=useState(''),[reason,setReason]=useState(''),[neededBy,setNeededBy]=useState(''),[round,setRound]=useState(''),[rounds,setRounds]=useState<Row[]>([]),[source,setSource]=useState(false),[roundError,setRoundError]=useState('');
 useEffect(()=>{if(!staff||ctx.roundId||ctx.readOnly)return;const abort=new AbortController();void api.read('/dot-xet?'+new URLSearchParams({semesterId:ctx.semesterId,page:'0',size:'100'}),abort.signal).then(r=>{if(!abort.signal.aborted)setRounds((r.data.items??[]).filter((v:Row)=>v.status!=='completed'&&!v.reviewClosedAt).map((v:Row)=>({...v,semesterName:ctx.semester.name,academicYear:ctx.semester.academicYear})));}).catch(()=>{if(!abort.signal.aborted)setRoundError('Chưa tải được các đợt xét. Đọc lại dữ liệu trước khi gắn nguồn.');});return()=>abort.abort();},[api,ctx.id,ctx.roundId,staff]);
 async function add(e:FormEvent){e.preventDefault();await run(async()=>{const req=ctx.requirements.find((r:Row)=>r.id===requirement);if(!req)throw new Error('Chọn loại giấy trước khi lưu.');const result=await api.write('/ngu-canh-minh-chung/'+ctx.id+'/nghia-vu',{requirementId:requirement,subjectKey:req.subject??'theo_yeu_cau_chinh_sach',reason:reason.trim(),neededBy:neededBy||null},resource.tag);changed(result);setRequirement('');setReason('');},'Đã thêm giấy vào danh sách. Chưa gửi yêu cầu cho sinh viên.');}
 if(compose)return <EvidenceCompose context={resource} props={props} onClose={()=>setCompose(false)}/>;
 return <>
  <section className={css.card}><div className={css.head}><div><h2>{ctx.student.name}</h2><p>{ctx.student.code} · {ctx.policy.name}</p><p className={css.muted}>{ctx.semester.academicYear} · {ctx.semester.name}</p></div><a href={(staff?'/mghp/tiep-nhan-ho-so':'/mghp/ho-so')+'?ho-so='+ctx.application.id}>Xem hồ sơ gốc</a></div>
   {ctx.continuation&&<p className={css.notice}>Đang xét tiếp từ <strong>{ctx.continuation.sourceRoundName}</strong> tại <strong>{ctx.continuation.targetRoundName}</strong>. Hồ sơ và kết quả đợt cũ được giữ nguyên.</p>}
   {ctx.readOnly&&<p className={css.readOnly}>{ctx.superseded?'Vòng này đã có vòng xử lý tiếp theo. Chỉ xem lại lịch sử.':'Đã nằm trong nguồn chốt của đợt xét. Chỉ được xem lại.'}</p>}
  </section>
  <EvidenceTabs id="evidence-context" label="Các mục của hồ sơ" value={tab} change={setTab} disabled={busy} items={[{id:'papers',label:'Giấy cần bổ sung'},{id:'requests',label:'Yêu cầu đã gửi'},...(staff?[{id:'round',label:'Đợt xét liên quan'}]:[]),{id:'history',label:'Lịch sử'}]}/>
  <EvidencePanel id="evidence-context" name="papers" active={tab}><section className={css.card}>
   <div className={css.scroll}><table className={css.table}><thead><tr><th>Loại giấy</th><th>Lý do</th><th>Tình trạng</th><th>Thao tác</th></tr></thead><tbody>{ctx.duties.map((d:Row)=><tr key={d.id}><td><strong>{d.typeName}</strong></td><td>{d.reason}</td><td><Badge state={d.status}/></td><td><button onClick={()=>go('duty',d.id)}>Kiểm tra giấy</button></td></tr>)}</tbody></table></div>
   {!ctx.duties.length&&<p className={css.empty}>Chưa có giấy cần bổ sung. Thêm giấy bên dưới để bắt đầu.</p>}
   {staff&&canAdjust&&!ctx.readOnly&&ctx.duties.some((d:Row)=>d.status!=='satisfied')&&<div className={css.actions}><button className={css.primary} onClick={()=>setCompose(true)} disabled={busy}>Soạn yêu cầu bổ sung</button></div>}
  </section>
  {staff&&canAdjust&&!ctx.readOnly&&<section className={css.card}><h2>Thêm giấy cần bổ sung</h2><form onSubmit={add} className={css.stack}><fieldset disabled={busy}><div className={css.grid}><label>Loại giấy<select required value={requirement} onChange={e=>setRequirement(e.target.value)}><option value="">Chọn giấy theo chính sách</option>{ctx.requirements.filter((r:Row)=>!ctx.duties.some((d:Row)=>d.requirementId===r.id)).map((r:Row)=><option key={r.id} value={r.id}>{r.name}</option>)}</select></label><label>Lý do cần cập nhật<input required maxLength={4000} value={reason} onChange={e=>setReason(e.target.value)}/></label><label>Ngày cần kiểm tra lại (không bắt buộc)<input type="date" value={neededBy} onChange={e=>setNeededBy(e.target.value)}/></label></div></fieldset><div><button disabled={busy||!requirement}>Thêm vào danh sách</button></div></form></section>}
  </EvidencePanel><EvidencePanel id="evidence-context" name="requests" active={tab}>
  <section className={css.card}>{ctx.requests.length?ctx.requests.map((r:Row)=><div key={r.id} className={css.selection}><div className={css.bar}><strong>{r.reason}</strong><Badge state={r.status}/><button onClick={()=>go('request',r.id)}>Mở yêu cầu</button></div><small className={css.muted}>Hạn nộp: {dateTime(r.deadline)}</small></div>):<p className={css.muted}>Chưa gửi yêu cầu cho sinh viên.</p>}</section>
  </EvidencePanel>{staff&&<EvidencePanel id="evidence-context" name="round" active={tab}><section className={css.card}>{!ctx.roundId&&!ctx.readOnly&&canAdjust?<><p className={css.muted}>Chọn đợt xét sử dụng giấy cập nhật. Đợt đã chốt không thể thay đổi.</p>{roundError&&<p role="alert">{roundError}</p>}<RoundFilterBar syncSelection={false} client={client} items={rounds as any} value={{roundId:round,semesterId:ctx.semesterId,academicYear:ctx.semester.academicYear??''}} onChange={v=>setRound(v.roundId)} requireRound disabled={busy}/><button disabled={!round||busy} onClick={()=>void run(async()=>{changed(await api.write('/ngu-canh-minh-chung/'+ctx.id+'/dot-xet',{roundId:round,reason:'Chuyên viên xác định đợt sử dụng nguồn'},resource.tag,'PUT'));},'Đã gắn giấy với đợt xét. Nội dung yêu cầu đã gửi được giữ nguyên.')}>Gắn giấy với đợt xét</button></>:<><p>Đã gắn nguồn với đợt xét. <a href={'/mghp/dot-xet?archiveRound='+ctx.roundId}>Xem đúng đợt</a></p><button onClick={()=>setSource(s=>!s)}>{source?'Ẩn căn cứ xét quyền hưởng':'Xem căn cứ xét quyền hưởng'}</button>{source&&<EvidenceSourceEditor {...props}/>}</>}</section></EvidencePanel>}
  <EvidencePanel id="evidence-context" name="history" active={tab}><section className={css.card}><History rows={ctx.history}/></section></EvidencePanel>
 </>;
}
export function EvidenceDuty(props:ChildProps){
 const canAdjust=useMghpCan('mghp.record.adjust');
 const {api,client,resource,busy,run,go,changed,staff}=props,duty=resource.data,ctx=duty.context;
 const [tab,setTab]=useState('paper');
 const [paper,setPaper]=useState(duty.availableDocuments?.[0]?.id??''),[verify,setVerify]=useState(false),[metadata,setMetadata]=useState<Row>({expiryKind:'unknown'}),[reason,setReason]=useState(''),[note,setNote]=useState('');
 const document=duty.availableDocuments?.find((d:Row)=>d.id===paper);const checks=latestChecks(document?.checks??[]);
 const rule=duty.ruleSnapshot?.configuration??{};
 async function adopt(){await run(async()=>{const result=await api.write('/minh-chung/nghia-vu/'+duty.id+'/xac-nhan-giay-cu',{documentId:paper,reason:reason.trim(),expiryKind:metadata.expiryKind,issuedOn:metadata.issuedOn||null,expiresOn:metadata.expiryKind==='dated'?metadata.expiresOn||null:null,proofFrom:metadata.proofFrom||null,proofUntil:metadata.proofUntil||null,checkIds:Object.values(checks).map((v:any)=>v.id)},resource.tag);changed(result);setVerify(false);},'Đã xác nhận giấy có sẵn cho học kỳ này, không tạo phản hồi sinh viên hay sửa công bố cũ.');}
 return <><section className={css.card}><div className={css.head}><div><h2>{duty.typeName}</h2><p>{ctx.student.name} · {ctx.student.code} · {ctx.semester.name}</p></div><Badge state={duty.status}/></div><p>{duty.reason}</p><div className={css.actions}><button onClick={()=>go('context',ctx.id)}>Về danh sách giấy của hồ sơ</button><a href={(staff?'/mghp/tiep-nhan-ho-so':'/mghp/ho-so')+'?ho-so='+ctx.application.id}>Xem hồ sơ gốc</a>{ctx.activeRequest&&<button onClick={()=>go('request',ctx.activeRequest.id)}>Mở yêu cầu đang xử lý</button>}</div></section>
  <EvidenceTabs id="evidence-paper" label="Các mục của giấy" value={tab} change={setTab} disabled={busy} items={[{id:'paper',label:'Kiểm tra giấy'},{id:'results',label:'Kết quả xác minh'},...(staff?[{id:'notes',label:'Ghi chú'}]:[]),{id:'history',label:'Lịch sử'}]}/>
  <EvidencePanel id="evidence-paper" name="paper" active={tab}><div className={css.split}><section className={css.card}>
   {duty.availableDocuments?.length?<><label>Bản giấy đang xem<select value={paper} onChange={e=>{setPaper(e.target.value);setVerify(false);}}>{duty.availableDocuments.map((p:Row)=><option key={p.id} value={p.id}>{p.name} · Bản nộp {p.revision} · {dateTime(p.submittedAt)}</option>)}</select></label>{document&&<PdfViewer key={document.fileId} client={client} fileId={document.fileId} title={document.name??duty.typeName}/>}</>:<p className={css.empty}>Chưa có bản giấy phù hợp. Yêu cầu sinh viên cập nhật qua công việc của hồ sơ.</p>}
  </section><aside className={css.rail}>
   <section className={css.card}><h2>Yêu cầu đối với giấy</h2>{Object.entries(ruleLabels).filter(([key])=>rule[key]===true).map(([key,label])=><p key={key}>✓ {label}</p>)}{!Object.keys(rule).length&&<p className={css.muted}>Theo chính sách của hồ sơ.</p>}<p>{duty.ruleSnapshot?.hardCopy?'Cần đối chiếu bản cứng':'Không bắt buộc đối chiếu bản cứng'}</p></section>
   {staff&&canAdjust&&duty.status==='needed'&&!ctx.readOnly&&<section className={css.card}><h2>Xác nhận giấy hiện có</h2><p className={css.muted}>Kiểm tra giấy và thời gian áp dụng trước khi xác nhận.</p><button disabled={!document||busy} onClick={()=>{setVerify(v=>!v);setMetadata({expiryKind:'unknown',issuedOn:document?.issuedOn,expiresOn:document?.expiresOn});}}>Kiểm tra để xác nhận</button>
    {verify&&<div className={css.stack}><div>{Object.entries(checkLabels).filter(([kind])=>kind!=='hard_copy'||duty.ruleSnapshot?.hardCopy).map(([kind,label])=><p key={kind}>{['pass','received'].includes(checks[kind]?.result)?'✓':'○'} {label}</p>)}</div><MetadataForm value={metadata} change={setMetadata} semester={ctx.semester} disabled={busy}/><label>Ghi chú xác minh (không bắt buộc)<textarea value={reason} onChange={e=>setReason(e.target.value)} maxLength={4000}/></label><button className={css.primary} disabled={busy} onClick={()=>void adopt()}>Xác nhận dùng giấy cho học kỳ này</button><p className={css.muted}>Nếu giấy không đủ điều kiện sử dụng, yêu cầu sinh viên bổ sung.</p></div>}
   </section>}
  </aside></div></EvidencePanel>
  <EvidencePanel id="evidence-paper" name="results" active={tab}>   <section className={css.card}>{duty.confirmations.length?duty.confirmations.map((v:Row)=><div key={v.id} className={css.selection}><Badge state={v.result}/><dl className={css.meta}><div><dt>Ngày xác minh</dt><dd>{dateTime(v.confirmedAt)}</dd></div><div><dt>Hạn giấy thực tế</dt><dd>{v.expiryKind==='none'?'Không có ngày hết hạn':v.expiryKind==='unknown'?'Chưa xác minh':day(v.expiresOn)}</dd></div><div><dt>Thời gian giấy chứng minh điều kiện</dt><dd>{day(v.proofFrom)} – {day(v.proofUntil)}</dd></div></dl><p className={css.muted}>{v.id===duty.confirmationId?'Đã được xác nhận sử dụng cho học kỳ đang xem.':'Giữ trong lịch sử. Không tự áp dụng cho học kỳ đang xem.'}</p>
    {staff&&canAdjust&&duty.status==='needed'&&!ctx.readOnly&&v.result==='satisfied'&&<button disabled={busy} onClick={()=>void run(async()=>{changed(await api.write('/minh-chung/nghia-vu/'+duty.id+'/tai-su-dung',{confirmationId:v.id,reason:'Đã rà soát thời gian, quy tắc và căn cứ của học kỳ này'},resource.tag,'PUT'));},'Đã sử dụng căn cứ đã xác minh cho học kỳ này.')}>Dùng căn cứ này sau khi rà soát</button>}
   </div>):<p className={css.muted}>Chưa có kết quả xác minh.</p>}</section>
  </EvidencePanel>
  {staff&&<EvidencePanel id="evidence-paper" name="notes" active={tab}>   {staff&&canAdjust&&!ctx.readOnly&&<section className={css.card}><label>Ghi chú xử lý<textarea value={note} onChange={e=>setNote(e.target.value)} maxLength={4000}/></label><button disabled={busy||!note.trim()} onClick={()=>void run(async()=>{changed(await api.write('/minh-chung/nghia-vu/'+duty.id+'/ghi-chu',{reason:note.trim()},resource.tag,'PUT'));setNote('');},'Đã lưu ghi chú. Kết quả kiểm tra giấy được giữ nguyên.')}>Lưu ghi chú</button></section>}
  {ctx.readOnly&&<section className={css.card}><h2>Ghi chú đã lưu</h2><p>Hồ sơ đã khóa chỉnh sửa. Xem ghi chú trước đây trong lịch sử xử lý giấy.</p><button onClick={()=>setTab('history')}>Xem lịch sử</button></section>}
  </EvidencePanel>}
  <EvidencePanel id="evidence-paper" name="history" active={tab}><section className={css.card}><History rows={ctx.history}/></section></EvidencePanel>
 </>;
}
