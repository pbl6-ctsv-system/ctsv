import test from 'node:test';
import assert from 'node:assert/strict';
import {setImmediate as settle} from 'node:timers/promises';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import ts from 'typescript';
const preview=await import('../src/features/shcn/model/template-pdf-preview.mjs').catch(()=>({}));
function fixture(api){const states=[],revoked=[];const session=preview.createTemplatePdfSession({api,dotId:'68',onChange:state=>states.push(state),makeUrl:()=> 'blob:synthetic-preview',revokeUrl:url=>revoked.push(url)});return {session,states,revoked};}
test('MAUPDF-FE02 draft PDF generation does not call save and replaces/revokes old PDF',async()=>{
 let received;const f=fixture({previewDraft:async(id,body)=>{received={id,body};return new Blob(['%PDF-'],{type:'application/pdf'});}});await f.session.load({expectedVersion:'V',tenMau:'Mẫu'},'draft1');assert.deepEqual(received,{id:'68',body:{expectedVersion:'V',tenMau:'Mẫu'}});assert.equal(f.session.getState().url,'blob:synthetic-preview');f.session.invalidate();assert.deepEqual(f.revoked,['blob:synthetic-preview']);assert.equal(f.session.getState().url,'');f.session.dispose();
});
test('MAUPDF-FE03 abort and generation fencing reject late PDF from an older draft',async()=>{
 let release,signal;const f=fixture({previewDraft:async(_id,_body,s)=>{signal=s;return new Promise(resolve=>release=resolve);}});const first=f.session.load({expectedVersion:'V'},'first');await settle();f.session.invalidate();assert.equal(signal.aborted,true);release(new Blob(['old'],{type:'application/pdf'}));await first;assert.equal(f.session.getState().url,'');f.session.dispose();
});
test('MAUPDF-FE04 409 removes old preview and never retries the request',async()=>{
 let calls=0;const f=fixture({previewStored:async()=>{calls++;if(calls===1)return new Blob(['%PDF-'],{type:'application/pdf'});throw {status:409,code:'VERSION_CONFLICT'};}});await f.session.load(undefined,'stored');await f.session.load(undefined,'stored');assert.equal(calls,2);assert.equal(f.session.getState().url,'');assert.match(f.session.getState().error,/thay đổi|bản mới/i);f.session.dispose();
});
test('MAUPDF-FE05 dispose aborts an in-flight read and releases its URL',async()=>{
 const f=fixture({previewStored:async()=>new Blob(['%PDF-'],{type:'application/pdf'})});await f.session.load(undefined,'stored');f.session.dispose();assert.deepEqual(f.revoked,['blob:synthetic-preview']);
});

function loadTemplateApi() {
  const source = readFileSync(new URL('../src/features/shcn/api/minutes-templates.ts', import.meta.url), 'utf8');
  const compiled = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText;
  const module = { exports: {} };
  new Function('require', 'module', 'exports', compiled)(createRequire(import.meta.url), module, module.exports);
  return module.exports.minutesTemplatesApi;
}

test('template preview and save enforce the same UTF-8 byte limit before sending', async () => {
  const calls = [];
  const api = loadTemplateApi()({
    request: async (url, options) => {
      calls.push([url, options.method, Buffer.byteLength(options.body)]);
      return new Response('{}');
    },
  });
  const draft = { tenMau: 'Đợt' };
  const limit = 1024 * 1024;
  draft.tenMau += 'a'.repeat(limit - Buffer.byteLength(JSON.stringify(draft)));
  for (const send of [api.previewDraft, api.save]) {
    await send('8', draft);
    await assert.rejects(send('8', { tenMau: draft.tenMau + 'a' }), /Cấu hình vượt giới hạn 1 MiB/);
  }
  assert.deepEqual(calls, [
    ['/api/shcn/dot-sinh-hoat/8/mau-bien-ban/xem-truoc-pdf?bieuMau=BM_CNL_01', 'POST', limit],
    ['/api/shcn/dot-sinh-hoat/8/mau-bien-ban', 'PUT', limit],
  ]);
});

test('MAUPDF-FE06 adapter reads PDF bytes, preserves unsaved JSON and abort signal without saving',async()=>{
 const calls=[],signal=new AbortController().signal,pdf=new Blob(['%PDF-test'],{type:'application/pdf'});
 const api=loadTemplateApi()({request:async(path,options)=>{calls.push({path,options});return new Response(pdf);}});
 assert.equal((await api.previewStored('68',signal)).type,'application/pdf');
 const draft={expectedVersion:'V',tenMau:'Bản chưa lưu',muc:[],cauHinhHanhChinh:{canCuThongBao:'123/TB-ĐHBK'}};
 await api.previewDraft('68',draft,signal);
 assert.deepEqual(calls.map(c=>c.path),Array(2).fill('/api/shcn/dot-sinh-hoat/68/mau-bien-ban/xem-truoc-pdf?bieuMau=BM_CNL_01'));
 assert.equal(calls[0].options.signal,signal);assert.equal(calls[1].options.signal,signal);assert.equal(calls[1].options.method,'POST');
 assert.deepEqual(JSON.parse(calls[1].options.body),draft);
 await api.previewStored('68',signal,'BM_CNL_02');await api.previewDraft('68',draft,signal,'BM_CNL_02');
 assert(calls.slice(2).every(c=>c.path.endsWith('?bieuMau=BM_CNL_02')));assert.deepEqual(JSON.parse(calls[3].options.body),draft);
 await assert.rejects(api.previewDraft('68',{...draft,tenMau:'x'.repeat(1048577)},signal),/1 MiB/);assert.equal(calls.length,4);
});
test('MAUPDF-FE07 switching forms forwards the selected mode and fences the old PDF',async()=>{
 let release;const calls=[];const f=fixture({previewStored:async(id,signal,form)=>{calls.push({id,signal,form});return form==='BM_CNL_01'?new Promise(resolve=>release=resolve):new Blob(['faculty'],{type:'application/pdf'});}});
 const first=f.session.load(undefined,'class','BM_CNL_01');await settle();await f.session.load(undefined,'faculty','BM_CNL_02');assert.equal(calls[0].signal.aborted,true);release(new Blob(['old class'],{type:'application/pdf'}));await first;
 assert.deepEqual(calls.map(c=>c.form),['BM_CNL_01','BM_CNL_02']);assert.equal(f.session.getState().key,'faculty');f.session.dispose();
});
