import {useMghpCan} from '../api/MghpPermissions';
import {useEffect,useState} from 'react';
import {evaluationContent,resultLabels} from '../review/model.mjs';
import {SigningDialog} from '../signing/SigningDialog';
import {TrainingSourcePanel} from '../source/TrainingSourcePanel';
import {day} from './EvidenceShared';
import type {ChildProps,Resource,Row} from './types';
import css from './Evidence.module.css';
/** Uses the existing P08 commands. This is an explicit assessment after paper verification, not an automatic award. */
export function EvidenceSourceEditor({api,resource,busy,run,changed}:ChildProps){
 const ctx=resource.data;const [record,setRecord]=useState<Resource|null>(null),[loading,setLoading]=useState(false),[confirm,setConfirm]=useState(false),[loadError,setLoadError]=useState('');
 const [form,setForm]=useState<Row>(()=>({...evaluationContent({}),applicationId:ctx.application.id,submissionId:ctx.sourceSubmissionId,benefitId:null,updateSubmissionId:null,processId:ctx.application.studyProcessId,semesterId:ctx.semesterId,policyVersionId:ctx.policyVersionId,scopeCode:ctx.scopeCode,
  criteria:(ctx.policy.criteria??[]).map((c:Row)=>({criterionId:c.id,result:'chua_xet',reasonCode:null,note:null})),
  evidence:(ctx.verifiedEvidence??[]).map((d:Row)=>({documentId:d.documentId,criterionId:null,confirmationId:d.confirmationId,from:d.proofFrom,to:d.proofUntil,result:'dat',reason:null})),
  eligiblePeriods:[{from:'',to:'',evidence:''}],result:null,reason:null,timeEvidence:null}));
 useEffect(()=>{const id=ctx.evaluations?.[0]?.id;if(!id)return;const abort=new AbortController();setLoading(true);void api.read('/danh-gia/'+id,abort.signal).then(r=>{if(!abort.signal.aborted){setRecord(r);setForm(r.data);}}).catch(()=>{if(!abort.signal.aborted)setLoadError('Chưa đọc được đánh giá đã lưu. Đọc lại dữ liệu trước khi chỉnh sửa.');}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();},[api,ctx.id]);
 const canReview=useMghpCan('mghp.record.review');
 const frozen=!canReview||ctx.readOnly||record?.data.status==='confirmed';
 const pending=ctx.duties.some((d:Row)=>!['satisfied','unsatisfied'].includes(d.status))||ctx.requests.some((r:Row)=>['open','responded','expired'].includes(r.status));
 function body(){return {...evaluationContent(form),evidenceContextId:ctx.id,eligiblePeriods:form.result==='dat'?form.eligiblePeriods.map((p:Row)=>({...p,evidence:form.timeEvidence?.trim()??''})):[],reason:form.result==='khong_dat'?form.reason?.trim()??'':null};}
 const dirty=!!record&&JSON.stringify(evaluationContent(form))!==JSON.stringify(evaluationContent(record.data));
 async function save(){await run(async()=>{const value=body();const result=record?await api.write('/danh-gia/'+record.data.id,value,record.tag,'PUT'):await api.write('/danh-gia',value);const fresh=await api.read('/danh-gia/'+result.data.id);setRecord(fresh);setForm(fresh.data);changed(await api.read('/ngu-canh-minh-chung/'+ctx.id));},'Đã lưu bản đánh giá. Chưa chốt nguồn hoặc công bố.');}
 async function finalize(){if(!record||dirty)return;await run(async()=>{const result=await api.write('/danh-gia/'+record.data.id+'/xac-nhan',{reason:record.data.result==='khong_dat'?record.data.reason:null},record.tag);setRecord(result);setForm(result.data);setConfirm(false);changed(await api.read('/ngu-canh-minh-chung/'+ctx.id));},'Đã xác nhận đánh giá. Tiếp tục chốt nguồn tại đúng đợt xét khi đã xử lý đủ mọi hồ sơ.');}
 return <div className={css.stack}>
  {loadError?<p role="alert" className={css.notice+' '+css.warning}>{loadError}</p>:loading?<p role="status">Đang mở đánh giá hiện có…</p>:<><h3>Đánh giá quyền hưởng · {ctx.semester.name}</h3>
   {pending&&<p className={css.notice+' '+css.warning}>Còn giấy hoặc yêu cầu chưa xử lý xong. Hoàn tất trước khi xác nhận.</p>}
   <TrainingSourcePanel source={form.trainingSource} resolution={form.trainingResolution} disabled={busy||frozen} onChange={frozen?undefined:value=>setForm(f=>({...f,trainingResolution:value}))}/>
   {!form.trainingSource&&!ctx.application.studyProcessId&&<p>Lưu bản đánh giá để đọc dữ liệu Đào tạo cho học kỳ này; chưa xác nhận kết quả.</p>}
   <fieldset disabled={busy||frozen}><label>Kết quả rà soát<select value={form.result??''} onChange={e=>setForm(f=>({...f,result:e.target.value}))}><option value="">Chọn kết quả</option><option value="dat">Đủ điều kiện xét hưởng</option><option value="khong_dat">Chưa đủ điều kiện</option></select></label>
    {ctx.policy.criteria?.length>0&&<details open><summary>Kết quả điều kiện áp dụng cho kỳ này</summary>{ctx.policy.criteria.map((c:Row,index:number)=>
     <div className={css.selection} key={c.id}><strong>{c.name}</strong>
      <label>Kết quả {index+1}<select value={form.criteria.find((r:Row)=>r.criterionId===c.id)?.result??'chua_xet'} onChange={e=>setForm(f=>({...f,criteria:f.criteria.map((r:Row)=>r.criterionId===c.id?{...r,result:e.target.value}:r)}))}>{Object.entries(resultLabels).map(([value,label])=><option value={value} key={value}>{label}</option>)}</select></label>
      {form.criteria.find((r:Row)=>r.criterionId===c.id)?.result!=='dat'&&<label>Căn cứ cho kết quả này<input value={form.criteria.find((r:Row)=>r.criterionId===c.id)?.note??''} onChange={e=>setForm(f=>({...f,criteria:f.criteria.map((r:Row)=>r.criterionId===c.id?{...r,note:e.target.value||null}:r)}))}/></label>}
     </div>)}</details>}
    <h3>Giấy đã xác minh dùng làm căn cứ</h3>{ctx.verifiedEvidence.length?ctx.verifiedEvidence.map((p:Row)=><p key={p.confirmationId}>✓ {p.name} · {day(p.proofFrom)} – {day(p.proofUntil)}</p>):<p>Chưa có giấy đã xác minh cho học kỳ này.</p>}
    {form.result==='dat'&&<><label>Căn cứ xác định thời gian hưởng<textarea value={form.timeEvidence??''} onChange={e=>setForm(f=>({...f,timeEvidence:e.target.value||null}))}/></label><div className={css.actions}><button type="button" onClick={()=>setForm(f=>({...f,eligiblePeriods:[{from:ctx.semester.starts,to:ctx.semester.ends,evidence:''}]}))}>Dùng khoảng ngày học kỳ sau khi rà soát</button><button type="button" onClick={()=>setForm(f=>({...f,eligiblePeriods:[...f.eligiblePeriods,{from:'',to:'',evidence:''}]}))}>Thêm khoảng thời gian</button></div>
     {form.eligiblePeriods.map((p:Row,index:number)=><div className={css.grid} key={index}><label>Hưởng từ ngày<input type="date" value={p.from??''} onChange={e=>setForm(f=>({...f,eligiblePeriods:f.eligiblePeriods.map((v:Row,i:number)=>i===index?{...v,from:e.target.value}:v)}))}/></label><label>Đến ngày<input type="date" value={p.to??''} onChange={e=>setForm(f=>({...f,eligiblePeriods:f.eligiblePeriods.map((v:Row,i:number)=>i===index?{...v,to:e.target.value}:v)}))}/></label><button type="button" onClick={()=>setForm(f=>({...f,eligiblePeriods:f.eligiblePeriods.filter((_:Row,i:number)=>i!==index)}))}>Bỏ khoảng này</button></div>)}</>}
    {form.result==='khong_dat'&&<label>Lý do chưa đủ điều kiện<textarea value={form.reason??''} onChange={e=>setForm(f=>({...f,reason:e.target.value||null}))}/></label>}
    <details><summary>Căn cứ tuổi nếu chính sách yêu cầu</summary><div className={css.meta}><label>Ngày sinh đã xác minh<input type="date" value={form.birthDateUsed??''} onChange={e=>setForm(f=>({...f,birthDateUsed:e.target.value||null}))}/></label><label>Ngày tham chiếu tuổi<input type="date" value={form.ageReferenceDate??''} onChange={e=>setForm(f=>({...f,ageReferenceDate:e.target.value||null}))}/></label></div></details>
   </fieldset>
   {dirty&&<p className={css.muted}>Có chỉnh sửa chưa lưu. Lưu đánh giá trước khi xác nhận.</p>}
   {!frozen?<div className={css.actions}><button disabled={busy||!form.result||pending} onClick={()=>void save()}>Lưu đánh giá</button>{record&&<button className={css.primary} disabled={busy||pending||dirty} onClick={()=>setConfirm(true)}>Xác nhận đánh giá đã lưu</button>}</div>:<p className={css.readOnly}>{ctx.readOnly?'Nguồn đã được niêm phong trong đợt xét.':'Đánh giá đã xác nhận; chưa phải kết quả công bố.'}</p>}
   {confirm&&<SigningDialog title="Xác nhận kết quả đánh giá đã lưu" busy={busy} onClose={()=>setConfirm(false)}><p>Xác nhận đánh giá của <strong>{ctx.student.name}</strong> cho {ctx.semester.name}.</p><p>Kết quả đã lưu: <strong>{(resultLabels as Record<string,string>)[record?.data.result]}</strong>.</p><div className={css.dialogActions}><button disabled={busy} onClick={()=>setConfirm(false)}>Kiểm tra lại</button><button disabled={busy||frozen} className={css.primary} onClick={()=>void finalize()}>Xác nhận đánh giá</button></div></SigningDialog>}
  </>}
 </div>;
}
