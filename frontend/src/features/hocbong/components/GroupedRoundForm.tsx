import {semesterLabel} from './semester-label.mjs';
import {useEffect,useRef,useState,type FormEvent} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongButton as Button} from './HocBongButton';
import {Alert} from '../../../shared/ui/Alert';
import {createGroupedRound,readGroupedRound,updateGroupedRound} from '../api/grouped-rounds';
import {lookupCreation} from '../api/rounds';
import type {CreateCommand,GroupCatalog,GroupKey,RoundView,Semester} from '../types/grouped-round';
import type {ConfigurationSelection} from '../types/round';
import type {RuleV2} from '../types/rule';
import {GroupScopePicker,GroupSummary,groupSelectionReady} from './GroupScopePicker';
import {AppliedConfiguration,RuleConfiguration,configurationReady,emptyConfiguration} from './RuleConfiguration';
import styles from './CreateRoundForm.module.css';
type Intent={key:string;command:CreateCommand};
export type GroupFormMemory={groups:GroupKey[];configuration:ConfigurationSelection;intent:Intent|null;phase:'editing'|'unknown'|'saved';saved:RoundView|null};
export const newGroupFormMemory=():GroupFormMemory=>({groups:[],configuration:emptyConfiguration(),intent:null,phase:'editing',saved:null});
type Props={canWrite:boolean;client:AuthClient;semester:Semester;initial?:RoundView;memory:GroupFormMemory;onSaved:(view:RoundView)=>Promise<void>;onCancel:()=>void;onForbidden:()=>void};
function choices(view:RoundView){const r=view.round;return{ruleVersionId:r.ruleVersionId,applyGraduationEligibility:r.applyGraduationEligibility,programTypeFilter:r.programTypeFilter};}
export function GroupedRoundForm({canWrite,client,semester,initial,memory,onSaved,onCancel,onForbidden}:Props){
 const [base,setBase]=useState(initial),[groups,setGroups]=useState<GroupKey[]>(initial?.round.inputModel==='GROUPED'?initial.round.scope.groups.map(g=>({groupId:g.groupId,membershipRevision:g.membershipRevision})):memory.groups);
 const [configuration,setConfiguration]=useState<ConfigurationSelection>(initial?choices(initial):memory.configuration),[rule,setRule]=useState<RuleV2|null>(null),[catalog,setCatalog]=useState<GroupCatalog|null>(null);
 const [phase,setPhase]=useState<'editing'|'unknown'|'saved'|'conflict'>(memory.phase),[busy,setBusy]=useState(false),[error,setError]=useState(''),[stale,setStale]=useState(false),[refresh,setRefresh]=useState(0),[latest,setLatest]=useState<RoundView|null>(null);
 const [saved,setSaved]=useState(memory.saved);const intent=useRef(memory.intent),pending=useRef(false),alive=useRef(true),abort=useRef<AbortController|null>(null),heading=useRef<HTMLHeadingElement>(null);
 const [retryAllowed,setRetryAllowed]=useState(false);
 useEffect(()=>{alive.current=true;heading.current?.focus();return()=>{alive.current=false;abort.current?.abort();};},[]);
 function begin(){if(pending.current)return false;pending.current=true;setBusy(true);setError('');return true;}
 function end(){pending.current=false;if(alive.current)setBusy(false);}
 function denied(e:unknown){if(e instanceof ApiError&&e.status===403){if(e.authzAction==='RELOAD_CAPABILITIES')setError('Quyền thao tác đã thay đổi. Dữ liệu nhập được giữ để đối chiếu.');else onForbidden();return true;}return false;}
 const locked=!!base&&base.round.status!=='draft';
 async function send(current:Intent|null){
  if(!canWrite||!begin())return;let written:RoundView|null=null;
  setRetryAllowed(false);
  try{
   if(base){if(!catalog||!configurationReady(configuration,rule))return;written=await updateGroupedRound(client,base.round.id,{catalogRevision:catalog.catalogRevision,scope:{mode:'groups',groups},...configuration},base.etag);}
   else{if(!current)return;written=await createGroupedRound(client,current.command,current.key);}
   memory.phase='saved';memory.saved=written;if(!alive.current)return;setSaved(written);setPhase('saved');await onSaved(written);
  }catch(e){
   if(!alive.current||denied(e))return;
   if(written){setError('Đợt đã lưu. Hãy tải lại kết quả; không gửi thêm lệnh lưu.');return;}
   if(e instanceof ApiError&&e.status<500){
    if(base&&['VERSION_CONFLICT','PRECONDITION_REQUIRED','ROUND_NOT_EDITABLE'].includes(e.code)){setPhase('conflict');setLatest(null);setError('Đợt đã thay đổi. Lựa chọn của bạn được giữ; hãy tải bản mới và đối chiếu trước khi lưu.');}
    else if(e.code==='IDEMPOTENCY_KEY_REUSED'){setPhase('unknown');memory.phase='unknown';setError('Cần kiểm tra kết quả của yêu cầu trước khi thao tác tiếp.');}
    else{setPhase('editing');memory.phase='editing';intent.current=null;memory.intent=null;
     const messages:Record<string,string>={SCOPE_SOURCE_CHANGED:'Danh mục nhóm đã thay đổi. Hãy tải lại danh mục và đối chiếu lựa chọn.',SCOPE_GROUP_UNAVAILABLE:'Có nhóm không còn khả dụng. Hãy tải lại danh mục và chọn lại.',ROUND_SEQUENCE_NOT_READY:'Đợt trước chưa hoàn tất chạy xét. Hãy quay lại danh sách để xử lý đợt đó.',RULE_OPTIONS_INVALID:'Lựa chọn tốt nghiệp hoặc loại CTĐT không phù hợp với phiên quy tắc.',LEGACY_RULE_REVIEW_REQUIRED:'Hãy chọn phiên quy tắc hiện hành.',CONTRACT_UPGRADE_REQUIRED:'Đợt này cần được đối chiếu theo phiên hiện hành. Hãy tải lại chi tiết.'};
     if(['SCOPE_SOURCE_CHANGED','SCOPE_GROUP_UNAVAILABLE','SCOPE_EMPTY'].includes(e.code))setStale(true);setError(messages[e.code]??errorMessage(e));
    }
   }else{setPhase('unknown');memory.phase='unknown';setError('Chưa xác nhận được kết quả lưu. Hãy kiểm tra bản đã lưu; hệ thống không tự gửi lại yêu cầu.');}
  }finally{end();}
 }
 function submit(e:FormEvent){e.preventDefault();if(!canWrite||phase!=='editing'||locked||stale||!catalog||!groupSelectionReady(catalog,groups)||!configurationReady(configuration,rule))return;
  if(base){void send(null);return;}const current={key:crypto.randomUUID(),command:{semesterId:semester.id,catalogRevision:catalog.catalogRevision,scope:{mode:'groups' as const,groups},...configuration}};intent.current=current;memory.intent=current;memory.phase='unknown';void send(current);
 }
 async function readSaved(){if(!begin())return;const controller=new AbortController();abort.current=controller;
  try{let next=saved;
   if(!next){if(base)next=await readGroupedRound(client,base.round.id,controller.signal);else{if(!intent.current)throw new Error('Chưa có yêu cầu để đối chiếu.');const receipt=await lookupCreation(client,intent.current.key,controller.signal);if(!receipt){setRetryAllowed(true);setError('Chưa thấy yêu cầu đã hoàn tất. Có thể yêu cầu đang xử lý; hãy kiểm tra lại hoặc gửi lại cùng yêu cầu.');return;}next=await readGroupedRound(client,receipt.roundId,controller.signal);}}
   if(!alive.current||controller.signal.aborted)return;
   if(base&&!saved){setLatest(next);setPhase('conflict');setError('Đã đọc bản đang lưu. Đối chiếu với lựa chọn của bạn trước khi tiếp tục.');}
   else{memory.saved=next;memory.phase='saved';setSaved(next);setPhase('saved');await onSaved(next);}
  }catch(e){if(alive.current&&!controller.signal.aborted&&!denied(e))setError(errorMessage(e));}finally{end();}
 }
 function adopt(keep:boolean){if(!latest||latest.round.status!=='draft'||latest.round.inputModel==='LEGACY'&&!latest.round.upgradeable)return;setBase(latest);if(!keep){setGroups(latest.round.inputModel==='GROUPED'?latest.round.scope.groups:[]);setConfiguration(choices(latest));}setLatest(null);setPhase('editing');setCatalog(null);setStale(false);setRefresh(n=>n+1);setError('');}
 return <section className={styles.formArea} aria-label={initial?'Sửa đợt xét':'Tạo đợt xét'}><div className={styles.formHeader}><h2 ref={heading} tabIndex={-1}>{initial?'Sửa phạm vi và cấu hình':'Tạo đợt xét'}</h2><Button icon="back" variant="secondary" disabled={busy} onClick={onCancel}>{initial?'Quay lại chi tiết':'Quay lại danh sách'}</Button></div>
  <p>{semesterLabel(semester)}. Lưu đợt chưa lấy dữ liệu sinh viên, điểm hoặc học phí.</p>
  {base?.round.inputModel==='LEGACY'&&<p>Đợt dùng phạm vi cũ. Chọn lại đầy đủ nhóm; hệ thống giữ lịch sử trước khi chuyển sang phạm vi mới.</p>}
  {!canWrite&&<Alert>Quyền thao tác đợt đã thay đổi. Dữ liệu nhập được giữ để đối chiếu; hiện chỉ có thể xem hoặc quay lại.</Alert>}
  <form className={styles.form} aria-label={initial?'Sửa đợt xét KKHT':'Tạo đợt xét KKHT'} onSubmit={submit}>
   <GroupScopePicker client={client} semesterId={semester.id} roundId={base?.round.id} value={groups} onChange={g=>{setGroups(g);memory.groups=g;}} onCatalog={c=>{setCatalog(c);if(c)setStale(false);}} onForbidden={onForbidden} disabled={!canWrite||busy||locked||phase!=='editing'} refresh={refresh}/>
   <RuleConfiguration client={client} value={configuration} onChange={c=>{setConfiguration(c);memory.configuration=c;}} onRule={setRule} onForbidden={onForbidden} disabled={!canWrite||busy||locked||phase!=='editing'} refresh={refresh}/>
   {error&&<Alert>{error}</Alert>}
   {(phase==='unknown'||phase==='conflict')&&<div className={styles.recovery}><Button icon="reload" disabled={busy} onClick={()=>void readSaved()}>{base?'Tải bản mới để đối chiếu':'Kiểm tra kết quả tạo đợt'}</Button>
    {canWrite&&!base&&phase==='unknown'&&<Button icon="send" variant="secondary" disabled={busy||!intent.current||!retryAllowed} onClick={()=>void send(intent.current)}>Gửi lại cùng yêu cầu</Button>}
    {latest&&<><p>Bản đang lưu: {latest.round.name} · {latest.round.status==='draft'?'Nháp':latest.round.status}.</p>{latest.round.inputModel==='GROUPED'&&<GroupSummary groups={latest.round.scope.groups}/>}<AppliedConfiguration client={client} round={{...latest.round,inputRevision:latest.round.inputModel==='GROUPED'?latest.round.inputRevision:0}} onForbidden={onForbidden}/><p>Lựa chọn của bạn: {groups.length} nhóm; tốt nghiệp {configuration.applyGraduationEligibility===null?'chưa chọn':configuration.applyGraduationEligibility?'Áp dụng':'Không áp dụng'}; loại CTĐT {configuration.programTypeFilter??'chưa chọn'}.</p><Button variant="secondary" disabled={busy} onClick={()=>void onSaved(latest).catch(e=>setError(errorMessage(e)))}>Mở bản đang lưu</Button>{latest.round.status==='draft'&&(latest.round.inputModel==='GROUPED'||latest.round.upgradeable)&&<><Button icon="check" disabled={busy} onClick={()=>adopt(true)}>Giữ lựa chọn và dùng bản mới</Button><Button icon="check" variant="secondary" disabled={busy} onClick={()=>adopt(false)}>Dùng phạm vi và cấu hình đang lưu</Button></>}</>}
   </div>}
   <div className={styles.actions}>{canWrite&&phase==='editing'&&<Button icon={initial?'save':'create'} type="submit" disabled={busy||locked||stale||!semester.selectable||!groupSelectionReady(catalog,groups)||!configurationReady(configuration,rule)}>{busy?'Đang lưu…':initial?'Lưu phạm vi và cấu hình':'Tạo đợt xét'}</Button>}{phase==='saved'&&<Button icon="reload" disabled={busy} onClick={()=>void readSaved()}>Tải lại kết quả</Button>}</div>
  </form>
 </section>;
}
