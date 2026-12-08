import { publishMembershipChanges } from './memberships.ts';
import { assignmentErrors, organizationMethod, isOrganizationPath, needsSource, previewRoster, readOrganization, writeOrganization } from './organization.ts';
import type { OrganizationContext } from './organization.ts';
import { MockSyncBackend, DrlSourceUnavailable } from '../sync/MockSyncBackend.ts';
import { ballotDto, normalizeSchedule, roundDto, utcTime, validateSchedule } from './rounds.ts';
import { sealForm, validateForm } from './forms.ts';
import { ApiError, readHeader, validateReason } from '../../shared/api/ApiClient.ts';
import type { ApiRequest, ApiResponse } from '../../shared/api/ApiClient.ts';
import type { Actions, Collection, DrlFieldError, FormDraft, FormSummary, FormVersion, Schedule, Round } from '../../features/drl/types.ts';
import { MockAuthzBackend } from '../authz/MockAuthzBackend.ts';
import { createDrlState } from './State.ts';
import type { DrlState } from './State.ts';
export const DRL_BASE='/api/ctsv/drl/quan-ly';
type Receipt={fingerprint:string;response?:ApiResponse<unknown>;error?:ApiError};
type Capability='drl.config.manage'|'drl.round.manage';
export function canonical(value:unknown):string {
  if(Array.isArray(value))return '['+value.map(canonical).join(',')+']';
  if(value&&typeof value==='object')return '{'+Object.entries(value).sort(([a],[b])=>a.localeCompare(b)).map(([k,v])=>JSON.stringify(k)+':'+canonical(v)).join(',')+'}';
  return JSON.stringify(value)??'null';
}
export async function sha256(value:string) {const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value));return [...new Uint8Array(bytes)].map(b=>b.toString(16).padStart(2,'0')).join('');}
export class MockDrlBackend {
  private auth:MockAuthzBackend;
  private sync:MockSyncBackend;
  private data:DrlState;
  private receipts=new Map<string,Receipt>();
  private queue:Promise<void>=Promise.resolve();
  constructor(auth:MockAuthzBackend,sync=new MockSyncBackend(auth)){this.auth=auth;this.sync=sync;this.data=createDrlState(auth.state.clock());}
  private roundView(round:Parameters<typeof roundDto>[0],state:DrlState,canManage:boolean,now:number):Round {
    const dto=roundDto(round,state,canManage,now);
    if(round.status==='CREATED'&&canManage&&this.sync.drlReadiness().ready&&state.ballots.some(b=>b.roundId===round.roundId)&&!assignmentErrors(state,round).length)dto.allowedActions.push('open');
    return dto;
  }
  private context(state:DrlState,actor:string,request:ApiRequest,url:URL,path:string):OrganizationContext {
    const readiness=this.sync.drlReadiness();
    return {state,actor,request,url,path,now:this.auth.state.clock(),sourceReady:readiness.ready,sourceReason:readiness.reason,hash:sha256,
      fail:(status,code,detail,errors)=>this.fail(actor,request.path,status,code,detail,errors),
      response:(data,kind,id,version,status)=>this.response(actor,data,kind,id,version,status),
      collection:(items,query,actions)=>this.collection(items,query,actor,actions),
      match:current=>this.match(actor,request,current)};
  }
  private async sourceRead<T>(actor:string,request:ApiRequest,operation:()=>Promise<T>):Promise<T>{
    try{return await this.sync.withDrlRead(operation);}catch(error){if(error instanceof DrlSourceUnavailable)this.fail(actor,request.path,503,error.errorCode,error.message+' Mở /quan-tri/dong-bo, phục hồi đủ 15/15 rồi thử lại; hoặc liên hệ người có quyền Đồng bộ.');throw error;}
  }
  private can(actor:string,capability:Capability) {return this.auth.state.effective(actor).managementPermissions.DRL?.includes(capability)??false;}
  private fail(actor:string,path:string,status:number,errorCode:string,detail:string,errors?:DrlFieldError[]):never {
    throw new ApiError({type:`https://ctsv.dut.udn.vn/errors/${errorCode.toLowerCase().replaceAll('_','-')}`,title:detail,status,detail,instance:path,errorCode,authzAction:status===401||errorCode==='ACCOUNT_DISABLED'?'RELOGIN':['PERMISSION_REVOKED_OR_CHANGED','FEATURE_DISABLED_BY_KILLSWITCH'].includes(errorCode)?'RELOAD_CAPABILITIES':'NONE',traceId:crypto.randomUUID(),timestamp:new Date(this.auth.state.clock()).toISOString(),...(errors?.length?{errors}:{})},{...this.auth.headers(actor),'content-type':'application/problem+json'});
  }
  private require(actor:string,request:ApiRequest,capability:Capability) {
    const user=this.auth.state.users.find(u=>u.userId===actor);
    if(!user)this.fail(actor,request.path,401,'TOKEN_MISSING','Phiên đăng nhập không hợp lệ.');
    if(!user.active)this.fail(actor,request.path,403,'ACCOUNT_DISABLED','Tài khoản đã bị vô hiệu hóa.');
    if(!user.hasCtsvAccess)this.fail(actor,request.path,403,'CTSV_ACCESS_DENIED','Tài khoản chưa có quyền vào CTSV.');
    if(!this.can(actor,capability)){
      const previous=this.auth.state.grants.some(g=>g.userId===actor&&g.moduleCode==='DRL');
      this.fail(actor,request.path,403,this.auth.state.permissions.get(capability)?.active===false?'FEATURE_DISABLED_BY_KILLSWITCH':previous?'PERMISSION_REVOKED_OR_CHANGED':'PERMISSION_DENIED','Bạn chưa có quyền hiệu lực cho tác vụ ĐRL này.');
    }
  }
  private async response<T>(actor:string,data:T,kind?:string,id?:string,version=1,status=200):Promise<ApiResponse<T>> {
    const body=structuredClone(data),headers={...this.auth.headers(actor),'content-type':'application/json','x-server-time':new Date(this.auth.state.clock()).toISOString()} as Record<string,string>;
    if(kind)headers.etag=`"${kind}-${id}-v${version}-${await sha256(JSON.stringify(body))}"`;
    return {data:body,status,headers};
  }
  private collection<T extends Actions>(rows:T[],url:URL,actor:string,actions:string[]=[]):Collection<T> {
    const size=Number(url.searchParams.get('size')??20),page=Number(url.searchParams.get('page')??0);
    if(url.searchParams.has('cursor')||!Number.isInteger(size)||size<1||size>100||!Number.isInteger(page)||page<0)this.fail(actor,url.pathname,400,'VALIDATION_ERROR','Phân trang cần page từ 0 và size từ 1 đến 100.');
    return {items:rows.slice(page*size,(page+1)*size),page:{number:page,size,totalElements:rows.length,totalPages:Math.ceil(rows.length/size)},allowedActions:actions,meta:{moduleCode:'DRL',scope:'QUAN_LY',serverTime:new Date(this.auth.state.clock()).toISOString()}};
  }
  private formDto(form:FormVersion,actor:string,auxiliary=false):FormVersion {return {...form,allowedActions:!auxiliary&&this.can(actor,'drl.config.manage')?['adjust']:[]};}
  private formSummary(form:FormVersion,actor:string,auxiliary=false):FormSummary {const {groups,ratings,instructions,...summary}=this.formDto(form,actor,auxiliary);return summary;}
  private async match(actor:string,request:ApiRequest,current:ApiResponse<unknown>) {
    const tag=readHeader(request.headers??{},'if-match');
    if(tag===undefined)this.fail(actor,request.path,428,'PRECONDITION_REQUIRED','Thiếu If-Match. Đọc lại dữ liệu trước khi lưu.');
    if(!/^"[^"\s]+"$/.test(tag))this.fail(actor,request.path,400,'INVALID_PRECONDITION_HEADER','If-Match phải là strong ETag có dấu ngoặc kép.');
    if(tag!==current.headers.etag)this.fail(actor,request.path,412,'ETAG_MISMATCH','Dữ liệu đã đổi. Giữ nội dung nhập và đọc lại phiên bản mới nhất.');
  }
  private async command(actor:string,request:ApiRequest,url:URL,path:string,capability:Capability):Promise<ApiResponse<unknown>> {
    const key=readHeader(request.headers??{},'idempotency-key');
    if(!key||! /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(key))this.fail(actor,request.path,400,'IDEMPOTENCY_KEY_REQUIRED','Idempotency-Key phải là UUID v4 chữ thường.');
    const fingerprint=await sha256(canonical({path:url.pathname,query:[...url.searchParams.entries()].sort(),body:request.body}));
    this.require(actor,request,capability);
    const receiptPath=path.endsWith('/danh-sach/bo-sung')?url.pathname:url.pathname.replace(/\/\d+(?=\/|$)/g,'/:id');
    const receiptKey=[actor,request.method,receiptPath,key].join('|');
    const previous=this.receipts.get(receiptKey);
    if(previous){
      if(previous.fingerprint!==fingerprint)this.fail(actor,request.path,409,'IDEMPOTENCY_KEY_REUSED','Khóa đã được dùng cho nội dung hoặc đối tượng khác.');
      if(previous.error)throw new ApiError(structuredClone(previous.error.problem),{...previous.error.headers,...this.auth.headers(actor),'idempotency-replayed':'true'});
      if(!previous.response)this.fail(actor,request.path,409,'IDEMPOTENCY_IN_PROGRESS','Lệnh cùng khóa đang được xử lý; chưa gửi yêu cầu mới.');
      return {...structuredClone(previous.response),headers:{...previous.response.headers,...this.auth.headers(actor),'idempotency-replayed':'true'}};
    }
    const receipt:Receipt={fingerprint};this.receipts.set(receiptKey,receipt);
    const predecessor=this.queue;let release!:()=>void;this.queue=new Promise(resolve=>{release=resolve;});await predecessor;
    try{
      request.signal?.throwIfAborted();this.require(actor,request,capability);
      const candidate=structuredClone(this.data);
      const execute=async()=>{const response=await this.applyCommand(candidate,actor,request,path);request.signal?.throwIfAborted();this.require(actor,request,capability);const before=this.data;this.data=candidate;if(isOrganizationPath(path)){publishMembershipChanges(this.auth,before,candidate,actor);response.headers={...response.headers,...this.auth.headers(actor)};}return response;};
      const response=needsSource(request.method,path)?await this.sourceRead(actor,request,execute):await execute();
      response.headers['idempotency-replayed']='false';receipt.response=structuredClone(response);return response;
    }catch(failure){
      if(isOrganizationPath(path))this.receipts.delete(receiptKey);
      else if(failure instanceof ApiError&&failure.problem.status<500)receipt.error=new ApiError(structuredClone(failure.problem),structuredClone(failure.headers));else this.receipts.delete(receiptKey);
      throw failure;
    }finally{release();}
  }
  private async applyCommand(state:DrlState,actor:string,request:ApiRequest,path:string):Promise<ApiResponse<unknown>> {
    const fail=(status:number,code:string,detail:string,errors?:DrlFieldError[]):never=>this.fail(actor,request.path,status,code,detail,errors);
    if(isOrganizationPath(path)){
      const orgUrl=new URL(request.path,'https://mock.local');
      if(path.endsWith('/goi-y')||path.endsWith('/mo-dot')){const round=state.rounds.find(r=>r.roundId===path.split('/')[2]);if(!round)fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');await this.match(actor,request,await this.response(actor,this.roundView(round!,state,true,this.auth.state.clock()),'round',round!.roundId,round!.version));}
      const result=await writeOrganization(this.context(state,actor,request,orgUrl,path));if(result)return result;
    }
    const adjust=/^\/bieu-mau\/(\d+)\/dieu-chinh$/.exec(path);
    if(request.method==='POST'&&(path==='/bieu-mau'||adjust)){
      const errors=validateForm(request.body);if(errors.length)fail(400,'DRL_FORM_TREE_INVALID','Cây biểu mẫu chưa hợp lệ. Kiểm tra các dòng được đánh dấu.',errors);
      const draft=request.body as FormDraft;
      const source=adjust?state.forms.find(f=>f.formVersionId===adjust[1]):null;
      if(adjust&&!source)fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy bản nguồn.');
      if(source){
        await this.match(actor,request,await this.response(actor,this.formDto(source,actor),'form',source.formVersionId));
        if(draft.formCode!==source.formCode||draft.baseFormVersionId!==source.formVersionId)fail(400,'DRL_FORM_TREE_INVALID','Điều chỉnh phải giữ mã mẫu và tham chiếu đúng bản nguồn.',[{field:'baseFormVersionId',message:'Bản nguồn hoặc mã mẫu không khớp.',code:'DRL_FORM_TREE_INVALID',scope:'FIELD'}]);
      }else if(state.forms.some(f=>f.formCode===draft.formCode)||draft.baseFormVersionId)fail(409,'DRL_FORM_CODE_EXISTS','Tạo từ đầu cần mã mẫu mới và không có bản kế thừa.');
      const now=new Date(this.auth.state.clock()).toISOString(),form=sealForm(draft,source??null,state.forms,()=>String(state.nextId++),now);
      state.forms.push(form);state.audits.push({auditId:String(state.nextId++),actorUserId:actor,action:source?'DRL_FORM_ADJUST':'DRL_FORM_CREATE',targetId:form.formVersionId,createdAt:now,reason:'Niêm phong toàn cây trong một lệnh.',before:source?.formVersionId??null,after:form.formVersionId});
      return this.response(actor,this.formDto(form,actor),'form',form.formVersionId,1,201);
    }
    const body=request.body as Record<string,unknown>;
    const fieldFail=(field:string,message:string):never=>fail(400,'VALIDATION_ERROR',message,[{field,message,code:'VALIDATION_ERROR',scope:'FIELD'}]);
    if(!body||typeof body!=='object'||Array.isArray(body))fieldFail('request','Dữ liệu yêu cầu phải là một đối tượng.');
    if(path==='/dot'&&request.method==='POST'){
      if(typeof body.title!=='string'||!body.title.trim()||body.title.length>512)fieldFail('title','Tên đợt bắt buộc và tối đa 512 ký tự.');
      if(typeof body.roundCode!=='string'||! /^[A-Z0-9][A-Z0-9_-]{0,63}$/.test(body.roundCode))fieldFail('roundCode','Mã đợt gồm 1–64 ký tự A–Z, 0–9, _ hoặc -.');
      if(!state.semesters.some(s=>s.semesterId===body.semesterId))fieldFail('semesterId','Chọn học kỳ hợp lệ.');
      if(!state.forms.some(f=>f.formVersionId===body.formVersionId&&f.sealed))fail(409,'DRL_ROUND_RATING_SCALE_INVALID','Cần chọn biểu mẫu đã niêm phong.',[{field:'formVersionId',message:'Biểu mẫu không hợp lệ.',code:'DRL_ROUND_RATING_SCALE_INVALID',scope:'FIELD'}]);
      if(state.rounds.some(r=>r.semesterId===body.semesterId&&r.status!=='PUBLISHED'))fail(409,'DRL_SEMESTER_ROUND_IN_PROGRESS','Học kỳ còn đợt chưa công bố; chưa thể lập đợt tiếp theo.',[{field:'semesterId',message:'Chờ đợt trước được công bố.',code:'DRL_SEMESTER_ROUND_IN_PROGRESS',scope:'FIELD'}]);
      if(state.rounds.some(r=>r.roundCode===body.roundCode))fieldFail('roundCode','Mã đợt đã tồn tại.');
      const failure=validateSchedule(body.schedule,null,[],this.auth.state.clock());if(failure)fail(failure.status,failure.code,failure.detail,failure.errors);
      const round={roundId:String(state.nextId++),roundCode:body.roundCode as string,title:(body.title as string).trim(),status:'CREATED' as const,semesterId:body.semesterId as string,formVersionId:body.formVersionId as string,schedule:normalizeSchedule(body.schedule as Schedule),version:1};
      state.rounds.push(round);state.audits.push({auditId:String(state.nextId++),actorUserId:actor,action:'DRL_ROUND_CREATE',targetId:round.roundId,createdAt:new Date(this.auth.state.clock()).toISOString(),reason:'Lập đợt ghim học kỳ và biểu mẫu.',before:null,after:structuredClone(round)});
      return this.response(actor,this.roundView(round,state,true,this.auth.state.clock()),'round',round.roundId,round.version,201);
    }
    const schedulePath=/^\/dot\/(\d+)\/lich$/.exec(path);
    if(schedulePath&&request.method==='PATCH'){
      const round=state.rounds.find(r=>r.roundId===schedulePath[1]);if(!round)fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');
      await this.match(actor,request,await this.response(actor,this.roundView(round!,state,true,this.auth.state.clock()),'round',round!.roundId,round!.version));
      if(round!.status==='PUBLISHED'||'semesterId' in body||'formVersionId' in body||'status' in body)fail(409,'DRL_ROUND_CHANGE_FORBIDDEN','Đợt công bố và học kỳ/biểu mẫu đã ghim không được thay đổi.');
      if(typeof body.reason!=='string'||validateReason(body.reason))fieldFail('reason','Lý do cần từ 5–500 ký tự sau trim.');
      const failure=validateSchedule(body,round!,state.ballots,this.auth.state.clock());if(failure)fail(failure.status,failure.code,failure.detail,failure.errors);
      const before=structuredClone(round!.schedule);round!.schedule=normalizeSchedule(body as unknown as Schedule);round!.version++;
      state.audits.push({auditId:String(state.nextId++),actorUserId:actor,action:'DRL_SCHEDULE_UPDATE',targetId:round!.roundId,createdAt:new Date(this.auth.state.clock()).toISOString(),reason:(body.reason as string).trim(),before,after:structuredClone(round!.schedule)});
      return this.response(actor,this.roundView(round!,state,true,this.auth.state.clock()),'round',round!.roundId,round!.version);
    }
    const deadlinePath=/^\/dot\/(\d+)\/han-ca-nhan\/(\d+)\/(cap-han|sua-han|huy-han)$/.exec(path);
    if(deadlinePath&&request.method==='POST'){
      const round=state.rounds.find(r=>r.roundId===deadlinePath[1]),ballot=state.ballots.find(b=>b.ballotId===deadlinePath[2]&&b.roundId===deadlinePath[1]);
      if(!round||!ballot)fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy phiếu trong đợt.');
      const beforeDto={...ballotDto(ballot!,round!,true,this.auth.state.clock()),deadlineHistory:ballot!.deadlineHistory};
      await this.match(actor,request,await this.response(actor,beforeDto,'ballot',ballot!.ballotId,ballot!.version));
      const action=({'cap-han':'grantDeadline','sua-han':'updateDeadline','huy-han':'revokeDeadline'} as const)[deadlinePath[3] as 'cap-han'|'sua-han'|'huy-han'];
      const current=ballotDto(ballot!,round!,true,this.auth.state.clock());
      if(!current.allowedActions.includes(action))fail(409,'DRL_PERSONAL_DEADLINE_CONFLICT','Phiếu đã xác nhận, lớp đã chốt, đợt đã công bố hoặc thao tác hạn không còn phù hợp.');
      if(typeof body.reason!=='string'||validateReason(body.reason))fieldFail('reason','Lý do cần từ 5–500 ký tự sau trim.');
      const at=this.auth.state.clock();
      if(action==='revokeDeadline'){
        if(body.extendedSelfDeadline!==null)fieldFail('extendedSelfDeadline','Hủy hạn riêng phải đặt về null.');
      }else{
        const proposed=utcTime(body.extendedSelfDeadline);
        if(proposed===null)fieldFail('extendedSelfDeadline','Nhập hạn cá nhân UTC hợp lệ.');
        if(proposed!<=Math.max(at,Date.parse(round!.schedule.commonSelfDeadline))||proposed!>Date.parse(round!.schedule.classDeadline))fail(409,'DRL_PERSONAL_DEADLINE_CONFLICT','Hạn riêng phải lớn hơn giờ server và hạn SV chung, không vượt hết hạn LT.',[{field:'extendedSelfDeadline',message:'Cần max(now, hạn chung) < hạn riêng ≤ hết hạn LT.',code:'DRL_PERSONAL_DEADLINE_CONFLICT',scope:'FIELD'}]);
      }
      const before=ballot!.extendedSelfDeadline;ballot!.extendedSelfDeadline=action==='revokeDeadline'?null:new Date(body.extendedSelfDeadline as string).toISOString();ballot!.version++;round!.version++;
      const audit={auditId:String(state.nextId++),action:({'cap-han':'CAP_HAN_SV','sua-han':'SUA_HAN_SV','huy-han':'HUY_HAN_SV'} as const)[deadlinePath[3] as 'cap-han'|'sua-han'|'huy-han'],before,after:ballot!.extendedSelfDeadline,reason:(body.reason as string).trim(),actorUserId:actor,createdAt:new Date(at).toISOString(),allowedActions:[]};
      ballot!.deadlineHistory.push(audit);state.audits.push({...audit,targetId:ballot!.ballotId});
      return this.response(actor,{...ballotDto(ballot!,round!,true,at),deadlineHistory:ballot!.deadlineHistory},'ballot',ballot!.ballotId,ballot!.version);
    }
    return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy lệnh ĐRL.');
  }
  async request<T>(actor:string,request:ApiRequest):Promise<ApiResponse<T>> {
    request.signal?.throwIfAborted();
    const url=new URL(request.path,'https://mock.local'),path=url.pathname.slice(DRL_BASE.length);
    const capability:Capability=path.startsWith('/bieu-mau')?'drl.config.manage':'drl.round.manage';
    this.require(actor,request,capability);
    const fail=(status:number,code:string,detail:string):never=>this.fail(actor,request.path,status,code,detail);
    let result:ApiResponse<unknown>;
    if(path.startsWith('/bieu-mau/')&&request.method!=='GET'&&!(request.method==='POST'&&/^\/bieu-mau\/\d+\/dieu-chinh$/.test(path)))return fail(409,'DRL_FORM_IMMUTABLE','Phiên bản đã niêm phong: không sửa, thêm con hay xóa; hãy tạo bản kế thừa.');
    const orgMethods=organizationMethod(path);if(orgMethods&&!orgMethods.split(',').includes(request.method))return fail(405,'METHOD_NOT_ALLOWED','HTTP method không hợp lệ cho thao tác này.');
    if(request.method==='POST'&&path.endsWith('/danh-sach/xem-truoc')){const result=await this.sourceRead(actor,request,()=>previewRoster(this.context(this.data,actor,request,url,path)));this.require(actor,request,capability);return result as ApiResponse<T>;}
    if(request.method==='GET'&&isOrganizationPath(path)){const read=()=>readOrganization(this.context(this.data,actor,request,url,path));const result=needsSource(request.method,path)?await this.sourceRead(actor,request,read):await read();if(result){this.require(actor,request,capability);return result as ApiResponse<T>;}}
    if(request.method!=='GET')return await this.command(actor,request,url,path,capability) as ApiResponse<T>;
    if(request.method==='GET'&&(path==='/bieu-mau'||path==='/danh-muc/bieu-mau')){
      const search=url.searchParams.get('search')?.trim().toLocaleLowerCase('vi')??'',aux=path.startsWith('/danh-muc');
      const rows=this.data.forms.filter(f=>(f.formCode+' '+f.title+' '+f.formVersion).toLocaleLowerCase('vi').includes(search)).map(f=>this.formSummary(f,actor,aux));
      result=await this.response(actor,this.collection(rows,url,actor,aux?[]:['create']));
    }else if(request.method==='GET'&&/^\/(?:bieu-mau|danh-muc\/bieu-mau)\/\d+$/.test(path)){
      const form=this.data.forms.find(f=>f.formVersionId===path.split('/').at(-1));if(!form)return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy phiên bản biểu mẫu.');
      result=await this.response(actor,this.formDto(form,actor,path.startsWith('/danh-muc')),'form',form.formVersionId);
    }else if(request.method==='GET'&&path==='/danh-muc/hoc-ky'){
      result=await this.response(actor,this.collection(this.data.semesters,url,actor));
    }else if(request.method==='GET'&&path==='/dot'){
      const search=url.searchParams.get('search')?.toLocaleLowerCase('vi')??'',status=url.searchParams.get('status'),semester=url.searchParams.get('semesterId');
      if(status&&!['CREATED','OPEN','PUBLISHED'].includes(status))return fail(400,'VALIDATION_ERROR','Trạng thái đợt không hợp lệ.');
      const rows=this.data.rounds.filter(r=>(!status||r.status===status)&&(!semester||r.semesterId===semester)&&(r.roundCode+' '+r.title).toLocaleLowerCase('vi').includes(search)).map(r=>this.roundView(r,this.data,true,this.auth.state.clock()));
      result=await this.response(actor,this.collection(rows,url,actor,['create']));
    }else if(request.method==='GET'&&/^\/dot\/\d+$/.test(path)){
      const round=this.data.rounds.find(r=>r.roundId===path.split('/')[2]);if(!round)return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');
      result=await this.response(actor,this.roundView(round,this.data,true,this.auth.state.clock()),'round',round.roundId,round.version);
    }else if(request.method==='GET'&&/^\/dot\/\d+\/han-ca-nhan(?:\/\d+)?$/.test(path)){
      const [, ,roundId,,ballotId]=path.split('/'),round=this.data.rounds.find(r=>r.roundId===roundId);if(!round)return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');
      if(ballotId){
        const ballot=this.data.ballots.find(b=>b.ballotId===ballotId&&b.roundId===roundId);if(!ballot)return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy phiếu trong đợt.');
        result=await this.response(actor,{...ballotDto(ballot,round,true,this.auth.state.clock()),deadlineHistory:ballot.deadlineHistory},'ballot',ballot.ballotId,ballot.version);
      }else{
        const search=url.searchParams.get('search')?.toLocaleLowerCase('vi')??'',confirmed=url.searchParams.get('selfConfirmed');
        if(confirmed&&!['true','false'].includes(confirmed))return fail(400,'VALIDATION_ERROR','Bộ lọc xác nhận không hợp lệ.');
        const rows=this.data.ballots.filter(b=>b.roundId===roundId&&(!confirmed||b.selfConfirmed===('true'===confirmed))&&(b.studentCode+' '+b.studentName+' '+b.classLabel).toLocaleLowerCase('vi').includes(search)).map(b=>ballotDto(b,round,true,this.auth.state.clock()));
        result=await this.response(actor,this.collection(rows,url,actor));
      }    }else return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài nguyên ĐRL.');
    request.signal?.throwIfAborted();this.require(actor,request,capability);return result as ApiResponse<T>;
  }
}





