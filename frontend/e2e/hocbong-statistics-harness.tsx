import React from 'react';
import {createRoot} from 'react-dom/client';
import {hocBongModule} from '../src/features/hocbong/hocBongModule';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import {catalogue,filters,statsReport} from '../tests/fixtures/hocbong-statistics.mjs';
import '../src/shared/styles/tokens.css';

const mode=new URL(location.href).searchParams.get('mode');
const state=(window as any).__statistics={calls:[],ended:new Set<()=>void>(),recovered:false};
const client:any={accountId:()=> 'a1340000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,options:any={})=>{
 state.calls.push({path,method:options.method??'GET'});const u=new URL(path,location.origin),year=u.searchParams.get('academicYear')??'2025-2026';
 if(u.pathname.endsWith('/danh-muc')){
  if(mode==='year-error'&&year==='2024-2025'&&!state.recovered)throw new ApiError(503,'DEPENDENCY_UNAVAILABLE',[]);
  const c=structuredClone(catalogue);c.academicYears.push('2024-2025');c.academicYear=year;if(year!=='2025-2026')c.rounds=[];
  if(mode==='nullable'&&c.rounds[0]){c.rounds[0].semester.name=null;c.rounds.forEach(r=>r.groups.forEach(g=>{g.cohortCode=null;g.programmes.forEach(p=>{p.name=null;p.code=null;});}));}
  return Response.json(c);
 }
 if(u.pathname.endsWith('/chi-tiet.xlsx')){if(mode==='export-slow')await new Promise(r=>(state as any).finishExport=r);return new Response(new Blob(['PK synthetic workbook']),{headers:{'Content-Type':'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet','Content-Disposition':`attachment; filename*=UTF-8''ThongKe_KKHT_${year}.xlsx`}});}
 if(mode==='denied')throw new ApiError(403,'PERMISSION_DENIED',[]);
 const q={...filters,academicYear:year};for(const key of Object.keys(filters))if(key!=='academicYear')q[key]=u.searchParams.get(key);
 if(mode==='race'&&q.semesterId==='21'||mode==='year-error'&&year==='2025-2026')await new Promise(r=>setTimeout(r,650));
 const result=structuredClone(statsReport(q));
 if(mode==='malformed')result.totals.finalAmount=80;
 if(mode==='negative'){
  for(const g of result.groups.filter(g=>g.semester.id==='21'))Object.assign(g.funds,{openingBalance:'-100',tuitionPaid:'-1000',generatedFund:'-80',budget:'-180',remaining:'-210'});
  for(const s of result.semesters.filter(s=>s.semester.id==='21'))Object.assign(s.funds,{openingBalance:'-100',tuitionPaid:'-1000',generatedFund:'-80',budget:'-180',remaining:'-210'});
  for(const r of result.rounds.filter(r=>r.round.semester.id==='21'&&r.funds))Object.assign(r.funds,{openingBalance:'-100',tuitionPaid:'-1000',generatedFund:'-80',budget:'-180',remaining:'-210'});
 }
 return Response.json(result);
}};
const Area=hocBongModule.AreaPage;
createRoot(document.getElementById('root')!).render(<Area {...{client,scope:'QUAN_LY',area:{navPermissions:[]},managementPermissions:mode==='no-read'?[]:['hocbong.kkht.round.read'],activeSubMenu:{slug:'thong-ke'},degraded:false,onRetryDegraded:()=>{}} as any}/>);
