import React,{useState} from 'react';
import {createRoot} from 'react-dom/client';
import {RuleConfiguration,emptyConfiguration} from '../src/features/hocbong/components/RuleConfiguration';
import seed from '../tests/fixtures/hocbong-rule-v2.json';
import '../src/shared/styles/tokens.css';
const mode=new URL(location.href).searchParams.get('mode'),state=(window as any).__defaults={calls:[],changes:0};
const make=(id:string,version:number)=>({...seed,id,version,formatVersion:2,status:'used',usedAt:'2094-01-02T00:00:00Z',editable:false,lockReason:'USED'});
const client:any={request:async(path:string,options:any={})=>{state.calls.push({path,method:options.method??'GET'});const items=mode==='missing'?[make('2',2)]:[make('2',2),make('1',1)];return Response.json({items,page:0,size:100,totalElements:items.length});}};
function Page(){const [value,setValue]=useState(mode==='saved'?{ruleVersionId:'2',applyGraduationEligibility:true,programTypeFilter:'CN' as const}:emptyConfiguration());return <main><h1>Cấu hình đợt kiểm thử</h1><RuleConfiguration client={client} autoDefaults={mode!=='saved'} value={value} onChange={v=>{state.changes++;setValue(v);}} onRule={()=>{}} onForbidden={()=>{}}/><output>{JSON.stringify(value)}</output></main>;}
createRoot(document.getElementById('root')!).render(<Page/>);
