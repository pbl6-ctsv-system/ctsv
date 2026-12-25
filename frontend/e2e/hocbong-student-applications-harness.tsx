import React,{useState} from 'react';
import {createRoot} from 'react-dom/client';
import {hocBongModule} from '../src/features/hocbong/hocBongModule';
import {ApiError} from '../src/shared/auth/auth-client.mjs';
import '../src/shared/styles/tokens.css';
const mode=new URL(location.href).searchParams.get('mode')??'normal';
const state=(window as any).__student={ended:new Set<()=>void>(),remount:()=>{}};
const client:any={accountId:()=> '91250000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path:string,options:any={})=>{const r=await fetch(path,options);if(!r.ok){const v=await r.json();throw new ApiError(r.status,v.code,[],v);}return r;}};
const Area=hocBongModule.AreaPage;
function App(){const [key,setKey]=useState(0);state.remount=()=>setKey(k=>k+1);const permissions=['hocbong.taitro.self.read','hocbong.kkht.result.read',...(mode==='readonly'?[]:['hocbong.taitro.self.interact'])];return <main><Area key={key} {...{client,scope:'CA_NHAN',area:{navPermissions:permissions},managementPermissions:[],activeSubMenu:null,degraded:false,onRetryDegraded:()=>{}} as any}/></main>;}
createRoot(document.getElementById('root')!).render(<App/>);
