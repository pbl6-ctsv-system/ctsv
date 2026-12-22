import test from 'node:test';
import assert from 'node:assert/strict';
import {createMghpClient,mghpAccess} from '../src/features/mghp/api/authz-client.mjs';
import {apiJson,downloadBlob,setDefaultAuthzHooks} from '../src/shared/api/http.ts';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
const transport={apiJson,downloadBlob};
const management={scope:'QUAN_LY',permissions:['mghp.record.read','mghp.record.review'],view:'staff-applications'};
test('MGHP AUTHZ transport selects the explicit area and retains CAS headers',async()=>{
 const calls=[];const raw={request:async(path,options)=>{calls.push({path,options});return new Response('{"id":"9007199254740993"}',{headers:{ETag:'"v4"','X-Authz-Revision':'c3-u2'}});}};
 const client=createMghpClient(raw,management,transport);
 const response=await client.request('/api/ctsv/mghp/ho-so/1/ket-luan',{method:'POST',headers:{'Content-Type':'application/json','If-Match':'"v3"'},body:'{"result":"approved"}'});
 assert.equal(calls[0].path,'/api/ctsv/mghp/quan-ly/ho-so/1/ket-luan');assert.equal(calls[0].options.headers['If-Match'],'"v3"');assert.equal(response.headers.get('ETag'),'"v4"');assert.equal((await response.json()).id,'9007199254740993');
});
test('Student cannot select a management area or another module through the adapter',async()=>{
 let calls=0;const client=createMghpClient({request:async()=>{calls++;return new Response('{}');}},{scope:'CA_NHAN',permissions:['mghp.self.read'],view:'applications'},transport);
 for(const path of ['/api/ctsv/mghp/quan-ly/ho-so','/api/ctsv/hoc-bong/quan-ly','https://example.invalid','/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co'])await assert.rejects(()=>client.request(path));
 assert.equal(calls,0);
});
test('Portal and inbox use the personal prefix; no role or permission probe is sent',async()=>{
 const paths=[];const client=createMghpClient({request:async path=>{paths.push(path);return new Response('{}');}},{scope:'CA_NHAN',permissions:['mghp.self.read'],view:'own-results'},transport);
 assert.equal(mghpAccess(client).canRead,true);assert.equal(paths.length,0);
 await client.request('/api/cong-sinh-vien/toi/ket-qua-mghp');await client.request('/api/ctsv/toi/thong-bao');
 assert.deepEqual(paths,['/api/ctsv/mghp/ca-nhan/cong-sinh-vien/ket-qua-mghp','/api/ctsv/mghp/ca-nhan/toi/thong-bao']);
 await assert.rejects(()=>client.request('/api/ctsv/nen-tang/toi/quyen-giao-dien'));
});
test('Admin support permission never provides a business or signing capability',async()=>{
 const paths=[];const client=createMghpClient({request:async path=>{paths.push(path);return new Response('{}');}},{scope:'PLATFORM',permissions:['ctsv.signing.support'],view:'signing-support'},transport);
 assert.equal(mghpAccess(client).canRead,true);assert.equal(mghpAccess(client).canSign,false);
 await client.request('/api/ctsv/mghp/quan-tri-ky/su-co');assert.equal(paths[0],'/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co');
 await assert.rejects(()=>client.request('/api/ctsv/mghp/ho-so'));
});
test('PDF bytes and shared revision/revocation hooks remain intact',async(t)=>{
 const seen=[];const off=setDefaultAuthzHooks({onRevision:r=>seen.push(r),onReloadCapabilities:c=>seen.push(c)});t.after(off);
 const bytes=new Uint8Array([37,80,68,70,0,255]);const client=createMghpClient({request:async()=>new Response(bytes,{headers:{'Content-Type':'application/pdf','X-Authz-Revision':'c3-u2'}})},management,transport);
 assert.deepEqual(new Uint8Array(await (await client.request('/api/ctsv/tep/9/noi-dung')).arrayBuffer()),bytes);assert.deepEqual(seen,['c3-u2']);
 const error=new ApiError(403,'PERMISSION_REVOKED_OR_CHANGED',[],{authzAction:'RELOAD_CAPABILITIES',authzRevision:'c4-u3'});
 const denied=createMghpClient({request:async()=>{throw error;}},management,transport);
 await assert.rejects(()=>denied.request('/api/ctsv/mghp/ho-so'),e=>e===error);assert.deepEqual(seen,['c3-u2','c4-u3','PERMISSION_REVOKED_OR_CHANGED']);
});
