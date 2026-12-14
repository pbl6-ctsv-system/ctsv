import {useEffect,useId,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongButton as Button} from '../components/HocBongButton';
import type {RuleCommand,RuleV2,RuleView} from '../types/rule';
import {createRule,updateRule,readRuleView,loadRules,matchesRuleCommand} from '../api/rules';
import {RuleSummary} from '../components/RuleConfiguration';
import {bootstrapRule,conditionLabels,commandFromDraft,draftFromRule,RuleFormError} from './form';
import styles from './QuyTacPage.module.css';

export type RuleFormMode='bootstrap'|'inherit'|'edit';
type Props={canWrite:boolean;client:AuthClient;mode:RuleFormMode;initial:RuleView|null;onCancel:()=>void;onSaved:(view:RuleView)=>Promise<void>;onForbidden:()=>void};
export function QuyTacForm({canWrite,client,mode,initial,onCancel,onSaved,onForbidden}:Props){
 const original=initial?.rule.formatVersion===2?initial.rule:null;
 const base=useRef<RuleCommand>(original??bootstrapRule()).current;
 const [draft,setDraft]=useState(()=>draftFromRule(base)),[tag,setTag]=useState(initial?.etag??'');
 const [phase,setPhase]=useState<'editing'|'conflict'|'unknown'|'saved'>('editing');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[field,setField]=useState('');
 const [latest,setLatest]=useState<RuleView|null>(null),[candidates,setCandidates]=useState<RuleV2[]|null>(null);
 const written=useRef<RuleView|null>(null),intent=useRef<RuleCommand|null>(null),pending=useRef(false),alive=useRef(true);
 const heading=useRef<HTMLHeadingElement>(null),form=useRef<HTMLFormElement>(null);
 const errorId=useId();
 useEffect(()=>{alive.current=true;heading.current?.focus();return()=>{alive.current=false;};},[]);
 const editing=mode==='edit',bootstrap=mode==='bootstrap',fixed=bootstrap||editing&&base.parentVersionId===null;
 function begin(){if(pending.current)return false;pending.current=true;setBusy(true);setError('');return true;}
 function end(){pending.current=false;if(alive.current)setBusy(false);}
 function denied(e:unknown){if(e instanceof ApiError&&e.status===403){if(e.authzAction==='RELOAD_CAPABILITIES')setError('Quyền thao tác đã thay đổi. Dữ liệu nhập được giữ để đối chiếu.');else onForbidden();return true;}return false;}
 async function submit(e:FormEvent){
  e.preventDefault();if(!canWrite||phase!=='editing'||pending.current)return;
  let command:RuleCommand;
  try{command=commandFromDraft(draft,base,original,mode);}catch(e){
   if(e instanceof RuleFormError){setField(e.field);setError(e.message);requestAnimationFrame(()=>{const input=form.current?.querySelector<HTMLElement>('[aria-invalid="true"]');input?.scrollIntoView({block:'center'});input?.focus({preventScroll:true});});}
   else setError(errorMessage(e));return;
  }
  if(!begin())return;setField('');intent.current=command;
  try{
   const view=editing?await updateRule(client,original!.id,command,tag):await createRule(client,command);
   written.current=view;if(!alive.current)return;setPhase('saved');await onSaved(view);
  }catch(e){
   if(!alive.current||denied(e))return;
   if(written.current){setPhase('saved');setError('Phiên đã được ghi. Tải lại kết quả để cập nhật chi tiết và danh sách; không gửi lại lệnh lưu.');}
   else if(e instanceof ApiError&&e.status<500){
    if(['VERSION_CONFLICT','PRECONDITION_REQUIRED','RULE_VERSION_IN_USE','RULE_HAS_DESCENDANTS'].includes(e.code)){
     setPhase('conflict');setLatest(null);setError('Phiên đã thay đổi hoặc bị khóa. Dữ liệu nhập được giữ; tải bản mới để đối chiếu trước khi tiếp tục.');
    }else{
     const messages:Record<string,string>={RULE_INHERITANCE_INVALID:'Phiên mới chỉ được sửa hoặc bỏ điều kiện có ở phiên cha.',RULE_ROOT_ALREADY_EXISTS:'Bộ quy tắc ban đầu đã được tạo. Đối chiếu danh mục rồi tạo phiên kế thừa.',LEGACY_RULE_REVIEW_REQUIRED:'Quy tắc lịch sử chỉ được đọc, không thể dùng làm phiên cha.'};
     setError(messages[e.code]??(e.code==='VALIDATION_ERROR'?'Dữ liệu chưa hợp lệ. Kiểm tra căn cứ, ngày hiệu lực và các ngưỡng rồi sửa lại.':errorMessage(e)));
     const path=e.fields?.[0]??'',index=path.match(/^conditions\[([0-9]+)\]/)?.[1];
     setField(index===undefined?path:'conditions.'+(draft.conditions[Number(index)]?.type??''));
     if(e.code==='RULE_ROOT_ALREADY_EXISTS'){setPhase('unknown');setCandidates(null);}
    }
   }else{setPhase('unknown');setLatest(null);setCandidates(null);setError('Chưa xác nhận được kết quả ghi. Đối chiếu dữ liệu đang lưu trước khi gửi lệnh mới; hệ thống không tự gửi lại.');}
  }finally{end();}
 }
 async function compare(){
  if(!begin())return;
  try{
   if(editing){const view=await readRuleView(client,original!.id);if(alive.current)setLatest(view);}
   else{const rows=await loadRules(client);if(alive.current)setCandidates(rows.filter(row=>!!intent.current&&matchesRuleCommand(row,intent.current)));}
  }catch(e){if(alive.current&&!denied(e))setError(errorMessage(e));}finally{end();}
 }
 async function confirm(view?:RuleView){
  if(!begin())return;
  try{const value=view??written.current;if(value)await onSaved(value);}catch(e){if(alive.current&&!denied(e))setError(errorMessage(e));}finally{end();}
 }
 const invalid=(path:string)=>field===path;
 const fieldPaths=['decisionNumber','legalBasis','effectiveFrom','effectiveTo',...draft.conditions.map(c=>'conditions.'+c.type),...(['A','B','C'] as const).flatMap(n=>['academicAverageMin','conductScoreMin','tuitionMultiplier'].map(k=>'levels.'+n+'.'+k))];
 const linkedError=!!error&&fieldPaths.includes(field);
 const fieldError=(path:string)=>linkedError&&invalid(path)?<span id={errorId} role="alert" className={styles.fieldError}>{error}</span>:null;
 const described=(path:string)=>linkedError&&invalid(path)?errorId:undefined;
 return <section className={styles.panel} aria-label="Soạn phiên quy tắc">
  <div className={styles.formHeader}><h2 ref={heading} tabIndex={-1}>{editing?'Sửa phiên '+original?.version:bootstrap?'Chuẩn bị bộ quy tắc 1414':'Tạo phiên kế thừa'}</h2><Button icon="back" variant="secondary" disabled={busy} onClick={onCancel}>Quay lại chi tiết</Button></div>
  {original&&<p className={styles.muted}>{editing?'Phiên đang sửa':'Kế thừa'}: {original.decisionNumber} · Phiên {original.version}</p>}
  {bootstrap&&<p>Bộ ban đầu giữ các điều kiện và ngưỡng 1414 đã chốt. Nhập căn cứ và ngày hiệu lực để tạo.</p>}
  {!canWrite&&<p role="status">Quyền cấu hình đã thay đổi. Dữ liệu nhập được giữ để đối chiếu; hiện chưa thể lưu.</p>}
  <form ref={form} onSubmit={submit} noValidate>
   <fieldset disabled={!canWrite||busy||phase!=='editing'} className={styles.fields}>
    <div className={styles.twoColumns}>
     <label>Số quyết định<input aria-label="Số quyết định" name="decisionNumber" value={draft.decisionNumber} readOnly={editing||bootstrap} maxLength={128} aria-invalid={invalid('decisionNumber')} aria-describedby={described('decisionNumber')} onChange={e=>setDraft({...draft,decisionNumber:e.target.value})}/>{fieldError('decisionNumber')}</label>
     <label>Hiệu lực từ<input aria-label="Hiệu lực từ" name="effectiveFrom" type="date" value={draft.effectiveFrom} aria-invalid={invalid('effectiveFrom')} aria-describedby={described('effectiveFrom')} onChange={e=>setDraft({...draft,effectiveFrom:e.target.value})}/>{fieldError('effectiveFrom')}</label>
     <label className={styles.full}>Căn cứ / nội dung quyết định<textarea aria-label="Căn cứ / nội dung quyết định" name="legalBasis" value={draft.legalBasis} maxLength={4000} rows={3} aria-invalid={invalid('legalBasis')} aria-describedby={described('legalBasis')} onChange={e=>setDraft({...draft,legalBasis:e.target.value})}/>{fieldError('legalBasis')}</label>
     <label>Hiệu lực đến (nếu có)<input aria-label="Hiệu lực đến (nếu có)" name="effectiveTo" type="date" value={draft.effectiveTo} aria-invalid={invalid('effectiveTo')} aria-describedby={described('effectiveTo')} onChange={e=>setDraft({...draft,effectiveTo:e.target.value})}/>{fieldError('effectiveTo')}</label>
    </div>
    <fieldset disabled={fixed} className={styles.fields}><legend>Điều kiện kế thừa</legend>
     {!bootstrap&&<p className={styles.muted}>Bỏ chọn để bỏ điều kiện. Chỉ sửa các điều kiện có trong phiên gốc; ngưỡng A/B/C bên dưới vẫn được giữ.</p>}
     {draft.conditions.length===0&&<p>Phiên gốc không còn điều kiện kiểm tra đầu vào để kế thừa.</p>}
     <div className={styles.conditions}>{draft.conditions.map((c,index)=><div key={c.type} className={`${styles.condition} ${'minimum' in base.conditions[index]?styles.thresholdCondition:styles.toggleCondition}`}>
      <label className={styles.check}><input type="checkbox" checked={c.enabled} onChange={e=>setDraft({...draft,conditions:draft.conditions.map((v,i)=>i===index?{...v,enabled:e.target.checked}:v)})}/>{conditionLabels[c.type]}</label>
      {'minimum' in base.conditions[index]&&<div><input aria-label={'Ngưỡng '+conditionLabels[c.type].toLocaleLowerCase('vi')} disabled={!c.enabled} inputMode={c.type==='CONDUCT_SCORE_MIN'?'numeric':'decimal'} value={c.minimum} aria-invalid={invalid('conditions.'+c.type)} aria-describedby={described('conditions.'+c.type)} onChange={e=>setDraft({...draft,conditions:draft.conditions.map((v,i)=>i===index?{...v,minimum:e.target.value}:v)})}/>{fieldError('conditions.'+c.type)}</div>}
     </div>)}</div>
    </fieldset>
    <fieldset disabled={fixed} className={styles.fields}><legend>Ngưỡng học bổng A / B / C</legend>
     <div className={styles.levelGrid}>{(['A','B','C'] as const).map(name=><section key={name} className={styles.level} aria-label={'Ngưỡng mức '+name}><h3>Mức {name}</h3>
      {(['academicAverageMin','conductScoreMin','tuitionMultiplier'] as const).map(key=><label key={key}>{key==='academicAverageMin'?'Điểm HB':key==='conductScoreMin'?'Điểm rèn luyện':'Hệ số học phí'} mức {name}
       <input aria-label={(key==='academicAverageMin'?'Điểm HB':key==='conductScoreMin'?'Điểm rèn luyện':'Hệ số học phí')+' mức '+name} inputMode={key==='conductScoreMin'?'numeric':'decimal'} value={draft.levels[name][key]} aria-invalid={invalid('levels.'+name+'.'+key)} aria-describedby={described('levels.'+name+'.'+key)} onChange={e=>setDraft({...draft,levels:{...draft.levels,[name]:{...draft.levels[name],[key]:e.target.value}}})}/>{fieldError('levels.'+name+'.'+key)}
      </label>)}</section>)}</div>
    </fieldset>
   </fieldset>
   {error&&!linkedError&&<p role="alert" className={styles.error}>{error}</p>}
   {(phase==='conflict'||phase==='unknown')&&<section className={styles.recovery} aria-label="Đối chiếu kết quả">
    <Button icon="reload" variant="secondary" disabled={busy} onClick={()=>void compare()}>{editing?'Tải bản mới để đối chiếu':'Đối chiếu danh mục trước khi tạo lại'}</Button>
    {latest&&<><RuleSummary rule={latest.rule}/>
     <Button variant="secondary" disabled={busy} onClick={()=>void confirm(latest)}>Mở bản đang lưu</Button>
     {latest.rule.formatVersion===2&&latest.rule.editable&&<Button icon="check" disabled={busy} onClick={()=>{setTag(latest.etag);setLatest(null);setPhase('editing');setError('');}}>Giữ dữ liệu nhập và dùng bản mới</Button>}
    </>}
    {candidates!==null&&<>{candidates.length?<><p>Đã có phiên có cùng nội dung. Mở chi tiết để đối chiếu, không tạo thêm khi chưa xác minh.</p>{candidates.map(row=><Button key={row.id} variant="secondary" disabled={busy} onClick={async()=>{if(!begin())return;try{await onSaved(await readRuleView(client,row.id));}catch(e){if(!denied(e))setError(errorMessage(e));}finally{end();}}}>Mở {row.decisionNumber} · Phiên {row.version}</Button>)}</>:<><p>Chưa thấy phiên có cùng nội dung trong danh mục vừa đọc. Kiểm tra dữ liệu trước khi chủ động gửi lệnh mới.</p><Button icon="check" disabled={busy||bootstrap} onClick={()=>{setPhase('editing');setCandidates(null);setError('');}}>Đã đối chiếu, tiếp tục chỉnh sửa</Button></>}</>}
   </section>}
   <div className={styles.actions}>
    {canWrite&&phase==='editing'&&<Button icon={editing?'save':'create'} type="submit" disabled={busy}>{busy?'Đang lưu…':editing?'Lưu thay đổi':bootstrap?'Tạo bộ quy tắc 1414':'Tạo phiên mới'}</Button>}
    {phase==='saved'&&<Button icon="reload" disabled={busy} onClick={()=>void confirm()}>Tải lại kết quả đã lưu</Button>}

   </div>
  </form>
 </section>;
}
