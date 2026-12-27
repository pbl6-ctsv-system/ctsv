import {managementRoundSelection} from '../filters/selection.mjs';
const ROOT='/api/ctsv/mghp';
const PLATFORM='/api/ctsv/nen-tang/quan-tri/ky-so/mghp';
const READ={'export-applications':['mghp.report.export'],policies:['mghp.config.read'],rounds:['mghp.round.read'],'public-rounds':['mghp.self.read'],applications:['mghp.self.read'],'staff-applications':['mghp.record.read'],inbox:['mghp.notification.read','mghp.self.read'],evaluations:['mghp.record.read'],benefits:['mghp.benefit.read'],'own-benefits':['mghp.self.read'],decisions:['mghp.decision.read'],publication:['mghp.decision.read'],statistics:['mghp.report.read'],'result-reports':['mghp.report.summary','mghp.report.read'],evidence:['mghp.record.read'],'own-evidence':['mghp.self.read'],backpay:['mghp.backpay.read'],signing:['mghp.signing.read'],'signing-support':['ctsv.signing.support'],'own-results':['mghp.self.read']};
const WRITE={policies:'mghp.config.manage',rounds:'mghp.round.manage',applications:'mghp.self.interact','staff-applications':'mghp.record.review',evaluations:'mghp.record.review',benefits:'mghp.benefit.review',decisions:'mghp.decision.manage',publication:'mghp.decision.publish',evidence:'mghp.record.adjust','own-evidence':'mghp.self.interact',backpay:'mghp.backpay.manage',signing:'mghp.signing.prepare','signing-support':'ctsv.signing.support'};

/** UI projection of the real bootstrap snapshot. It never probes legacy role endpoints. */
export function mghpAccess(client){return client.mghpCapabilities??Object.freeze({canRead:false,canManage:false,canSign:false,canPrepare:false,student:false});}

export function createMghpClient(client,context,{apiJson,downloadBlob}){
 const permissions=new Set(context.permissions??[]),personal=context.scope==='CA_NHAN',platform=context.scope==='PLATFORM';
 const base=ROOT+(personal?'/ca-nhan':'/quan-ly');
 const capabilities=Object.freeze({canRead:(READ[context.view]??[]).some(p=>permissions.has(p)),canManage:permissions.has(WRITE[context.view]),canSign:!platform&&!personal&&permissions.has('mghp.signing.sign'),canPrepare:!platform&&!personal&&permissions.has('mghp.signing.prepare'),canExport:permissions.has('mghp.report.export'),canUpload:permissions.has(personal?'ctsv.files.uploadEvidence':'ctsv.files.uploadDocument'),student:personal});
 const operations=new WeakMap();
 function url(path){
  if(typeof path!=='string'||!path.startsWith('/')||path.startsWith('//')||/[\\\r\n]/.test(path))throw new Error('Đường dẫn MGHP không hợp lệ.');
  if(path==='/api/xac-thuc/toi'||/^\/api\/ctsv\/nen-tang\/hoc-ky\/[1-9]\d*$/.test(path)||path.startsWith('/api/ctsv/nen-tang/danh-muc?')||/^\/api\/ctsv\/nen-tang\/qua-trinh-hoc\/[1-9]\d*\/lich-su$/.test(path))return path;
  if(path===ROOT+'/quan-tri-ky'||path.startsWith(ROOT+'/quan-tri-ky/')){if(!platform)throw new Error('Không thuộc khu vực hỗ trợ ký số.');return PLATFORM+path.slice((ROOT+'/quan-tri-ky').length);}
  if(path===PLATFORM||path.startsWith(PLATFORM+'/')){if(!platform)throw new Error('Không thuộc khu vực hỗ trợ ký số.');return path;}
  if(platform)throw new Error('Khu vực quản trị không cung cấp quyền nghiệp vụ MGHP.');
  if(path===ROOT+'/quan-ly'||path.startsWith(ROOT+'/quan-ly/')||path===ROOT+'/ca-nhan'||path.startsWith(ROOT+'/ca-nhan/')){if(!(path===base||path.startsWith(base+'/')))throw new Error('Sai khu vực thao tác MGHP.');return path;}
  if(path===ROOT||path.startsWith(ROOT+'/'))return base+path.slice(ROOT.length);
  if(path==='/api/cong-sinh-vien/toi'||path.startsWith('/api/cong-sinh-vien/toi/')){if(!personal)throw new Error('Chỉ dùng trong khu vực cá nhân.');return base+'/cong-sinh-vien'+path.slice('/api/cong-sinh-vien/toi'.length);}
  if(path.startsWith('/api/ctsv/tep/'))return base+path.slice('/api/ctsv'.length);
  if(path==='/api/ctsv/toi/thong-bao'||path.startsWith('/api/ctsv/toi/thong-bao?')||path.startsWith('/api/ctsv/toi/thong-bao/'))return base+path.slice('/api/ctsv'.length);
  if(/^\/api\/ctsv\/(phien-ban-van-ban|yeu-cau-ky|buoc-ky|can-cu-gui-ky|tai-lieu-ky)([/?]|$)/.test(path)){if(personal)throw new Error('Không thuộc khu vực tài liệu ký.');return base+path.slice('/api/ctsv'.length);}
  throw new Error('Đường dẫn không thuộc chức năng MGHP.');
 }
 return {...client,mghpRoundSelection:personal||platform?null:managementRoundSelection(client),mghpCapabilities:capabilities,request:async(path,init={})=>{
  const target=url(path),method=init.method??'GET';
  const multipart=typeof FormData!=='undefined'&&init.body instanceof FormData?init.body:null;
  if(multipart&&(method!=='POST'||!new RegExp('^'+ROOT+'/(ca-nhan/tep/minh-chung|quan-ly/tep/van-ban)$').test(target)))throw new Error('Yêu cầu tải PDF không hợp lệ.');
  const inputHeaders=new Headers(init.headers);let receivedHeaders=new Headers();
  if(multipart&&!inputHeaders.has('Idempotency-Key')){if(!operations.has(multipart))operations.set(multipart,crypto.randomUUID());inputHeaders.set('Idempotency-Key',operations.get(multipart));}
  const observed={...client,request:async(p,o)=>{const response=await client.request(p,multipart?{...o,body:multipart}:o);receivedHeaders=new Headers(response.headers);return response;}};
  const headers=Object.fromEntries(inputHeaders.entries()),accept=inputHeaders.get('Accept')??'';
  if(method==='GET'&&(accept.includes('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')||accept==='application/pdf'||/\/noi-dung(?:\?|$)|\/lan-xuat\/[1-9]\d*\/tep(?:\?|$)/.test(target))){
   const value=await downloadBlob(observed,target,{headers,signal:init.signal});const out=new Headers(receivedHeaders);out.delete('Content-Length');return new Response(value.blob,{status:200,headers:out});
  }
  const ifMatch=inputHeaders.get('If-Match')??undefined,idempotencyKey=inputHeaders.get('Idempotency-Key')??undefined;
  delete headers['if-match'];delete headers['idempotency-key'];delete headers['content-type'];
  let body;if(!multipart&&init.body!=null){if(typeof init.body!=='string')throw new Error('Dữ liệu JSON không hợp lệ.');body=JSON.parse(init.body);}
  const value=await apiJson(observed,target,{method,headers,body,ifMatch,idempotencyKey,signal:init.signal});
  const out=new Headers(receivedHeaders);out.delete('Content-Length');return new Response(value.status===204?null:JSON.stringify(value.data),{status:value.status,headers:out});
 }};
}
