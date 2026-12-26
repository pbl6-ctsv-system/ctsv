const LEGACY='/api/ctsv/hoc-bong';
const MANAGEMENT=LEGACY+'/quan-ly';
/** Retains the existing feature API validators while every new request uses shared AUTHZ transport. */
export function createHocBongClient(client, {apiJson,downloadBlob}, {student=false}={}) {
 return {...client,request:async(path,init={})=>{
  const profile=path==='/api/xac-thuc/toi'&&(init.method??'GET')==='GET';
  if(typeof path!=='string'||!profile&&!(path===LEGACY||path.startsWith(LEGACY+'/')))throw new Error('Đường dẫn Học bổng không hợp lệ.');
  const publicRead=(init.method??'GET')==='GET'&&/^\/api\/ctsv\/hoc-bong\/kkht\/ket-qua-cong-bo(?:\?|$|\/[1-9][0-9]*(?:\/noi-dung)?$)/.test(path);
  const personal=path.startsWith(LEGACY+'/ca-nhan/');
  if(personal&&!student)throw new Error('Khu vực Học bổng cá nhân không phù hợp.');
  const url=profile||personal?path:publicRead&&student?LEGACY+'/ca-nhan'+path.slice(LEGACY.length):path===MANAGEMENT||path.startsWith(MANAGEMENT+'/')||path.startsWith(MANAGEMENT+'?')?path:MANAGEMENT+path.slice(LEGACY.length);
  const multipart=typeof FormData!=='undefined'&&init.body instanceof FormData?init.body:null;
  if(multipart&&(!(url===MANAGEMENT+'/tep'||student&&url===LEGACY+'/ca-nhan/tai-tro/tep'||new RegExp('^'+MANAGEMENT+'/kkht/ky-danh-sach/[1-9][0-9]*/tai-len$').test(url)||new RegExp('^'+MANAGEMENT+'/tai-tro/(?:ky-bien-ban|ky-danh-sach)/[1-9][0-9]*/tai-pdf$').test(url))||init.method!=='POST'))throw new Error('Dữ liệu tải PDF Học bổng không hợp lệ.');
  let receivedHeaders=new Headers();
  const observed={...client,request:async(p,o)=>{const response=await client.request(p,multipart?{...o,body:multipart}:o);receivedHeaders=new Headers(response.headers);return response;}};
  const inputHeaders=new Headers(init.headers),accept=inputHeaders.get('Accept')??'';
  const headers=Object.fromEntries(inputHeaders.entries());
  if(accept.includes('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')||accept==='application/pdf'){
   const value=await downloadBlob(observed,url,{headers,signal:init.signal});
   const responseHeaders=new Headers({'Content-Type':receivedHeaders.get('Content-Type')??value.contentType,'Content-Disposition':receivedHeaders.get('Content-Disposition')??`attachment; filename*=UTF-8''${encodeURIComponent(value.filename)}`});
   if(value.etag)responseHeaders.set('ETag',value.etag);
   if(value.authzRevision)responseHeaders.set('X-Authz-Revision',value.authzRevision);
   return new Response(value.blob,{status:200,headers:responseHeaders});
  }
  const ifMatch=inputHeaders.get('If-Match')??undefined,idempotencyKey=inputHeaders.get('Idempotency-Key')??undefined;
  delete headers['if-match'];delete headers['idempotency-key'];delete headers['content-type'];
  let body;
  if(!multipart&&init.body!==undefined&&init.body!==null){
   if(typeof init.body!=='string')throw new Error('Dữ liệu JSON Học bổng không hợp lệ.');
   body=JSON.parse(init.body);
  }
  const value=await apiJson(observed,url,{method:init.method??'GET',headers,body,ifMatch,idempotencyKey,signal:init.signal});
  const responseHeaders=new Headers({'Content-Type':receivedHeaders.get('Content-Type')??'application/json'});
  if(value.etag)responseHeaders.set('ETag',value.etag);
  if(receivedHeaders.has('Unchanged'))responseHeaders.set('Unchanged',receivedHeaders.get('Unchanged'));
  if(value.location)responseHeaders.set('Location',value.location);
  if(value.authzRevision)responseHeaders.set('X-Authz-Revision',value.authzRevision);
  if(value.idempotencyReplayed!==null)responseHeaders.set('Idempotency-Replayed',String(value.idempotencyReplayed));
  return new Response(value.status===204?null:JSON.stringify(value.data),{status:value.status,headers:responseHeaders});
 }};
}
