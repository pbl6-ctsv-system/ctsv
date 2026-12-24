// Real AppShell/Navbar and production navigation builders; synthetic permissions, no API or DB.
import React, {Profiler,useState} from 'react';
import {createRoot} from 'react-dom/client';
import {AppShell} from '../src/app/layouts/AppShell';
import {buildNavigationGroups} from '../src/app/navigation/area-model';
import type {AuthzBootstrapSnapshot, AuthzStoreState} from '../src/shared/authz/authzTypes';
import {drlModuleDescriptor} from '../src/features/drl/drlModuleDescriptor';
import {hocBongModule} from '../src/features/hocbong/hocBongModule';
import {mghpModule} from '../src/features/mghp/mghpModule';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';

const modules=[drlModuleDescriptor,hocBongModule,mghpModule];
const query=new URLSearchParams(location.search);
const state={navigations:[] as string[],logouts:0,passwordChanges:0,commits:0};
function snapshot(role:string):AuthzBootstrapSnapshot {
 return {authzRevision:'sidebar-fixture',identity:{userId:'81',staffId:role==='staff'?'82':null,studentId:role==='student'?'83':null},
  authFunctions:[],platformPermissions:[],degradedModules:[],
  managementPermissions:role==='staff'?Object.fromEntries(modules.map(module=>[module.code,Array.from(new Set(module.managementSubMenus.flatMap(menu=>menu.requiredPermissions)))])):{},
  contextualAreas:role==='student'?{HOC_BONG:{CA_NHAN:{mode:'HISTORY_ONLY',roleAccess:[],navPermissions:['hocbong.kkht.result.read']}}}:{}};
}
function App(){
 const [role,setRole]=useState(query.get('role')??'staff');
 const [path,setPath]=useState(query.get('path')??(role==='student'?'/ca-nhan/hoc-bong':'/quan-ly/hoc-bong/dot-xet'));
 const [loading,setLoading]=useState(false);
 const authz:AuthzStoreState={status:'ready',snapshot:snapshot(role),errorCode:null,refreshErrorCode:null};
 const groups=buildNavigationGroups(modules,authz,null);
 Object.assign(window,{__sidebar:{state,groups,revoke:()=>setRole('student'),setPath,setLoading}});
 return <Profiler id="shared-sidebar" onRender={()=>{state.commits++;}}><AppShell username="fixture.cv" displayName="Chuyên viên kiểm thử" busy={false}
  groups={groups} currentPath={path} loadingPermissions={loading}
  onNavigate={href=>{state.navigations.push(href);setPath(href);}}
  onLogout={async()=>{state.logouts++;}} onChangePassword={()=>{state.passwordChanges++;}}>
  <h1>Nội dung kiểm thử sidebar</h1><p data-current-path>{path}</p>
  <button type="button">Thao tác trong nội dung</button>
 </AppShell></Profiler>;
}
createRoot(document.getElementById('root')!).render(<App/>);
