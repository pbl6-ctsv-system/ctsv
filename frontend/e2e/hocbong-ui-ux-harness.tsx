// Real HB pages with local read-only API fixtures. No backend/DB/CA calls.
import React from 'react';
import {createRoot} from 'react-dom/client';
import {HocBongWorkspace} from '../src/features/hocbong/HocBongWorkspace';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {GroupFunds} from '../src/features/hocbong/components/GroupFunds';
import {GroupScopePicker} from '../src/features/hocbong/components/GroupScopePicker';
import {RunAssessment} from '../src/features/hocbong/components/RunAssessment';
import {list as fundList,preview as fundPreview,roundTag,fundTag} from '../tests/fixtures/hocbong-funds.mjs';
import workspace from '../src/features/hocbong/HocBongWorkspace.module.css';
import {round,semester,group} from '../tests/fixtures/hocbong-grouped.mjs';
import {run,runContext,results} from '../tests/fixtures/hocbong-runs.mjs';
import ruleTemplate from '../tests/fixtures/hocbong-rule-v2.json';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';
const params=new URL(location.href).searchParams,view=params.get('view')??'groups';
const actions=['group.create','group.members.update','group.delete','group.balance.manage','group.balance.update','round.create','round.update','rule.create','rule.update','rule.inherit','fund.preview','fund.confirm','run.start'];
const revision='A'.repeat(43),accountId='a0860000-1213-4000-8000-000000000081';
const detail={...group,id:group.groupId,name:group.groupName,nationalMajorId:null,nationalMajorCode:null,nationalMajorName:null,editable:true,lockReason:null,sourceAvailable:true,deleted:false,openingBalance:{semesterId:semester.id,semesterCode:semester.code,semesterName:semester.name,amount:'1000000'}};
const secondSemester={...semester,id:'9007199254740994',code:'9720',name:'Kỳ thứ hai',semesterOrder:2};
const balance=(id:string)=>({groupId:group.groupId,semesterId:id,semesterCode:id===semester.id?semester.code:secondSemester.code,semesterName:id===semester.id?semester.name:secondSemester.name,amount:id===semester.id?'7000000':'12000000',editable:params.get('balanceState')!=='locked',lockReason:params.get('balanceState')==='locked'?'ROUND_REVIEW_IN_PROGRESS':null,etag:'"hb-ui-fixture"',allowedActions:actions});
const rule={...ruleTemplate,id:'3',version:3,status:'draft',usedAt:null,editable:true,lockReason:null,parentVersionId:null,allowedActions:actions};
const review={id:'61',roundId:round.id,runId:'2',revisionId:'501',documentId:'71',documentVersionId:'72',state:'submitted',submittedBy:'81',submittedAt:'2026-12-18T00:00:00Z',reviewedBy:null,reviewedAt:null,reason:null};
const state={calls:[] as {path:string;method:string}[],writes:[] as string[]};Object.assign(window,{__hbDesign:state});
const client={accountId:()=>accountId,sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path:string,options:RequestInit={})=>{
 const method=options.method??'GET';state.calls.push({path,method});if(method!=='GET'&&!path.endsWith('/xem-truoc')){state.writes.push(path);throw Error('UI audit does not write business data');}
 const url=new URL(path,location.origin),p=url.pathname;let body:unknown;
 if(p==='/api/xac-thuc/toi')body={accountId};
 else if(p.endsWith('/so-du'))body={items:[balance(semester.id),balance(secondSemester.id)]};
 else if(p.includes('/so-du/'))body=balance(p.split('/').at(-1)!);
 else if(p.endsWith('/ket-qua'))body=results;
 else if(p.endsWith('/quy'))body=fundList;
 else if(p.endsWith('/xem-truoc'))body={...fundPreview,excludedStudents:[]};
 else if(p.endsWith('/pham-vi-nguon'))body={catalogRevision:revision,items:[{group,selectable:true,unavailableReason:null}],page:0,size:100,totalElements:1};
 else if(p.includes('/nhom-ctdt/nguon'))body={catalogRevision:revision,cohorts:[{id:group.cohortId,code:group.cohortCode,year:'2097'}],faculties:[{id:group.facultyId,code:'F',name:group.facultyName}],majors:[],programmes:url.searchParams.get('cohortId')===group.cohortId&&url.searchParams.get('facultyId')===group.facultyId?group.programmes.map(programme=>({programme,ownerGroupId:null,ownerGroupName:null,selectable:true,unavailableReason:null})):[]};
 else if(p.endsWith('/nhom-ctdt/'+group.groupId))body=detail;
 else if(p.endsWith('/nhom-ctdt'))body={items:[detail],page:0,size:20,totalElements:1};
 else if(p.endsWith('/hoc-ky/mac-dinh'))body={semester,reason:null};
 else if(p.endsWith('/hoc-ky/'+semester.id))body=semester;
 else if(p.endsWith('/hoc-ky'))body={items:view==='groups'?[semester,secondSemester]:[semester],page:0,size:20,totalElements:view==='groups'?2:1};
 else if(p.endsWith('/dot-xet'))body={items:[{...round,semesterId:semester.id}],page:0,size:20,totalElements:1};
 else if(p.endsWith('/phien-quy-tac/'+rule.id))body=rule;
 else if(p.endsWith('/phien-quy-tac'))body={items:[rule],page:0,size:20,totalElements:1};
 else if(p.endsWith('/kiem-tra/moi-nhat'))body={items:[review],page:0,size:20,totalElements:1};
 else throw Error('Unexpected audit fixture request '+path);
 return Response.json({...body as object,allowedActions:p.includes('/so-du/')&&params.get('balanceState')==='locked'?[]:actions},{headers:{ETag:p.endsWith('/xem-truoc')?fundTag:p.endsWith('/ket-qua')?'"'+results.resultHash+'"':'"hb-ui-fixture"'}});
}};
function Content(){
 const [keys,setKeys]=React.useState([]),[confirm,setConfirm]=React.useState(false);
 const noop=()=>{};
 const selectedRun=view==='run-completed'?run:view==='run-active'?{...run,status:'running',phase:'conditions',progress:{processed:1,total:2},completedAt:null,resultAvailable:false}:null;
 const special=view==='funds'?<GroupFunds client={client as never} round={round} etag={roundTag} onReload={noop} onForbidden={noop} onBusy={noop}/>:view==='scope'?<GroupScopePicker client={client as never} semesterId={semester.id} value={keys} onChange={setKeys as never} onCatalog={noop} onForbidden={noop}/>:view.startsWith('run')?<RunAssessment client={client as never} round={round} onForbidden={noop} onExport={id=>state.calls.push({path:'export/'+id,method:'NAV'})} onCouncil={id=>state.calls.push({path:'council/'+id,method:'NAV'})} controller={{confirm,setConfirm,context:{...runContext,canStart:view!=='run-active',latestRunId:selectedRun?.id??null,blockingReasons:view==='run-active'?['ROUND_RUN_ACTIVE']:[],allowedActions:actions},loading:false,busy:false,ready:true,run:selectedRun,selected:selectedRun?.id??null,intent:null,reload:noop,start:()=>state.writes.push('synthetic-run'),history:{items:selectedRun?[selectedRun]:[],page:0,size:20,totalElements:selectedRun?1:0},historyPage:0} as never}/>:null;
 return special?<div className={workspace.viewport}><div className={workspace.canvas}>{special}</div></div>:<HocBongWorkspace client={client as never} view={view}/>;
}
createRoot(document.getElementById('root')!).render(<HocBongPermissions.Provider value={['hocbong.kkht.round.read','hocbong.kkht.round.manage','hocbong.kkht.config.manage','hocbong.kkht.decision.confirm']}><Content/></HocBongPermissions.Provider>);
