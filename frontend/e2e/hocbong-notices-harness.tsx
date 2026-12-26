import React,{useMemo,useState} from 'react';
import {createRoot} from 'react-dom/client';
import {hocBongModule} from '../src/features/hocbong/hocBongModule';
import {Navbar} from '../src/app/navigation/Navbar';
import {buildNavigationGroups} from '../src/app/navigation/area-model';
import {allowNavigation} from '../src/shared/hooks/useDirtyGuard';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';
import {AppShell} from '../src/app/layouts/AppShell';
const mode=new URL(location.href).searchParams.get('mode')??'normal';
const state=(window as any).__notices={calls:[],owner:'9ec50000-1213-4000-8000-000000000001',ended:new Set<()=>void>(),navigate:(_href:string)=>{},remount:()=>{},changeOwner:()=>{},restrict:()=>{}};
const client:any={accountId:()=>state.owner,sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,options:any={})=>{
 state.calls.push({path,method:options.method??'GET',headers:Object.fromEntries(new Headers(options.headers).entries()),body:options.body});
 const response=await fetch(path,options);
 if(!response.ok){const value=await response.json();throw new ApiError(response.status,value.code,[],value);}
 return response;
}};
const Area=hocBongModule.AreaPage;
function App(){
 const [path,setPath]=useState('/quan-ly/hoc-bong/tai-tro-thong-bao'),[key,setKey]=useState(0);
 const [,setIdentityTick]=useState(0),[restricted,setRestricted]=useState(false);
 state.changeOwner=()=>{state.owner='9ec50000-1213-4000-8000-000000000002';setIdentityTick(v=>v+1);};state.restrict=()=>setRestricted(true);
 const permissions=useMemo(()=>restricted?['hocbong.taitro.notice.manage']:mode==='kkht'?['hocbong.kkht.round.read']:mode==='editor'?['hocbong.taitro.notice.manage']:mode==='tt'?['hocbong.taitro.notice.manage']:['hocbong.kkht.round.read','hocbong.taitro.notice.manage','hocbong.duhoc.notice.manage','hocbong.taitro.notice.publish'],[restricted]);
 const snapshot:any=useMemo(()=>({status:'ready',snapshot:{authzRevision:'forms-test',identity:{userId:'301',studentId:null,staffId:'901'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:{HOC_BONG:permissions},contextualAreas:{},degradedModules:[]}}),[permissions]);
 const groups=useMemo(()=>buildNavigationGroups([hocBongModule],snapshot,null),[snapshot]);
 function navigate(href:string){if(allowNavigation(path,href))setPath(href);}
 state.navigate=navigate;state.remount=()=>setKey(v=>v+1);
 return mode==='shell'?<AppShell skin="editorial" username="Chuyên viên" busy={false} onLogout={async()=>{}} onChangePassword={()=>{}} groups={groups} currentPath={path} onNavigate={navigate}><Area key={key} {...{client,scope:'QUAN_LY',area:{navPermissions:[]},managementPermissions:permissions,activeSubMenu:{slug:'tai-tro-thong-bao'},degraded:false,onRetryDegraded:()=>{}} as any}/></AppShell>:<div className="test-layout"><aside className="test-nav"><Navbar groups={groups} loading={false} currentPath={path} collapsed={false} onExpand={()=>{}} onNavigate={navigate}/></aside><main id="ctsv-main" tabIndex={-1}>
  {path.endsWith('/tai-tro-thong-bao')?<Area key={key} {...{client,scope:'QUAN_LY',area:{navPermissions:[]},managementPermissions:permissions,activeSubMenu:{slug:'tai-tro-thong-bao'},degraded:false,onRetryDegraded:()=>{}} as any}/>:<h1>Đợt xét KKHT</h1>}
 </main></div>;
}
createRoot(document.getElementById('root')!).render(<App/>);
