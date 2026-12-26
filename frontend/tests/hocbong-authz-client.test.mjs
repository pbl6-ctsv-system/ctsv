import test from 'node:test';
import assert from 'node:assert/strict';
import {createHocBongClient} from '../src/features/hocbong/api/authz-client.mjs';
import {apiJson,downloadBlob,setDefaultAuthzHooks} from '../src/shared/api/http.ts';
import {ApiError} from '../src/shared/auth/auth-client.mjs';

test('HBTT multipart permits only the two exact signing upload routes and preserves file/key/ETag',async()=>{
 for(const kind of ['ky-bien-ban','ky-danh-sach']){
  const calls=[],form=new FormData();form.append('file',new Blob(['SYN PDF'],{type:'application/pdf'}),'syn.pdf');
  const wrapped=createHocBongClient({request:async(path,init)=>{calls.push({path,init});return Response.json({ok:true},{headers:{ETag:'"tt1"'}});}},transport);
  const path='/api/ctsv/hoc-bong/quan-ly/tai-tro/'+kind+'/8/tai-pdf';
  await wrapped.request(path,{method:'POST',headers:{Accept:'application/vnd.ctsv.hocbong.sponsored-minutes-signing-1+json','If-Match':'"tt0"','Idempotency-Key':'f1380000-1213-4000-8000-000000000001'},body:form});
  assert.equal(calls[0].path,path);assert.equal(calls[0].init.body,form);assert.equal(calls[0].init.headers['If-Match'],'"tt0"');
  for(const [wrong,method] of [[path,'GET'],[path.replace('/tai-pdf','/gan-tep'),'POST']])await assert.rejects(()=>wrapped.request(wrong,{method,body:form}));
  assert.equal(calls.length,1);
 }
});
const transport={apiJson,downloadBlob};
const legacy='/api/ctsv/hoc-bong/kkht/dot-xet';
const canonical='/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet';
test('HBAZ-F01 canonical transport preserves exact JSON, CAS and receipt headers',async()=>{
 const calls=[],body={id:'9007199254740993',amount:'10000000.0000000001',allowedActions:['round.update']};
 const client={request:async(path,options)=>{calls.push({path,options});return new Response(JSON.stringify(body),{status:201,headers:{'Content-Type':'application/json',ETag:'"v4"',Location:canonical+'/7','Idempotency-Replayed':'false','X-Authz-Revision':'c4-u1'}});}};
 const wrapped=createHocBongClient(client,transport),input={name:'Đợt SYN',amount:'10000000.0000000001'};
 const response=await wrapped.request(legacy,{method:'POST',headers:{'Content-Type':'application/json',Accept:'application/vnd.ctsv.hoc-bong.kkht.groups-1+json','If-Match':'"v3"','Idempotency-Key':'a0000000-0000-4000-8000-000000000001'},body:JSON.stringify(input)});
 assert.equal(calls[0].path,canonical);assert.deepEqual(JSON.parse(calls[0].options.body),input);
 assert.equal(calls[0].options.headers['If-Match'],'"v3"');assert.equal(response.status,201);
 assert.equal(response.headers.get('ETag'),'"v4"');assert.equal(response.headers.get('Idempotency-Replayed'),'false');assert.deepEqual(await response.json(),body);
});
test('HBAZ-F02 observes shared authz revision and error hooks',async(t)=>{
 const seen=[];const off=setDefaultAuthzHooks({onRevision:r=>seen.push(r),onReloadCapabilities:c=>seen.push(c)});t.after(off);
 const wrapped=createHocBongClient({request:async()=>new Response('{}',{headers:{'Content-Type':'application/json','X-Authz-Revision':'c5-u2'}})},transport);
 await wrapped.request(legacy);assert.deepEqual(seen,['c5-u2']);
 const error=new ApiError(403,'PERMISSION_REVOKED_OR_CHANGED',[],{authzAction:'RELOAD_CAPABILITIES',authzRevision:'c6-u3'});
 const denied=createHocBongClient({request:async()=>{throw error;}},transport);
 await assert.rejects(()=>denied.request(legacy),e=>e===error);assert.deepEqual(seen,['c5-u2','c6-u3','PERMISSION_REVOKED_OR_CHANGED']);
});
test('HBAZ-F03 authorized download preserves bytes and filename',async()=>{
 let path;const bytes=new Uint8Array([80,75,3,4,0,255]);
 const wrapped=createHocBongClient({request:async p=>{path=p;return new Response(bytes,{headers:{'Content-Type':'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet','Content-Disposition':'attachment; filename="hb-syn.xlsx"'}});}},transport);
 const response=await wrapped.request(legacy+'/7/ban-xuat/8/noi-dung',{headers:{Accept:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'}});
 assert.equal(path,canonical+'/7/ban-xuat/8/noi-dung');assert.deepEqual(new Uint8Array(await response.arrayBuffer()),bytes);assert.match(response.headers.get('Content-Disposition'),/hb-syn.xlsx/);
});
test('HBAZ-F04 refuses foreign and non-HB paths before authenticated transport',async()=>{
 let calls=0;const wrapped=createHocBongClient({request:async()=>{calls++;return new Response('{}');}},transport);
 for(const path of ['https://example.invalid/api/ctsv/hoc-bong','/api/ctsv/mghp/quan-ly/ho-so'])await assert.rejects(()=>wrapped.request(path));
 assert.equal(calls,0);
});
test('HBAZ-F05 preserves abort signal and never repeats an ambiguous POST',async()=>{
 const abort=new AbortController();let calls=0,signal;const error=new TypeError('synthetic lost ACK');
 const wrapped=createHocBongClient({request:async(_p,o)=>{calls++;signal=o.signal;throw error;}},transport);
 await assert.rejects(()=>wrapped.request(legacy,{method:'POST',signal:abort.signal,headers:{'Content-Type':'application/json'},body:'{}'}),e=>e===error);
 assert.equal(calls,1);assert.equal(signal,abort.signal);
});

test('HB083-T01 multipart uses shared authz hooks with exact FormData/boundary',async(t)=>{const seen=[],off=setDefaultAuthzHooks({onRevision:v=>seen.push(v)});t.after(off);let call;const data=new FormData();data.append('file',new Blob(['%PDF-1.7']),'SYN.pdf');const wrapped=createHocBongClient({request:async(p,o)=>{call={p,o};return Response.json({id:'7'},{headers:{'X-Authz-Revision':'v9'}});}},transport);await wrapped.request('/api/ctsv/hoc-bong/tep',{method:'POST',body:data,headers:{'Idempotency-Key':'key'}});assert.equal(call.p,'/api/ctsv/hoc-bong/quan-ly/tep');assert.equal(call.o.body,data);assert(!new Headers(call.o.headers).has('Content-Type'));assert.deepEqual(seen,['v9']);await assert.rejects(()=>wrapped.request(legacy,{method:'POST',body:data}));});
test('HB083-T02 no-op header passes through unchanged',async()=>{const wrapped=createHocBongClient({request:async()=>Response.json({id:'1'},{headers:{Unchanged:'true'}})},transport);assert.equal((await wrapped.request(legacy)).headers.get('Unchanged'),'true');});
