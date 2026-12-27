// Read-only API doubles for the seven scholarship list screens. No server/DB calls.
import React from 'react';
import {createRoot} from 'react-dom/client';
import {Navbar} from '../src/app/navigation/Navbar';
import type {NavGroup} from '../src/app/navigation/area-model';
import {HocBongViewport} from '../src/features/hocbong/HocBongWorkspace';
import {HocBongPermissions} from '../src/features/hocbong/access/HocBongPermissions';
import {KyBienBanPage} from '../src/features/hocbong/pages/KyBienBanPage';
import {KetQuaCongBoPage} from '../src/features/hocbong/pages/KetQuaCongBoPage';
import {PublicationReportPage} from '../src/features/hocbong/sponsorship/publication/PublicationReportPage';
import {AwardLedgerBookPage} from '../src/features/hocbong/sponsorship/review/AwardLedgerBookPage';
import type {SigningKind} from '../src/features/hocbong/api/minutes-signing';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';

const view=new URLSearchParams(location.search).get('view')??'minutes';
const owner='d1400000-1213-4000-8000-000000000001',now='2026-12-26T00:00:00Z';
const events=new Set<()=>void>();
const state={calls:[] as string[],end:()=>events.forEach(f=>f()),release:null as null|(()=>void)};
Object.assign(window,{__hbListFilters:state});
const rows=[{id:'1',year:'2026-2027',title:'SYN NITORI',state:'completed'},{id:'2',year:'2025-2026',title:'SYN Vượt khó',state:'waiting'}];
const file={id:'9',fileName:'SYN.pdf',sha256:'a'.repeat(64)};
const client:any={accountId:()=>owner,sessionGeneration:()=>1,onSessionEnded:(fn:()=>void)=>{events.add(fn);return()=>events.delete(fn);},request:async(path:string,init:RequestInit={})=>{
 state.calls.push(path);if(init.method&&init.method!=='GET')throw Error('Read fixture forbids writes');
 if(path==='/api/xac-thuc/toi')return Response.json({accountId:owner});
 const url=new URL(path,location.origin),q=url.searchParams,year=q.get('academicYear'),query=q.get('q')??'',status=q.get('state');
 if(query==='LATE')await new Promise<void>(resolve=>state.release=resolve);
 let selected=rows.filter(r=>(!year||r.year===year)&&(!query||r.title.includes(query))&&(!status||r.state===status));
 const page=Number(q.get('page')??0),size=20,totalElements=selected.length;selected=selected.slice(page*size,(page+1)*size);
 if(/\/ky-(bien-ban|danh-sach)$/.test(url.pathname))return Response.json({items:selected.map(r=>({reviewId:r.id,roundId:r.id,runId:r.id,roundName:r.title,state:r.state,currentStep:r.state==='completed'?0:1})),page,size,totalElements});
 if(url.pathname.endsWith('/ket-qua-cong-bo'))return Response.json({items:selected.map(r=>({id:r.id,reviewId:r.id,roundName:r.title,publishedAt:now,file})),page,size,totalElements});
 if(url.pathname.endsWith('/bao-cao'))return Response.json({items:selected.map(r=>({id:r.id,noticeId:r.id,revisionId:r.id,title:r.title,academicYear:r.year,publishedAt:now,recipients:1,totalAmount:'1000000',file})),page,size,totalElements,summary:{publications:totalElements,recipients:totalElements,totalAmount:String(totalElements*1000000)}});
 if(url.pathname.endsWith('/so-da-nhan')){
  const type=q.get('entryType');selected=selected.filter(r=>!type||(type==='grant'?r.id==='1':r.id==='2'));
  return Response.json({items:selected.map(r=>({studentCode:'102230'+r.id,academicYear:r.year,entry:{id:r.id,noticeId:r.id,title:r.title,amount:r.id==='1'?'1000000':'-100000',receivedOn:'2026-12-25',source:'HBTT_MODULE',sourceKey:r.id,recordedAt:now,confirmedAt:now,confirmedBy:'11',adjustmentForId:r.id==='1'?null:'1',adjustmentReason:r.id==='1'?null:'SYN Điều chỉnh',fileId:null}})),page,size,totalElements:selected.length,asOf:now});
 }
 throw Error('Unstubbed list request '+path);
}};
const signing=['minutes','awards','tt-minutes','tt-awards'].includes(view);
const navGroups:NavGroup[]=[{id:'area-quan-ly-hoc-bong',label:'Học bổng',kind:'dropdown',icon:'file',items:['kkht','taitro'].flatMap(id=>[1,2].map(n=>({id:id+n,label:'Mục '+n,path:'/'+id+'/'+n,href:'/'+id+'/'+n,sectionLabel:'Học bổng',groupLabel:'Học bổng',navigationGroup:{id,label:id==='kkht'?'Khuyến khích học tập':'Tài trợ'}})))}];
createRoot(document.getElementById('root')!).render(<HocBongViewport><main style={{padding:24}}><HocBongPermissions.Provider value={['hocbong.kkht.signing.sign','hocbong.taitro.signing.sign']}>
 {view==='nav'?<aside style={{width:270,background:'#dfedf8'}}><Navbar groups={navGroups} loading={false} currentPath="/kkht/1" collapsed={false} onExpand={()=>{}} onNavigate={()=>{}}/></aside>:signing?<KyBienBanPage client={client} view="signing" kind={view as SigningKind}/>:view==='published'?<KetQuaCongBoPage client={client}/>:view==='report'?<PublicationReportPage client={client} view="report"/>:<AwardLedgerBookPage client={client} view="ledger"/>}
 </HocBongPermissions.Provider></main></HocBongViewport>);
