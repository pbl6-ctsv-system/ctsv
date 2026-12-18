import test from 'node:test';
import assert from 'node:assert/strict';
import {groupIntent,saveGroupIntent,loadGroupIntent,retireLegacyGroupIntent} from '../src/features/hocbong/api/group-intent.mjs';
import {configuredRead} from '../src/features/hocbong/api/configured-groups.ts';
import {group,semester} from './fixtures/hocbong-grouped.mjs';

test('NCTDT08 pending faculty command survives reload without adding a national major',()=>{
 const values=new Map(),storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)};
 const intent={contractVersion:2,accountId:'faculty-owner',key:'b0000000-0000-4000-8000-000000000001',command:{name:'Nhóm Khoa',cohortId:'1',facultyId:'2',programmeIds:['4','5'],semesterId:'6',openingBalance:'-10.123456789012',catalogRevision:'A'.repeat(43)}};
 saveGroupIntent(storage,intent);
 assert.deepEqual(loadGroupIntent(storage,intent.accountId),intent);
 assert.equal('nationalMajorId' in groupIntent(intent,intent.accountId).command,false);
});

test('NCTDT08 reads a faculty group with no national-major identity',async()=>{
 const value={...group,id:group.groupId,name:group.groupName,nationalMajorId:null,nationalMajorCode:null,nationalMajorName:null,editable:true,lockReason:null,sourceAvailable:true,openingBalance:{semesterId:semester.id,semesterCode:semester.code,semesterName:semester.name,amount:'0'}};
 const client={request:async()=>Response.json(value,{headers:{ETag:'"faculty-group"'}})};
 assert.deepEqual((await configuredRead(client,value.id)).group,value);
});

test('NCTDT08 legacy receipt recovery retains the exact command until explicit retirement',()=>{
 const values=new Map(),storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)};
 const old={accountId:'owner',key:'b0000000-0000-4000-8000-000000000002',command:{name:'Nhóm cũ',cohortId:'1',facultyId:'2',nationalMajorId:'3',programmeIds:['4'],semesterId:'6',openingBalance:'-0.000000000001',catalogRevision:'A'.repeat(43)}};
 saveGroupIntent(storage,old);assert.deepEqual(loadGroupIntent(storage,'owner'),old);
 assert.throws(()=>retireLegacyGroupIntent(storage,'owner','b0000000-0000-4000-8000-000000000003'));
 assert.deepEqual(loadGroupIntent(storage,'owner'),old);
 retireLegacyGroupIntent(storage,'owner',old.key);
 assert.equal(loadGroupIntent(storage,'owner'),null);
 assert.deepEqual(JSON.parse(values.get('hocbong:group-create:legacy:owner:'+old.key)),old);
 assert.equal(values.has('hocbong:group-create:2:owner'),false);
 assert.throws(()=>groupIntent({...old,contractVersion:2},'owner'));
});
