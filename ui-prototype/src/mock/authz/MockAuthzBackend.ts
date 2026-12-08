import { ApiError, readHeader, validateReason } from '../../shared/api/ApiClient.ts';
import type { ApiRequest, ApiResponse, ProblemDetail } from '../../shared/api/ApiClient.ts';
import type { GrantModuleCode, RoleCode } from '../../features/authz-admin/types.ts';
import { AuthzState } from './State.ts';
import type { Grant } from './State.ts';
import { ROLES, SUBSYSTEMS } from './catalogue.ts';
export const ADMIN_BASE = '/api/ctsv/nen-tang/quan-tri/phan-quyen';
type Context = { actor: string; request: ApiRequest; url: URL; fail: (status: number, code: string, message: string, field?: string) => never };
type Receipt = { command: string; hash?: string; response?: ApiResponse<unknown>; error?: ProblemDetail };
function canonical(value: unknown): string {
  if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']';
  if (value !== null && typeof value === 'object') return '{' + Object.entries(value).sort(([a],[b]) => a.localeCompare(b)).map(([k,v]) => JSON.stringify(k) + ':' + canonical(v)).join(',') + '}';
  return JSON.stringify(value) ?? 'null';
}
export class MockAuthzBackend {
  readonly state: AuthzState;
  private receipts = new Map<string, Receipt>();
  constructor(clock?: () => number) { this.state = new AuthzState(clock); }
  headers(actor: string): Record<string,string> { return { 'cache-control': 'no-store, private', vary: 'Authorization', 'x-authz-revision': this.state.revision(actor) }; }
  fail(actor: string, path: string, status: number, errorCode: string, detail: string, field?: string): never {
    throw new ApiError({ type: `https://ctsv.dut.udn.vn/errors/${errorCode.toLowerCase().replaceAll('_','-')}`, title: detail, status, detail,
      instance: path, errorCode, authzAction: status===401 || errorCode==='ACCOUNT_DISABLED' ? 'RELOGIN' : ['PERMISSION_REVOKED_OR_CHANGED','FEATURE_DISABLED_BY_KILLSWITCH'].includes(errorCode) ? 'RELOAD_CAPABILITIES' : 'NONE', traceId: crypto.randomUUID(), timestamp: new Date(this.state.clock()).toISOString(),
      ...([400,422].includes(status) ? { errors:[{ field:field ?? 'request',message:detail,code:errorCode }] } : {}) }, this.headers(actor));
  }
  private requireAdmin(ctx: Context) {
    const user=this.state.users.find(u=>u.userId===ctx.actor);
    if (!user) ctx.fail(401,'TOKEN_MISSING','Phiên đăng nhập không hợp lệ.');
    if (!user.active) ctx.fail(403,'ACCOUNT_DISABLED','Tài khoản đã bị vô hiệu hóa.');
    if (!user.hasCtsvAccess) ctx.fail(403,'CTSV_ACCESS_DENIED','Tài khoản chưa có quyền cổng CTSV.');
    if (!this.state.effective(ctx.actor).platformPermissions.includes('ctsv.roles.manage')) {
      const previouslyGranted=this.state.grants.some(g=>g.userId===ctx.actor && g.roleCode==='admin_ctsv' && g.moduleCode==='CTSV' && Date.parse(g.effectiveFrom)<=this.state.clock());
      ctx.fail(403,previouslyGranted?'PERMISSION_REVOKED_OR_CHANGED':'PERMISSION_DENIED',previouslyGranted?'Quyền quản trị vừa bị thu hồi hoặc đã hết hiệu lực.':'Bạn chưa có quyền quản trị phân quyền.');
    }
  }
  private response(data: unknown, ctx: Context, etag?: string, status = 200): ApiResponse<unknown> {
    return { data: structuredClone(data), status, headers: { ...this.headers(ctx.actor), ...(etag ? { etag } : {}) } };
  }
  private object(ctx: Context): Record<string,unknown> {
    const body = ctx.request.body;
    if (!body || typeof body !== 'object' || Array.isArray(body)) ctx.fail(400,'VALIDATION_ERROR','Dữ liệu gửi lên không hợp lệ.');
    return body as Record<string,unknown>;
  }
  private reason(ctx: Context, body: Record<string,unknown>): string {
    if (typeof body.reason !== 'string' || validateReason(body.reason)) ctx.fail(400,'VALIDATION_ERROR','Lý do phải có từ 5 đến 500 ký tự.','reason');
    return body.reason.trim();
  }
  private match(ctx: Context, etag: string) {
    const supplied = readHeader(ctx.request.headers ?? {},'if-match');
    if (supplied === undefined) ctx.fail(428,'PRECONDITION_REQUIRED','Thiếu phiên bản dữ liệu. Hãy tải lại bản mới nhất.');
    if (!/^"[^"\s]+"$/.test(supplied)) ctx.fail(400,'INVALID_PRECONDITION_HEADER','If-Match phải là ETag mạnh có dấu ngoặc kép.');
    if (supplied !== etag) ctx.fail(412,'ETAG_MISMATCH','Dữ liệu đã được người khác cập nhật. Hãy tải lại bản mới nhất.');
  }
  private date(ctx: Context, value: unknown, field: string): string {
    if (typeof value !== 'string' || !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,3})?Z$/.test(value) || !Number.isFinite(Date.parse(value)) || new Date(value).toISOString().slice(0,19)!==value.slice(0,19)) ctx.fail(400,'VALIDATION_ERROR','Ngày giờ phải là thời điểm UTC hợp lệ.',field);
    return new Date(value).toISOString();
  }
  private codes(ctx: Context, value: unknown, field: string, role: RoleCode, module: GrantModuleCode): string[] {
    if (!Array.isArray(value) || value.some(v => typeof v !== 'string')) ctx.fail(400,'VALIDATION_ERROR','Danh sách mã quyền không hợp lệ.',field);
    const codes = [...new Set(value as string[])]; const ceiling = this.state.ceiling(role,module);
    if (codes.some(code => !ceiling.some(b => b.permissionCode === code))) ctx.fail(422,'SCOPE_CEILING_VIOLATION','Quyền được chọn nằm ngoài trần của vai trò và phân hệ.',field);
    return codes;
  }
  private pair(ctx: Context, role: string, module: string, direct = false): { role: RoleCode; module: GrantModuleCode } {
    const metadata = ROLES.find(r => r.code === role);
    if (!metadata || (direct && !metadata.direct) || !(role === 'admin_ctsv' ? module === 'CTSV' : SUBSYSTEMS.includes(module as GrantModuleCode))) ctx.fail(422,'SCOPE_CEILING_VIOLATION','Vai trò không áp dụng cho phân hệ đã chọn.','roleCode');
    return { role: role as RoleCode, module: module as GrantModuleCode };
  }
  private overlap(ctx: Context, next: Grant) {
    const from = Date.parse(next.effectiveFrom), to = next.effectiveTo === null ? Infinity : Date.parse(next.effectiveTo);
    if (from >= to) return;
    if (this.state.grants.some(g => g.grantId !== next.grantId && g.userId === next.userId && g.moduleCode === next.moduleCode &&
      Date.parse(g.effectiveFrom) < (g.effectiveTo === null ? Infinity : Date.parse(g.effectiveTo)) && Date.parse(g.effectiveFrom) < to && from < (g.effectiveTo === null ? Infinity : Date.parse(g.effectiveTo)))) ctx.fail(409,'GRANT_TIME_OVERLAP','Đã có lượt cấp quyền trùng khoảng hiệu lực trên phân hệ này.');
  }
  private dates(ctx: Context, grant: Grant) {
    if (grant.effectiveTo !== null && (Date.parse(grant.effectiveFrom) >= Date.parse(grant.effectiveTo) || Date.parse(grant.effectiveTo) <= this.state.clock())) ctx.fail(400,'VALIDATION_ERROR','Ngày kết thúc phải sau ngày bắt đầu và sau thời điểm hiện tại.','effectiveTo');
  }
  private protectAdmin(ctx: Context, previous: Grant, next: Grant) {
    if (previous.roleCode !== 'admin_ctsv') return;
    const losesContinuity = next.effectiveTo !== null || Date.parse(next.effectiveFrom) > this.state.clock();
    if (!losesContinuity) return;
    if (previous.userId === ctx.actor) ctx.fail(409,'SELF_LOCKOUT_FORBIDDEN','Bạn không thể tự thu hồi, đặt hạn hoặc đẩy quyền quản trị của mình sang tương lai.');
    const hasPerpetual = this.state.grants.some(g => g.grantId !== previous.grantId && g.roleCode === 'admin_ctsv' && g.moduleCode === 'CTSV' && g.effectiveTo === null && this.state.status(g) === 'ACTIVE' &&
      this.state.users.some(u => u.userId === g.userId && u.active && u.hasCtsvAccess) && this.state.resolve(g.roleCode,g.moduleCode,g.deniedPermissionCodes).includes('ctsv.roles.manage'));
    if (!hasPerpetual) ctx.fail(409,'LAST_ADMIN_PROTECTED','Phải giữ ít nhất một quản trị viên đang hoạt động có quyền vô thời hạn.');
  }
  private audit(ctx: Context, type: string, target: string, action: string, before: unknown, after: unknown, reason: string) {
    this.state.audits.unshift({ id: String(this.state.audits.length + 1), actorUserId:ctx.actor,targetType:type,targetId:target,action,
      beforeSnapshot:structuredClone(before),afterSnapshot:structuredClone(after),reason,correlationId:crypto.randomUUID(),createdAt:new Date(this.state.clock()).toISOString() });
  }
  private bumpUser(user: string) { this.state.userVersions.set(user,(this.state.userVersions.get(user) ?? 0)+1); }
  private collection<T>(items: T[], ctx: Context, allowedActions: string[] = []) {
    const q=ctx.url.searchParams;const size=Number(q.get('size') ?? 20),page=Number(q.get('page') ?? 0);
    if (!Number.isInteger(size) || size<1 || size>100 || !Number.isInteger(page) || page<0 || q.has('cursor')) ctx.fail(400,'VALIDATION_ERROR','Phân trang không hợp lệ; mỗi trang tối đa 100 bản ghi.');
    const sort=q.get('sort');let sorted=[...items];
    if (sort) {
      const [field,direction='asc',extra]=sort.split(',');
      if (extra || !['grantId','username','displayName','userId','createdAt','id','roleCode','moduleCode'].includes(field) || !['asc','desc'].includes(direction)) ctx.fail(400,'VALIDATION_ERROR','Trường sắp xếp không hợp lệ.','sort');
      sorted.sort((a,b) => String((a as Record<string,unknown>)[field] ?? '').localeCompare(String((b as Record<string,unknown>)[field] ?? '')) * (direction==='asc'?1:-1));
    }
    return { items:sorted.slice(page*size,(page+1)*size),page:{number:page,size,totalElements:items.length,totalPages:Math.ceil(items.length/size)},allowedActions,meta:{moduleCode:'CTSV'} };
  }
  async request<T>(actor: string, request: ApiRequest): Promise<ApiResponse<T>> {
    request.signal?.throwIfAborted();
    const url=new URL(request.path,'https://mock.invalid'),path=url.pathname.slice(ADMIN_BASE.length);
    const ctx:Context={actor,request,url,fail:(status,code,message,field)=>this.fail(actor,request.path,status,code,message,field)};
    this.requireAdmin(ctx);
    if (url.searchParams.has('size') && (!/^\d+$/.test(url.searchParams.get('size')!) || Number(url.searchParams.get('size'))<1 || Number(url.searchParams.get('size'))>100)) ctx.fail(400,'VALIDATION_ERROR','Mỗi trang tối đa 100 bản ghi.','size');
    let response:ApiResponse<unknown>;
    if (path==='/cap-quyen' && request.method==='POST') response=await this.create(ctx);
    else if (/^\/cap-quyen\/[^/]+(?:\/ngoai-le-chan|\/thu-hoi)?$/.test(path)) response=this.grant(ctx,path);
    else if (/^\/vai-tro\/[^/]+\/phan-he\/[^/]+\/quyen$/.test(path)) response=this.template(ctx,path);
    else if (/^\/(?:vai-tro|quyen)\/[^/]+\/trang-thai$/.test(path) && request.method==='PATCH') response=this.toggle(ctx,path);
    else if (request.method==='GET') response=this.read(ctx,path);
    else ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài nguyên.');
    return response as ApiResponse<T>;
  }
  private read(ctx:Context,path:string):ApiResponse<unknown> {
    const s=this.state,q=ctx.url.searchParams,keyword=(q.get('keyword') ?? '').trim().toLocaleLowerCase('vi');
    if (path==='/vai-tro') return this.response(s.roleDtos(),ctx);
    if (path==='/nguoi-dung') return this.response(this.collection(s.users.filter(u=>!keyword || `${u.username} ${u.displayName}`.toLocaleLowerCase('vi').includes(keyword)),ctx),ctx);
    if (path==='/cap-quyen') {
      if (q.has('status') && !['ACTIVE','SCHEDULED','ENDED'].includes(q.get('status')!)) ctx.fail(400,'VALIDATION_ERROR','Trạng thái hiệu lực không hợp lệ.','status');
      const rows=s.grants.map(g=>s.grantDto(g)).filter(g=>(!q.get('userId')||g.userId===q.get('userId')) && (!q.get('roleCode')||g.roleCode===q.get('roleCode')) && (!q.get('moduleCode')||g.moduleCode===q.get('moduleCode')) && (!q.get('status')||g.effectiveBreakdown.grantStatus===q.get('status')) && (!keyword||`${g.username} ${g.displayName} ${g.grantId}`.toLocaleLowerCase('vi').includes(keyword)));
      return this.response(this.collection(rows,ctx,['create']),ctx);
    }
    const effective=/^\/nguoi-dung\/([^/]+)\/hieu-luc$/.exec(path);
    if (effective) { if (!s.users.some(u=>u.userId===effective[1])) ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài khoản.');return this.response(s.effective(effective[1]),ctx); }
    if (path==='/quyen') {
      const rows=s.permissionDtos().filter(p=>(!q.get('moduleCode')||p.moduleCode===q.get('moduleCode')) && (!q.get('active')||String(p.active)===q.get('active')) && (!q.get('applicableModuleCode')||s.bindings.some(b=>b.permissionCode===p.permissionCode && b.moduleCode===q.get('applicableModuleCode') && (!q.get('requiredScope')||b.requiredScope===q.get('requiredScope')))) && (!q.get('requiredScope')||p.supportedScopes.includes(q.get('requiredScope')!)));
      return this.response(rows,ctx);
    }
    if (path==='/nhat-ky') {
      const from=q.get('from'),to=q.get('to');
      const b=to ? Date.parse(this.date(ctx,to,'to')) : s.clock(),a=from ? Date.parse(this.date(ctx,from,'from')) : b-90*86400000;
      if (a>b || b-a>90*86400000) ctx.fail(400,'VALIDATION_ERROR','Khoảng tra cứu phải đúng thứ tự và không quá 90 ngày.','to');
      return this.response(this.collection(s.audits.filter(e=>(!q.get('actorUserId')||e.actorUserId===q.get('actorUserId')) && (!q.get('targetType')||e.targetType===q.get('targetType')) && (!q.get('targetId')||e.targetId===q.get('targetId')) && Date.parse(e.createdAt)>=a && Date.parse(e.createdAt)<=b),ctx),ctx);
    }
    return ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài nguyên.');
  }
  private async create(ctx:Context):Promise<ApiResponse<unknown>> {
    const key=readHeader(ctx.request.headers ?? {},'idempotency-key');
    if (!key || !/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(key)) ctx.fail(400,'VALIDATION_ERROR','Cần Idempotency-Key dạng UUID v4 chữ thường.');
    const command=canonical({method:ctx.request.method,path:ctx.url.pathname,query:[...ctx.url.searchParams].sort(([a],[b])=>a.localeCompare(b)),body:ctx.request.body});
    const ledgerKey=`${ctx.actor}:POST:${ctx.url.pathname}:${key}`;const receipt=this.receipts.get(ledgerKey);
    if (receipt) {
      if (receipt.command!==command) ctx.fail(409,'IDEMPOTENCY_KEY_REUSED','Mã yêu cầu đã được dùng cho một nội dung khác.');
      if (receipt.error) throw new ApiError(receipt.error,{...this.headers(ctx.actor),'idempotency-replayed':'true'});
      if (!receipt.response) ctx.fail(409,'IDEMPOTENCY_IN_PROGRESS','Yêu cầu này đang được xử lý.');
      return {...structuredClone(receipt.response),headers:{...receipt.response.headers,...this.headers(ctx.actor),'idempotency-replayed':'true'}};
    }
    const entry:Receipt={command};this.receipts.set(ledgerKey,entry);
    try {
      entry.hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(command))),n=>n.toString(16).padStart(2,'0')).join('');
      ctx.request.signal?.throwIfAborted();
      // Recheck current authorization after the async digest, before committing the in-memory transaction.
      this.requireAdmin(ctx);
      const b=this.object(ctx),reason=this.reason(ctx,b),pair=this.pair(ctx,String(b.roleCode),String(b.moduleCode),true);
      const user=this.state.users.find(u=>u.userId===b.userId);
      if (!user) ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy tài khoản đích.');
      if (!user.active) ctx.fail(409,'TARGET_ACCOUNT_DISABLED','Tài khoản đích đã bị khóa mềm.');
      if (pair.role!=='admin_ctsv' && !user.staffId) ctx.fail(422,'STAFF_IDENTITY_REQUIRED','Vai trò nghiệp vụ yêu cầu tài khoản có định danh cán bộ.','userId');
      const denied=b.deniedPermissionCodes==null ? this.state.ceiling(pair.role,pair.module).filter(x=>x.defaultDenied).map(x=>x.permissionCode) : this.codes(ctx,b.deniedPermissionCodes,'deniedPermissionCodes',pair.role,pair.module);
      if (denied.includes('ctsv.roles.manage')) ctx.fail(409,'PROTECTED_PERMISSION_LOCKED','Không được bỏ tích quyền quản trị phân quyền.');
      const grant:Grant={grantId:String(this.state.nextGrant),userId:user.userId,roleCode:pair.role,moduleCode:pair.module,effectiveFrom:this.date(ctx,b.effectiveFrom,'effectiveFrom'),effectiveTo:b.effectiveTo==null ? null : this.date(ctx,b.effectiveTo,'effectiveTo'),deniedPermissionCodes:denied,version:1};
      this.dates(ctx,grant);this.overlap(ctx,grant);
      this.state.grants.push(grant);this.state.nextGrant++;this.bumpUser(grant.userId);
      const dto=this.state.grantDto(grant);this.audit(ctx,'GRANT',grant.grantId,'CREATE_GRANT',null,dto,reason);
      const response=this.response(dto,ctx,dto.etag,201);response.headers['idempotency-replayed']='false';entry.response=response;return response;
    } catch(error) {
      if (error instanceof ApiError && error.problem.status<500) entry.error=structuredClone(error.problem);else this.receipts.delete(ledgerKey);
      if (error instanceof ApiError) throw new ApiError(error.problem,{...error.headers,'idempotency-replayed':'false'});throw error;
    }
  }
  private grant(ctx:Context,path:string):ApiResponse<unknown> {
    const [, ,id,action]=path.split('/'),s=this.state,grant=s.grants.find(g=>g.grantId===id);
    if (!grant) ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy lượt cấp quyền.');
    if (ctx.request.method==='GET' && !action) return this.response(s.grantDto(grant),ctx,s.grantEtag(grant));
    if (!((!action && ctx.request.method==='PATCH') || (action==='thu-hoi' && ctx.request.method==='POST') || (action==='ngoai-le-chan' && ctx.request.method==='PUT'))) return ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy thao tác.');
    this.match(ctx,s.grantEtag(grant));const b=this.object(ctx),reason=this.reason(ctx,b);
    if (s.status(grant)==='ENDED') ctx.fail(409,'GRANT_ALREADY_ENDED','Lượt cấp đã kết thúc không thể mở lại; hãy tạo lượt cấp mới.');
    const next=structuredClone(grant),before=s.grantDto(grant);
    if (action==='ngoai-le-chan') {
      next.deniedPermissionCodes=this.codes(ctx,b.deniedPermissionCodes,'deniedPermissionCodes',grant.roleCode,grant.moduleCode);
      if (next.deniedPermissionCodes.includes('ctsv.roles.manage')) ctx.fail(409,'PROTECTED_PERMISSION_LOCKED','Không được bỏ tích quyền quản trị phân quyền.');
    } else if (action==='thu-hoi') next.effectiveTo=s.status(grant)==='SCHEDULED' ? grant.effectiveFrom : new Date(s.clock()).toISOString();
    else {
      if (b.clearEffectiveTo===true && b.effectiveTo!=null) ctx.fail(400,'VALIDATION_ERROR','Không gửi đồng thời không giới hạn và ngày kết thúc.','effectiveTo');
      if ('effectiveFrom' in b) { if (s.status(grant)==='ACTIVE') ctx.fail(409,'GRANT_ALREADY_ACTIVE','Không được đổi ngày bắt đầu của lượt đang hiệu lực.','effectiveFrom');next.effectiveFrom=this.date(ctx,b.effectiveFrom,'effectiveFrom'); }
      if (b.clearEffectiveTo===true) next.effectiveTo=null;
      else if ('effectiveTo' in b) next.effectiveTo=this.date(ctx,b.effectiveTo,'effectiveTo');
      this.dates(ctx,next);this.overlap(ctx,next);
    }
    if(action!=='ngoai-le-chan')this.protectAdmin(ctx,grant,next);
    next.version++;Object.assign(grant,next);this.bumpUser(grant.userId);
    const after=s.grantDto(grant);this.audit(ctx,'GRANT',id,action==='thu-hoi'?'REVOKE_GRANT':action==='ngoai-le-chan'?'UPDATE_DENY':'UPDATE_GRANT',before,after,reason);
    return this.response(after,ctx,after.etag);
  }
  private template(ctx:Context,path:string):ApiResponse<unknown> {
    const [, ,roleCode,,moduleCode]=path.split('/'),s=this.state,pair=this.pair(ctx,roleCode,moduleCode),role=s.roles.get(pair.role)!;
    const etag=()=>s.roleEtag(pair.role);
    const matrix=()=>s.ceiling(pair.role,pair.module).map(b=>({permissionCode:b.permissionCode,requiredScope:b.requiredScope,readOnly:b.readOnly,locked:b.locked,defaultDenied:b.defaultDenied,granted:role.templates[pair.module]?.includes(b.permissionCode) ?? false,permissionActive:s.permissions.get(b.permissionCode)?.active ?? false}));
    if (ctx.request.method==='GET') return this.response(matrix(),ctx,etag());
    if (ctx.request.method!=='PUT') return ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy thao tác.');
    this.match(ctx,etag());const b=this.object(ctx),reason=this.reason(ctx,b),codes=this.codes(ctx,b.permissionCodes,'permissionCodes',pair.role,pair.module);
    if (s.ceiling(pair.role,pair.module).some(p=>p.locked && !codes.includes(p.permissionCode))) ctx.fail(409,'PROTECTED_PERMISSION_LOCKED','Không được gỡ quyền quản trị phân quyền bắt buộc.');
    const before=matrix();role.templates[pair.module]=codes;role.version++;s.catalogVersion++;
    this.audit(ctx,'ROLE_TEMPLATE',`${pair.role}/${pair.module}`,'UPDATE_TEMPLATE',before,matrix(),reason);
    return this.response(matrix(),ctx,etag());
  }
  private toggle(ctx:Context,path:string):ApiResponse<unknown> {
    const [,kind,id]=path.split('/'),s=this.state,isRole=kind==='vai-tro';
    const item=isRole ? s.roleDtos().find(r=>r.roleCode===id) : s.permissionDtos().find(p=>p.permissionCode===id);
    if (!item) ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy vai trò hoặc mã quyền.');
    this.match(ctx,item.etag);const b=this.object(ctx),reason=this.reason(ctx,b);
    if (typeof b.active!=='boolean') ctx.fail(400,'VALIDATION_ERROR','Trạng thái bật/tắt không hợp lệ.','active');
    if (item.protected && !b.active) ctx.fail(409,isRole?'PROTECTED_ROLE_LOCKED':'PROTECTED_PERMISSION_LOCKED','Không thể tắt mục quản trị được bảo vệ.');
    const target=isRole ? s.roles.get(id as RoleCode)! : s.permissions.get(id)!;
    target.active=b.active;target.version++;s.catalogVersion++;
    const after=isRole ? s.roleDtos().find(r=>r.roleCode===id)! : s.permissionDtos().find(p=>p.permissionCode===id)!;
    this.audit(ctx,isRole?'ROLE':'PERMISSION',id,b.active?'ENABLE':'DISABLE',item,after,reason);
    return this.response(after,ctx,after.etag);
  }
}
