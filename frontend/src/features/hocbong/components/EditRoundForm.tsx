import {useEffect,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {HocBongButton as Button} from './HocBongButton';
import {readRoundContext,updateRound} from '../api/rounds';
import type {RoundView,RoundContext,ScopeSelection,ScopeCatalogSnapshot,ConfigurationSelection} from '../types/round';
import type {RuleV2} from '../types/rule';
import {ScopePicker,ScopeSummary,scopeReady} from './ScopePicker';
import {AppliedConfiguration,RuleConfiguration,configurationReady,emptyConfiguration} from './RuleConfiguration';
import styles from './CreateRoundForm.module.css';
type Props={client:AuthClient;initial:RoundContext;onCancel:()=>void;onSaved:(view:RoundView,recovered:boolean)=>Promise<void>;onForbidden:()=>void};
const modern=(context:RoundContext)=>context.scope?.formatVersion===3&&context.round.inputRevision>0;
const selectionOf=(context:RoundContext):ScopeSelection|null=>context.scope?.formatVersion===3?context.scope.mode==='all'?{mode:'all'}:{mode:'groups',groups:context.scope.groups.map(g=>({nationalMajorId:g.nationalMajorId,programId:g.programId}))}:null;
const configurationOf=(context:RoundContext):ConfigurationSelection=>modern(context)?{ruleVersionId:context.round.ruleVersionId,applyGraduationEligibility:context.round.applyGraduationEligibility,programTypeFilter:context.round.programTypeFilter}:emptyConfiguration();
export function EditRoundForm({client,initial,onCancel,onSaved,onForbidden}:Props){
 const [base,setBase]=useState(initial),[selection,setSelection]=useState<ScopeSelection|null>(selectionOf(initial));
 const [configuration,setConfiguration]=useState(configurationOf(initial)),[rule,setRule]=useState<RuleV2|null>(null),[armed,setArmed]=useState(modern(initial));
 const [catalog,setCatalog]=useState<ScopeCatalogSnapshot|null>(null),[refresh,setRefresh]=useState(0);
 const [phase,setPhase]=useState<'editing'|'conflict'|'unknown'|'saved'>('editing'),[locked,setLocked]=useState(initial.round.status!=='draft');
 const [error,setError]=useState(''),[busy,setBusy]=useState(false),[stale,setStale]=useState(false),[latest,setLatest]=useState<RoundContext|null>(null),[saved,setSaved]=useState<RoundView|null>(null);
 const pending=useRef(false),alive=useRef(true),abort=useRef<AbortController|null>(null),heading=useRef<HTMLHeadingElement>(null);
 useEffect(()=>{alive.current=true;heading.current?.focus();return()=>{alive.current=false;abort.current?.abort();};},[]);
 function begin(){if(pending.current)return false;pending.current=true;setBusy(true);setError('');return true;}
 function end(){pending.current=false;if(alive.current)setBusy(false);}
 function denied(e:unknown){if(e instanceof ApiError&&e.status===403){onForbidden();return true;}return false;}
 async function submit(e:FormEvent){
  e.preventDefault();if(phase!=='editing'||locked||!armed||stale||!catalog||!selection||!scopeReady(catalog,selection)||!configurationReady(configuration,rule)||!begin())return;
  let written:RoundView|null=null;
  try{
   written=await updateRound(client,base.round.id,{catalogRevision:catalog.catalogRevision,scope:selection,...configuration},base.etag);
   if(!alive.current)return;setSaved(written);setPhase('saved');await onSaved(written,false);
  }catch(e){
   if(!alive.current||denied(e))return;
   if(written){setError('Phạm vi và cấu hình đã lưu. Hãy tải lại kết quả để tải đầy đủ dữ liệu; không cần gửi lại lệnh lưu.');return;}
   if(e instanceof ApiError&&e.status<500){
    if(['VERSION_CONFLICT','PRECONDITION_REQUIRED'].includes(e.code)){setPhase('conflict');setLatest(null);setError('Đợt đã thay đổi. Lựa chọn của bạn được giữ; hãy tải bản mới để đối chiếu trước khi lưu.');}
    else if(e.code==='ROUND_NOT_EDITABLE'){setLocked(true);setPhase('conflict');setError('Đợt không còn cho phép sửa đầu vào. Hãy tải bản mới để kiểm tra trạng thái.');}
    else if(e.code==='ROUND_INPUT_IN_PROGRESS'){setPhase('conflict');setLatest(null);setError('Đợt đang chạy xét. Chờ chạy xong rồi tải bản mới để đối chiếu trước khi lưu.');}
    else if(['SCOPE_SOURCE_CHANGED','SCOPE_GROUP_UNAVAILABLE','SCOPE_EMPTY'].includes(e.code)){setStale(true);setError('Danh mục nhóm đã thay đổi. Lựa chọn vẫn được giữ; hãy tải lại danh mục và đối chiếu trước khi lưu.');}
    else if(e.code==='RULE_OPTIONS_INVALID')setError('Phiên quy tắc không có điều kiện tương ứng. Hãy chọn Không áp dụng điều kiện tốt nghiệp hoặc Không lọc cho điều kiện đã bị bỏ.');
    else setError(errorMessage(e));
   }else{setPhase('unknown');setLatest(null);setError('Chưa xác nhận được kết quả lưu. Tải bản mới để đối chiếu; hệ thống không tự gửi lại lệnh lưu.');}
  }finally{end();}
 }
 async function readLatest(){
  if(!begin())return;const controller=new AbortController();abort.current=controller;
  try{const value=await readRoundContext(client,base.round.id,controller.signal);if(alive.current&&!controller.signal.aborted)setLatest(value);}
  catch(e){if(alive.current&&!controller.signal.aborted&&!denied(e))setError(errorMessage(e));}finally{end();}
 }
 function adopt(replace:boolean){
  if(!latest||locked||latest.round.status!=='draft')return;
  setBase(latest);if(replace){setSelection(selectionOf(latest));setConfiguration(configurationOf(latest));}
  setLatest(null);setPhase('editing');setCatalog(null);setRefresh(v=>v+1);setError('');setStale(false);
 }
 async function confirm(view:RoundView){if(!begin())return;try{await onSaved(view,true);}catch(e){if(alive.current&&!denied(e))setError(errorMessage(e));}finally{end();}}
 return <section className={styles.formArea} aria-labelledby="edit-round-title">
  <h2 id="edit-round-title" ref={heading} tabIndex={-1}>Sửa phạm vi và cấu hình</h2>
  <dl className={styles.readOnly}><div><dt>Đợt xét</dt><dd>{base.round.name}</dd></div></dl>
  <p>Đổi phạm vi hoặc cấu hình khi đợt còn cho phép sửa, trước khi chốt kết quả. Hệ thống giữ lịch sử và kiểm lại lựa chọn khi lưu.</p>
  {!modern(base)&&<ScopeSummary scope={base.scope}/>}
  {!armed&&<><p>Đây là đợt cũ. Chọn lại phạm vi Ngành/CTĐT và đầy đủ cấu hình; dữ liệu cũ không tự chuyển đổi.</p><Button icon="check" disabled={locked} onClick={()=>setArmed(true)}>Chọn lại phạm vi và cấu hình</Button></>}
  <form aria-label="Sửa phạm vi và cấu hình đợt xét KKHT" onSubmit={submit} className={styles.form}>
   {armed&&<><ScopePicker client={client} sourceId={base.round.sourceSemesterId} value={selection} onChange={setSelection} onCatalog={data=>{setCatalog(data);if(data)setStale(false);}} onForbidden={onForbidden} refresh={refresh} disabled={busy||locked||phase!=='editing'}/>
   <RuleConfiguration client={client} value={configuration} onChange={setConfiguration} onRule={setRule} onForbidden={onForbidden} refresh={refresh} disabled={busy||locked||phase!=='editing'}/></>}
   {error&&<Alert>{error}</Alert>}
   {(phase==='conflict'||phase==='unknown')&&<div className={styles.recovery}>
    <Button icon="reload" disabled={busy} onClick={()=>void readLatest()}>Tải bản mới để đối chiếu</Button>
    {latest&&<><ScopeSummary scope={latest.scope}/><AppliedConfiguration client={client} round={latest.round} onForbidden={onForbidden}/><p>Lựa chọn của bạn: {selection?.mode==='all'?'Toàn bộ CTĐT':`${selection?.groups.length??0} CTĐT`}; tốt nghiệp {configuration.applyGraduationEligibility===null?'chưa chọn':configuration.applyGraduationEligibility?'Áp dụng':'Không áp dụng'}; loại CTĐT {configuration.programTypeFilter??'chưa chọn'}.</p>
     <Button variant="secondary" disabled={busy} onClick={()=>void confirm(latest)}>Mở bản đang lưu</Button>
     {latest.round.status==='draft'&&!locked&&<>
      <Button icon="check" disabled={busy} onClick={()=>adopt(false)}>Giữ lựa chọn và dùng bản mới</Button>
      <Button icon="check" variant="secondary" disabled={busy} onClick={()=>adopt(true)}>Dùng phạm vi và cấu hình đang lưu</Button>
     </>}
    </>}
   </div>}
   <div className={styles.actions}>
    {phase==='editing'&&armed&&<Button icon="save" type="submit" disabled={busy||locked||stale||!scopeReady(catalog,selection)||!configurationReady(configuration,rule)}>Lưu phạm vi và cấu hình</Button>}
    {phase==='saved'&&saved&&<Button icon="reload" disabled={busy} onClick={()=>void confirm(saved)}>Tải lại kết quả</Button>}
    <Button icon="back" variant="secondary" disabled={busy} onClick={onCancel}>Quay lại chi tiết</Button>
   </div>
  </form>
 </section>;
}
