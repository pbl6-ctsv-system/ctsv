import { readHeader } from '../../shared/api/ApiClient.ts';
import type { ApiRequest, ApiResponse } from '../../shared/api/ApiClient.ts';
import type { GroupItem, HistoryEntry, ResourceView, Scenario, Scope, SyncGroup, SyncIssue, SyncOverview, SyncPlan } from '../../features/sync-admin/types.ts';
import { MockAuthzBackend } from '../authz/MockAuthzBackend.ts';
import { DRL_CODES, orderResources, RESOURCES } from './catalogue.ts';
export const SYNC_BASE = '/api/ctsv/nen-tang/quan-tri/dong-bo';
export interface SyncPersistence { load(): string | null; save(value: string): void }
type ResourceState = { baseline: boolean; epoch: string | null; dirty: boolean; lastSuccessAt: string | null; mode: 'full' | 'incremental' | null; presentCount: number; absentCount: number; issue: SyncIssue | null };
type Receipt = { fingerprint: string; groupId: string };
type Stored = { version: 1; resources: Record<string,ResourceState>; groups: SyncGroup[]; history: HistoryEntry[]; receipts: Record<string,Receipt>; scenario: Scenario };
const EPOCH = 'dao-tao-demo-2026';
const STEP_MS = 220;
/** Per-tab simulated durable worker. GET never advances work. All authorization reads the live Task 2 backend. */
export class MockSyncBackend {
  private auth: MockAuthzBackend;
  private persistence?: SyncPersistence;
  private data: Stored;
  private timers = new Map<string,ReturnType<typeof setTimeout>>();
  private closed = false;
  private drlReaders=0;
  private persistenceMessage = 'Trong bộ nhớ • giữ tiến độ khi chuyển trang trong phiên.';
  constructor(auth: MockAuthzBackend, persistence?: SyncPersistence) {
    this.auth=auth; this.persistence=persistence; this.data=this.seed();
    if (persistence) {
      try {
        const raw=persistence.load();
        if (raw) {
          const parsed=JSON.parse(raw) as Stored;
          if (parsed.version!==1 || RESOURCES.some(r=>!parsed.resources?.[r.resourceCode]) || !Array.isArray(parsed.groups) || !Array.isArray(parsed.history) || !parsed.receipts) throw new Error('Invalid sync snapshot');
          this.data=parsed;
          // A fresh per-tab runtime cannot have a live worker from the document it replaced.
          for (const group of this.data.groups.filter(g=>g.status==='RUNNING')) this.interrupt(group,'Trang đã được tải lại; worker của tài liệu trước đã kết thúc.');
        }
        this.persistenceMessage='Lưu trong tab này • nối tiếp khi quay lại; tải lại trang sẽ ghi nhận worker cũ bị gián đoạn.';
        this.save();
      } catch { this.persistenceMessage='Không đọc được dữ liệu lưu của tab; dùng phiên mẫu mới trong bộ nhớ.'; this.persistence=undefined; }
    }
  }
  drlReadiness(){const overview=this.overview();return {...overview.readiness,busy:this.busy(DRL_CODES)};}
  async withDrlRead<T>(operation:()=>Promise<T>):Promise<T>{
    const state=this.drlReadiness();
    if(!state.ready)throw new DrlSourceUnavailable(state.busy?'SYNC_IN_PROGRESS':'SYNC_NOT_READY',state.reason);
    this.drlReaders++;
    try{return await operation();}finally{this.drlReaders--;}
  }
  private now() { return new Date(this.auth.state.clock()).toISOString(); }
  private issue(code: string, message: string, groupId: string, stage: SyncIssue['stage']='PRE_RUN'): SyncIssue {
    return {code,message,groupId,stage,at:this.now(),remedy:code==='SOURCE_EPOCH_CHANGED'?'Xác minh epoch nguồn và binding, khắc phục nguồn rồi chạy lại phần chưa đạt.':code==='WORKER_INTERRUPTED'?'Kiểm tra nguồn và chạy lại phần chưa đạt bằng một gói mới.':'Khắc phục nguồn hoặc tài nguyên cha rồi chạy lại phần chưa đạt.'};
  }
  private seed(): Stored {
    const groupId='sync-demo-partial',past=new Date(this.auth.state.clock()-3600000).toISOString();
    const resources: Record<string,ResourceState>={}; const items: GroupItem[]=[]; const history: HistoryEntry[]=[];
    for(const r of RESOURCES) {
      const isDrl=DRL_CODES.includes(r.resourceCode),ok=isDrl&&!['staff','class-advisors'].includes(r.resourceCode);
      const issue=r.resourceCode==='staff'?this.issue('SOURCE_UNAVAILABLE','Nguồn cán bộ gián đoạn sau khi đã ghi một phần trang.',groupId,'RUN'):r.resourceCode==='class-advisors'?this.issue('PARENT_NOT_READY','Bỏ qua vì cán bộ chưa đạt.',groupId):null;
      resources[r.resourceCode]={baseline:ok||r.resourceCode==='staff',epoch:ok||r.resourceCode==='staff'?EPOCH:null,dirty:r.resourceCode==='staff',lastSuccessAt:ok||r.resourceCode==='staff'?past:null,mode:ok||r.resourceCode==='staff'?'incremental':null,presentCount:ok?120:0,absentCount:ok?2:0,issue};
      if(isDrl){const status=ok?'SUCCESS':r.resourceCode==='staff'?'FAILED':'SKIPPED',runId=status==='SKIPPED'?null:'seed-'+r.resourceCode;
        items.push({resourceCode:r.resourceCode,status,runId,issue,mode:r.resourceCode==='class-advisors'?'full':'incremental'});
        history.push({id:crypto.randomUUID(),kind:status==='SKIPPED'?'SKIPPED':'EXPORT_RUN',groupId,resourceCode:r.resourceCode,runId,status,mode:r.resourceCode==='class-advisors'?'full':'incremental',recordCount:ok?122:status==='FAILED'?40:0,startedAt:past,endedAt:past,issue});
      }
    }
    return {version:1,resources,groups:[{groupId,sourceSystem:'DAO_TAO_DEMO',startedByUserId:'100',mode:'auto',scope:'DRL',retryOfGroupId:null,status:'PARTIAL',startedAt:past,endedAt:past,items,allowedActions:[]}],history,receipts:{},scenario:'RECOVERY'};
  }
  private save() {
    try { this.persistence?.save(JSON.stringify(this.data)); }
    catch { this.persistence=undefined;this.persistenceMessage='Không lưu được trong tab • hiện chỉ giữ tiến độ trong bộ nhớ.'; }
  }
  private baseReady(code: string, visited=new Set<string>()): boolean {
    if(visited.has(code))return false;
    const next=new Set(visited).add(code),r=this.data.resources[code],definition=RESOURCES.find(x=>x.resourceCode===code)!;
    return r.baseline && r.epoch===EPOCH && !r.dirty && !r.issue && definition.dependsOn.every(p=>this.baseReady(p,next));
  }
  private ancestors(code: string): string[] {
    const result=new Set<string>();
    const visit=(child:string)=>{for(const parent of RESOURCES.find(r=>r.resourceCode===child)!.dependsOn)if(!result.has(parent)){result.add(parent);visit(parent);}};
    visit(code);return [...result];
  }
  private conflicts(codes: string[]): boolean {
    return this.data.groups.some(g=>g.status==='RUNNING'&&g.items.some(i=>codes.some(code=>code===i.resourceCode||this.ancestors(code).includes(i.resourceCode)||this.ancestors(i.resourceCode).includes(code))));
  }
  private busy(codes: string[]): boolean { return this.data.groups.some(g=>g.status==='RUNNING'&&g.items.some(i=>codes.includes(i.resourceCode))); }
  private retryCodes(group: SyncGroup): string[] {
    const codes=new Set(group.items.filter(i=>['FAILED','INTERRUPTED','SKIPPED'].includes(i.status)&&!this.baseReady(i.resourceCode)).map(i=>i.resourceCode));
    const addParents=(code:string)=>{for(const parent of RESOURCES.find(r=>r.resourceCode===code)!.dependsOn)if(!this.baseReady(parent)&&!codes.has(parent)){codes.add(parent);addParents(parent);}};
    for(const code of [...codes])addParents(code);
    return [...codes];
  }
  private groupView(g: SyncGroup): SyncGroup { return {...g,allowedActions:g.status!=='RUNNING' && this.retryCodes(g).length && !this.conflicts(this.retryCodes(g))?['retry']:[]}; }
  private resourceView(code: string): ResourceView {
    const definition=RESOURCES.find(x=>x.resourceCode===code)!,r=this.data.resources[code];
    const active=this.data.groups.find(g=>g.status==='RUNNING'&&g.items.some(i=>i.resourceCode===code));
    const latest=this.data.groups.find(g=>g.items.some(i=>i.resourceCode===code))?.items.find(i=>i.resourceCode===code);
    const parentBusy=this.busy(this.ancestors(code)),parentsReady=definition.dependsOn.every(p=>this.baseReady(p));
    const ready=this.baseReady(code)&&!active&&!parentBusy;
    const readCondition=active?'Gói đang giữ phạm vi':parentBusy?'Tài nguyên cha đang chạy':r.issue?'Còn lỗi chưa giải quyết':!parentsReady?'Tài nguyên cha chưa đạt':!r.baseline?'Chưa có baseline':r.epoch!==EPOCH?'Epoch không khớp':r.dirty?'Dữ liệu chưa toàn vẹn':'Đủ điều kiện';
    const resourceStatus=active?'RUNNING':r.issue?(['SOURCE_UNAVAILABLE','WORKER_INTERRUPTED'].includes(r.issue.code)?'TEMPORARY_ERROR':'ACTION_REQUIRED'):!parentsReady||r.dirty?'ACTION_REQUIRED':!r.baseline?'NOT_INITIALIZED':ready?'READY':'ACTION_REQUIRED';
    return {...definition,...r,mode:latest?.mode??r.mode,status:active?'RUNNING':latest?.status??'NOT_RUN',resourceStatus,ready,readCondition,allowedActions:!this.conflicts([code])&&parentsReady?['run']:[]};
  }
  private overview(): SyncOverview {
    const resources=RESOURCES.map(r=>this.resourceView(r.resourceCode)),completed=resources.filter(r=>DRL_CODES.includes(r.resourceCode)&&r.ready).length;
    return {resources,groups:this.data.groups.map(g=>this.groupView(g)),readiness:{ready:completed===15,completed,total:15,reason:completed===15?'Đường đọc 1 sẵn sàng: đủ baseline, cùng epoch, không lỗi và không gói đang giữ phạm vi.':this.busy(DRL_CODES)?'SYNC_IN_PROGRESS • Đường đọc 1 tạm đóng trong suốt gói đang giữ phạm vi.':'Đường đọc 1 chưa mở: cần đủ 15 baseline cùng epoch và giải quyết lỗi. Không có gói ĐRL đang chạy.'},allowedActions:[...(!this.conflicts(DRL_CODES)?['runDrl']:[]),...(!this.conflicts(RESOURCES.map(r=>r.resourceCode))?['runAll']:[]),...(!this.data.groups.some(g=>g.status==='RUNNING')?['simulate']:[])],scenario:this.data.scenario,persistence:this.persistenceMessage};
  }
  private plan(scope: Scope, resourceCode?: string, retryOfGroupId?: string): SyncPlan {
    let codes=scope==='ALL'?RESOURCES.map(r=>r.resourceCode):scope==='DRL'?[...DRL_CODES]:[resourceCode!];
    const reasons:string[]=[];
    if(retryOfGroupId){const previous=this.data.groups.find(g=>g.groupId===retryOfGroupId);if(!previous)reasons.push('Không tìm thấy gói cần phục hồi.');else if(previous.status==='RUNNING')reasons.push('Gói trước vẫn đang chạy.');else codes=this.retryCodes(previous);}
    if(!codes.length)reasons.push('Phạm vi đã đạt, không còn phần cần chạy lại.');
    if(this.conflicts(codes))reasons.push('Một gói đang giữ phạm vi trùng; chờ gói kết thúc.');
    if(scope==='SINGLE'&&!retryOfGroupId){const parents=this.ancestors(resourceCode!);if(parents.some(p=>!this.baseReady(p)||this.busy([p])))reasons.push('Tài nguyên cha chưa đạt hoặc đang đồng bộ.');}
    const resources=orderResources(codes).map(r=>({...r,mode:this.data.resources[r.resourceCode].baseline?'incremental' as const:'full' as const}));
    // Includes operational state used in the preview. Reject stale confirmations rather than silently changing the plan.
    const planToken=JSON.stringify({codes:resources.map(r=>[r.resourceCode,r.mode,this.data.resources[r.resourceCode].lastSuccessAt,this.data.resources[r.resourceCode].issue?.code]),active:this.data.groups.filter(g=>g.status==='RUNNING').map(g=>g.groupId),scenario:this.data.scenario});
    return {scope,resourceCode,retryOfGroupId,resources,planToken,allowedActions:reasons.length?[]:['run'],blockingReasons:reasons};
  }
  private schedule(group: SyncGroup, action:()=>void) {
    if(this.closed)return;
    const timer=setTimeout(()=>{this.timers.delete(group.groupId);if(!this.closed&&group.status==='RUNNING')action();},STEP_MS);
    (timer as unknown as { unref?: () => void }).unref?.();this.timers.set(group.groupId,timer);
  }
  private beginNext(group: SyncGroup) {
    const item=group.items.find(i=>i.status==='WAITING');
    if(!item){const success=group.items.filter(i=>i.status==='SUCCESS').length;group.status=success===group.items.length?'SUCCESS':success?'PARTIAL':'FAILED';group.endedAt=this.now();this.save();return;}
    const definition=RESOURCES.find(r=>r.resourceCode===item.resourceCode)!;
    const blockedParents=definition.dependsOn.filter(p=>group.items.some(i=>i.resourceCode===p&&['FAILED','SKIPPED','INTERRUPTED'].includes(i.status))||!this.baseReady(p));
    if(blockedParents.length){this.block(group,item,'PARENT_NOT_READY',`Bỏ qua vì tài nguyên cha chưa đạt: ${blockedParents.join(', ')}.`,'SKIPPED');this.schedule(group,()=>this.beginNext(group));return;}
    if(this.data.scenario==='EPOCH_CHANGED'&&item.resourceCode==='programs'){this.block(group,item,'SOURCE_EPOCH_CHANGED','Epoch nguồn thay đổi trước khi mở lượt export.','FAILED');this.schedule(group,()=>this.beginNext(group));return;}
    item.status='RUNNING';item.runId=crypto.randomUUID();this.data.resources[item.resourceCode].dirty=true;
    this.data.history.unshift({id:item.runId,kind:'EXPORT_RUN',groupId:group.groupId,resourceCode:item.resourceCode,runId:item.runId,status:'RUNNING',mode:item.mode,recordCount:0,startedAt:this.now(),endedAt:null,issue:null});this.save();
    this.schedule(group,()=>{
      if(this.data.scenario==='INTERRUPTED'&&item.resourceCode==='students'){this.interrupt(group,'Worker mẫu đã dừng và trả ownership; không tự gửi lại yêu cầu.');return;}
      const r=this.data.resources[item.resourceCode],history=this.data.history.find(h=>h.runId===item.runId)!;
      Object.assign(r,{baseline:true,epoch:EPOCH,dirty:false,lastSuccessAt:this.now(),mode:item.mode,presentCount:120,absentCount:2,issue:null});
      item.status='SUCCESS';history.status='SUCCESS';history.recordCount=122;history.endedAt=this.now();this.save();this.schedule(group,()=>this.beginNext(group));
    });
  }
  private block(group: SyncGroup,item: GroupItem,code: string,message: string,status: 'FAILED'|'SKIPPED') {
    const issue=this.issue(code,message,group.groupId);item.status=status;item.issue=issue;this.data.resources[item.resourceCode].issue=issue;
    this.data.history.unshift({id:crypto.randomUUID(),kind:status==='SKIPPED'?'SKIPPED':'PRE_RUN',groupId:group.groupId,resourceCode:item.resourceCode,runId:null,status,mode:item.mode,recordCount:0,startedAt:this.now(),endedAt:this.now(),issue});this.save();
  }
  private interrupt(group: SyncGroup,message: string) {
    const timer=this.timers.get(group.groupId);if(timer)clearTimeout(timer);this.timers.delete(group.groupId);
    // No asynchronous writer remains for this group before its scope reservation is released.
    for(const item of group.items.filter(i=>i.status==='RUNNING'||i.status==='WAITING')) {
      const issue=this.issue('WORKER_INTERRUPTED',message,group.groupId,item.runId?'RUN':'PRE_RUN');item.status='INTERRUPTED';item.issue=issue;this.data.resources[item.resourceCode].issue=issue;
      if(item.runId){const h=this.data.history.find(x=>x.runId===item.runId)!;h.status='INTERRUPTED';h.endedAt=this.now();h.issue=issue;}
      else this.data.history.unshift({id:crypto.randomUUID(),kind:'NOT_STARTED',groupId:group.groupId,resourceCode:item.resourceCode,runId:null,status:'INTERRUPTED',mode:item.mode,recordCount:0,startedAt:this.now(),endedAt:this.now(),issue});
    }
    group.status='INTERRUPTED';group.endedAt=this.now();this.save();
  }
  close() { this.closed=true;for(const group of this.data.groups.filter(g=>g.status==='RUNNING'))this.interrupt(group,'Worker của phiên mẫu đã đóng.'); }
  async request<T>(actor: string,request: ApiRequest): Promise<ApiResponse<T>> {
    request.signal?.throwIfAborted();
    const fail=(status:number,code:string,message:string):never=>this.auth.fail(actor,request.path,status,code,message);
    if(!this.auth.state.effective(actor).platformPermissions.includes('ctsv.sync.manage'))fail(403,this.auth.state.permissions.get('ctsv.sync.manage')?.active===false?'FEATURE_DISABLED_BY_KILLSWITCH':'PERMISSION_REVOKED_OR_CHANGED','Quyền quản trị Đồng bộ đã bị chặn. Vui lòng kiểm tra lại quyền.');
    const url=new URL(request.path,'https://mock.local'),path=url.pathname.slice(SYNC_BASE.length),q=url.searchParams;
    const response=(data:unknown,status=200,extra:Record<string,string>={}):ApiResponse<T>=>({data:structuredClone(data) as T,status,headers:{...this.auth.headers(actor),...extra}});
    if(request.method==='GET'&&path==='/trang-thai')return response(this.overview());
    if(request.method==='GET'&&path.startsWith('/goi/')){const group=this.data.groups.find(g=>g.groupId===decodeURIComponent(path.slice(5)));if(!group)fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy gói đồng bộ.');return response(this.groupView(group!));}
    if(request.method==='GET'&&path==='/lich-su'){
      const size=Number(q.get('size')??20),page=Number(q.get('page')??0),status=q.get('status');
      if(!Number.isInteger(size)||size<1||size>100||!Number.isInteger(page)||page<0||status&&!['RUNNING','SUCCESS','FAILED','INTERRUPTED'].includes(status))fail(400,'VALIDATION_ERROR','Bộ lọc hoặc phân trang không hợp lệ.');
      const rows=this.data.history.filter(h=>(!q.get('resourceCode')||h.resourceCode===q.get('resourceCode'))&&(!q.get('groupId')||h.groupId===q.get('groupId'))&&(!status||h.status===status));
      return response({items:rows.slice(page*size,(page+1)*size),page:{number:page,size,totalElements:rows.length,totalPages:Math.ceil(rows.length/size)},allowedActions:[],meta:{moduleCode:'CTSV'}});
    }
    const body=(request.body??{}) as Record<string,unknown>;
    if(request.method==='POST'&&path==='/mo-phong'){
      if(!['RECOVERY','EPOCH_CHANGED','INTERRUPTED'].includes(String(body.scenario)))fail(400,'VALIDATION_ERROR','Kịch bản không hợp lệ.');
      if(this.data.groups.some(g=>g.status==='RUNNING'))fail(409,'SYNC_SCOPE_BUSY','Chờ các gói kết thúc trước khi đổi nguồn giả lập.');
      this.data.scenario=body.scenario as Scenario;this.save();return response(this.overview());
    }
    if((request.method==='GET'&&path==='/ke-hoach')||(request.method==='POST'&&path==='/goi')) {
      const scope=String(request.method==='GET'?q.get('scope'):body.scope),resourceCode=(request.method==='GET'?q.get('resourceCode'):body.resourceCode) as string|undefined,retry=(request.method==='GET'?q.get('retryOfGroupId'):body.retryOfGroupId) as string|undefined;
      if(!['DRL','ALL','SINGLE'].includes(scope)||scope==='SINGLE'&&!retry&&!RESOURCES.some(r=>r.resourceCode===resourceCode)||retry&&typeof retry!=='string')fail(400,'VALIDATION_ERROR','Phạm vi đồng bộ không hợp lệ.');
      if(request.method==='GET')return response(this.plan(scope as Scope,resourceCode,retry));
      if(this.closed)fail(503,'SYNC_WORKER_UNAVAILABLE','Worker mẫu đã đóng.');
      if(body.mode!=='auto')fail(400,'VALIDATION_ERROR','Chỉ hỗ trợ chế độ auto; không cho ép checkpoint hoặc trạng thái.');
      const key=readHeader(request.headers??{},'idempotency-key');if(!key||!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(key))fail(400,'VALIDATION_ERROR','Idempotency-Key phải là UUID v4 chữ thường.');
      const fingerprint=JSON.stringify([scope,resourceCode??null,retry??null,body.mode,body.planToken??null]),receiptKey=actor+':'+key,receipt=this.data.receipts[receiptKey];
      if(receipt){if(receipt.fingerprint!==fingerprint)fail(409,'IDEMPOTENCY_KEY_REUSED','Khóa đã dùng với nội dung khác.');return response(this.groupView(this.data.groups.find(g=>g.groupId===receipt.groupId)!),202,{'idempotency-replayed':'true'});}
      if(retry&&!this.data.groups.some(g=>g.groupId===retry))fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy gói cần phục hồi.');
      if(retry&&this.data.groups.find(g=>g.groupId===retry)?.scope!==scope)fail(400,'VALIDATION_ERROR','Phạm vi phải khớp gói cần phục hồi.');
      const plan=this.plan(scope as Scope,resourceCode,retry);
      if(scope==='SINGLE'&&!retry&&this.busy(this.ancestors(resourceCode!)))fail(409,'SYNC_PARENT_NOT_READY','Tài nguyên cha trực tiếp hoặc gián tiếp đang đồng bộ.');
      if(this.drlReaders>0&&plan.resources.some(r=>DRL_CODES.includes(r.resourceCode)))fail(409,'SYNC_SCOPE_BUSY','Một thao tác ĐRL đang giữ phạm vi đọc. Thử lại khi thao tác hoàn tất.');
      if(this.conflicts(plan.resources.map(r=>r.resourceCode)))fail(409,'SYNC_SCOPE_BUSY','Phạm vi đang được một gói khác giữ đến khi kết thúc.');
      if(!plan.allowedActions.includes('run'))fail(409,scope==='SINGLE'?'SYNC_PARENT_NOT_READY':'SYNC_NOTHING_TO_RETRY',plan.blockingReasons.join(' '));
      if(body.planToken!==undefined&&body.planToken!==plan.planToken)fail(409,'SYNC_PLAN_CHANGED','Kế hoạch đã thay đổi. Đọc lại và xác nhận kế hoạch mới.');
      const group: SyncGroup={groupId:crypto.randomUUID(),sourceSystem:'DAO_TAO_DEMO',startedByUserId:actor,mode:'auto',scope:scope as Scope,retryOfGroupId:retry??null,status:'RUNNING',startedAt:this.now(),endedAt:null,items:plan.resources.map(r=>({resourceCode:r.resourceCode,status:'WAITING',mode:r.mode,runId:null,issue:null})),allowedActions:[]};
      this.data.groups.unshift(group);this.data.receipts[receiptKey]={fingerprint,groupId:group.groupId};this.save();this.schedule(group,()=>this.beginNext(group));return response(this.groupView(group),202,{'idempotency-replayed':'false'});
    }
    return fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài nguyên đồng bộ.');
  }
}




export class DrlSourceUnavailable extends Error {errorCode:string;constructor(code:string,message:string){super(message);this.errorCode=code;}}

