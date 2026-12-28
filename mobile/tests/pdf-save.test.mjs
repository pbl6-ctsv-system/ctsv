import test from 'node:test';
import assert from 'node:assert/strict';
import {savePublication} from '../src/hb/save-publication.ts';
const rights={identity:{userId:'1',studentId:'1'},degradedModules:[],contextualAreas:{HOC_BONG:{CA_NHAN:{
  mode:'ACTIVE',roleAccess:[{roleCode:'sinh_vien',mode:'ACTIVE'}],navPermissions:['hocbong.kkht.result.read']}}}};
test('đợi quyền làm mới khi đóng picker, chỉ ghi khi cùng phiên còn quyền',async()=>{
  for(const scenario of ['ok','changed','revoked','unmounted','late']){
    let state={status:'ready',rights};
    const writes=[];
    const client={access:{getState:()=>state,isCurrent:r=>state.rights===r,
      load:async()=>{state={...state,rights:{...rights,...(scenario==='changed'?{identity:{userId:'2'}}:scenario==='revoked'?{contextualAreas:{}}:{})}}}},
      session:{publishedPdf:async()=>{if(scenario==='late')state={status:'signedOut'};return new Uint8Array([1])}}};
    const run=savePublication(client,rights,'1',()=>scenario!=='unmounted',async()=>({createFile:()=>({write:async b=>writes.push(b)})}));
    if(scenario==='ok')await run;else await assert.rejects(run);
    assert.equal(writes.length,scenario==='ok'?1:0);
  }
});
