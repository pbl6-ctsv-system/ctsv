import React,{useMemo,useState} from 'react';
import {createRoot} from 'react-dom/client';
import {hocBongModule} from '../src/features/hocbong/hocBongModule';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import '../src/shared/styles/tokens.css';
const params=new URL(location.href).searchParams,mode=params.get('mode')??'normal';
const state=(window as any).__supplements={ended:new Set<()=>void>(),role:(_v:string)=>{},remount:()=>{}};
const Area=hocBongModule.AreaPage;
function App(){const [role,setRole]=useState(params.get('role')??'cv'),[key,setKey]=useState(0);state.menus=hocBongModule.managementSubMenus;state.role=setRole;state.remount=()=>setKey(k=>k+1);
 const client:any=useMemo(()=>({accountId:()=>role==='cv'?'9ec50000-1213-4000-8000-000000000001':'91250000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,options:any={})=>{const headers=new Headers({...options.headers});headers.set('X-Fixture-Role',role);const r=await fetch(path,{...options,headers});if(!r.ok){const v=await r.json();throw new ApiError(r.status,v.code,[],v);}return r;}}),[role]);
 const permissions=(mode==='no-manage'||mode==='book-no-manage')?['hocbong.taitro.notice.manage']:['hocbong.taitro.record.manage'];
 return <main><Area key={role+':'+key} {...{client,scope:role==='cv'?'QUAN_LY':'CA_NHAN',area:{navPermissions:['hocbong.taitro.self.read',...(mode==='readonly'?[]:['hocbong.taitro.self.interact'])]},managementPermissions:permissions,activeSubMenu:role==='cv'?{slug:mode.startsWith('book')?'tai-tro-so-da-nhan':'tai-tro-ho-so'}:null,degraded:false,onRetryDegraded:()=>{}} as any}/></main>;
}
createRoot(document.getElementById('root')!).render(<App/>);
