import test from 'node:test';
import assert from 'node:assert/strict';
import {parseFields,parseDetail,parsePage,parseValidation,blankField,newDraftField,formInputFields,parseInputFields,checkPreviewFiles,saveFormPending,loadFormPending,clearFormPending} from '../src/features/hocbong/forms/form-model.mjs';
const fields=()=>[{...blankField(),label:'Họ tên',required:true}];
const detail=()=>({id:'9007199254740993',code:'hoso',kind:'TAI_TRO_HO_SO',name:'Hồ sơ',version:1,status:'NHAP',parentId:null,fields:fields(),createdAt:'2026-12-25T00:00:00Z',updatedAt:'2026-12-25T00:00:00Z',releasedAt:null,etag:'"hbform_AAAAAAAAAAE"'});
test('field order/defaults remain explicit; unsupported definitions fail closed',()=>{
 assert.equal(parseFields(fields())[0].rules.maxLength,500);
 for(const transform of [f=>({...f,type:'SCRIPT'}),f=>({...f,code:'Bad code'}),f=>({...f,rules:{pattern:'.*'}}),f=>({...f,type:'FILE',rules:{maxFiles:6}})])assert.throws(()=>parseFields(fields().map(transform)));
 assert.throws(()=>parseFields([...fields(),...fields()]));
});
test('decimal limits preserve values beyond safe JavaScript numbers',()=>{
 const f={...blankField(1,'NUMBER'),label:'Tiền',rules:{min:'9007199254740993',max:'9007199254740994'}};
 assert.equal(parseFields([f])[0].rules.min,'9007199254740993');
 assert.throws(()=>parseFields([{...f,rules:{min:'9007199254740994',max:'9007199254740993'}}]));
 assert.throws(()=>parseFields([{...f,rules:{min:9007199254740993}}]));
});
test('real dates, options and type-specific rules are enforced',()=>{
 assert.throws(()=>parseFields([{...blankField(1,'DATE'),label:'Ngày',rules:{minDate:'2026-02-30'}}]));
 assert.throws(()=>parseFields([{...blankField(1,'SELECT'),label:'Chọn',options:[{value:'x',label:'X'},{value:'x',label:'Y'}]}]));
 assert.throws(()=>parseFields([{...blankField(1,'TEXT'),label:'Tên',rules:{min:'0'}}]));
});
test('detail binds exact bigint ID/header ETag/status/parent and keeps historical fields',()=>{
 const d=detail();assert.equal(parseDetail(d,d.id,d.etag).id,'9007199254740993');
 assert.throws(()=>parseDetail(d,'1',d.etag));assert.throws(()=>parseDetail(d,d.id,'"hbform_AAAAAAAAAAI"'));
 assert.throws(()=>parseDetail({...d,status:'PHAT_HANH'}));assert.throws(()=>parseDetail({...d,version:2}));
});
test('catalogue rows must match requested kind/page and validation cannot contradict issues',()=>{
 const d=detail(),page={items:[d],page:0,size:20,totalElements:1};assert.equal(parsePage(page,d.kind,0).items.length,1);
 assert.throws(()=>parsePage(page,'DU_HOC_THONG_BAO',0));assert.throws(()=>parsePage(page,d.kind,1));
 assert.throws(()=>parseValidation({valid:true,issues:[{field:'x',code:'TYPE',message:'Sai'}]}));
});
test('preview PDF checks are local metadata checks, with required and count limits',()=>{
 const f={...blankField(1,'FILE'),label:'Minh chứng',required:true};
 assert.equal(checkPreviewFiles([f],{}).length,1);
 assert.equal(checkPreviewFiles([f],{truong_1:[{name:'proof.pdf',type:'application/pdf',size:128}]}).length,0);
 assert.ok(checkPreviewFiles([f],{truong_1:[{name:'proof.pdf',type:'application/pdf',size:10485761}]}).length);
 assert.ok(checkPreviewFiles([f],{truong_1:[{name:'fake.pdf',type:'text/html',size:128}]}).length);
});
test('pending command accepts Auth UUID owner and preserves exact body/key/ETag',()=>{
 const values=new Map(),storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)};
 const owner='9ec50000-1213-4000-8000-000000000001',p={owner,key:'9ec50000-1213-4000-8000-000000000002',kind:'TAI_TRO_HO_SO',operation:'update',targetId:'9007199254740993',etag:detail().etag,body:{name:'Tên',fields:fields()}};
 saveFormPending(storage,owner,p);assert.deepEqual(loadFormPending(storage,owner),p);assert.equal(loadFormPending(storage,'other-account'),null);
 clearFormPending(storage,owner);assert.equal(loadFormPending(storage,owner),null);
});
test('blocked or corrupted session storage prevents sending an untracked write',()=>{
 assert.throws(()=>loadFormPending({getItem:()=>'{bad'},'owner'));
 assert.throws(()=>saveFormPending({setItem(){throw new Error('blocked');}},'owner',{owner:'owner'}));
});
test('recovery binds kind and operation to the stored request body',()=>{
 const p={owner:'owner',key:'9ec50000-1213-4000-8000-000000000002',kind:'TAI_TRO_HO_SO',operation:'create',targetId:null,etag:null,body:{kind:'DU_HOC_THONG_BAO',code:'form',name:'Tên',fields:fields()}};
 assert.throws(()=>loadFormPending({getItem:()=>JSON.stringify(p)},'owner'));
 assert.throws(()=>loadFormPending({getItem:()=>JSON.stringify({...p,operation:'release',targetId:'1',etag:detail().etag})},'owner'));
});
test('normalized option values cannot silently collide and inherited object keys are not files',()=>{
 assert.throws(()=>parseFields([{...blankField(1,'SELECT'),label:'Chọn',options:[{value:'a',label:'A'},{value:' a ',label:'B'}]}]));
 const f={...blankField(1,'FILE'),code:'constructor',label:'PDF',required:true};
 assert.equal(checkPreviewFiles([f],{}).length,1);
});
test('new draft rows get stable temporary identities while saved fields keep their codes',()=>{
 const a={...newDraftField(),label:'A'},b={...newDraftField(),label:'B'};
 assert.match(a.code,/^draft_[0-9a-f]{32}$/);assert.notEqual(a.code,b.code);
 const input=formInputFields([b,a],[]);assert.equal(input[0].clientId,b.code);assert.ok(!Object.hasOwn(input[0],'code'));
 const saved={...a,code:'old_manual_code'};assert.equal(formInputFields([saved,b],[saved])[0].code,'old_manual_code');
 assert.throws(()=>parseInputFields([{...saved,clientId:b.code}]));
});
test('new create pending needs no form code and retains exact temporary references',()=>{
 const values=new Map(),storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v)};
 const owner='9ec50000-1213-4000-8000-000000000001',f={...newDraftField(),label:'Tên'};
 const p={owner,key:'9ec50000-1213-4000-8000-000000000002',kind:'TAI_TRO_HO_SO',operation:'create',targetId:null,etag:null,body:{kind:'TAI_TRO_HO_SO',name:'Tên biểu mẫu',fields:formInputFields([f],[])}};
 saveFormPending(storage,owner,p);assert.deepEqual(loadFormPending(storage,owner),p);
});
