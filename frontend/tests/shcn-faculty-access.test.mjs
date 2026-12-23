import test from 'node:test';
import assert from 'node:assert/strict';
import {probeFacultyScope} from '../src/features/shcn/api/faculty-access.mjs';
const signal=new AbortController().signal;
test('current faculty head can probe a backend scope without IAM functions',async()=>{
 const scope={khoa:[{maKhoa:'K1',duocDoc:true,duocLapNhap:true}]};
 let calls=0;
 const result=await probeFacultyScope({request:async(url,options)=>{calls++;assert.equal(url,'/api/shcn/khoa/pham-vi');assert.equal(options.signal,signal);return {json:async()=>scope};}},[],signal);
 assert.deepEqual(result,scope);assert.equal(calls,1);
});
test('legacy IAM permissions cannot replace a denied current faculty duty',async()=>{
 for(const functions of [[],[{code:'shcn.phanCongKhoa.prepare',active:true}]]){
  let calls=0;
  const result=await probeFacultyScope({request:async()=>{calls++;return {json:async()=>({khoa:[]})};}},functions,signal);
  assert.deepEqual(result,{khoa:[]});assert.equal(calls,1);
 }
});
test('real denial or dependency error is propagated without inventing scope',async()=>{
 for(const status of [401,403,503]){const failure=Object.assign(new Error('denied'),{status});await assert.rejects(()=>probeFacultyScope({request:async()=>{throw failure;}},[],signal),e=>e===failure);}
});
