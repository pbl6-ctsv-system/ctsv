export const ROUND_WORKSPACE='/quan-ly/mghp/dot-xet';
export const roundTabs=Object.freeze([
 {key:'thong-tin',view:'rounds',label:'Thông tin đợt',permission:'mghp.round.read'},
 {key:'tiep-nhan',view:'staff-applications',label:'Tiếp nhận hồ sơ',permission:'mghp.record.read'},
 {key:'ban-cung',view:'evaluations',label:'Đối chiếu bản cứng',permission:'mghp.record.read'},
 {key:'hoi-dong',view:'decisions',label:'Hội đồng',permission:'mghp.decision.read'},
 {key:'ky-van-ban',view:'signing',label:'Ký văn bản',permission:'mghp.signing.read'},
 {key:'cong-bo',view:'publication',label:'Công bố',permission:'mghp.decision.read'},
]);
const id=value=>typeof value==='string'&&/^[1-9]\d{0,18}$/.test(value);
export const allowedRoundTabs=permissions=>roundTabs.filter(tab=>permissions.includes(tab.permission));
export function roundWorkspaceHref(view,round){
 const tab=roundTabs.find(tab=>tab.view===view);
 if(!tab||!id(round.id)||!id(round.semesterId))throw new Error('Ngữ cảnh đợt xét không hợp lệ.');
 return ROUND_WORKSPACE+'?'+new URLSearchParams({'dot-xet':round.id,'hoc-ky':round.semesterId,buoc:tab.key});
}
export function roundWorkspaceRoute(href){
 const q=new URL(href,'https://ctsv.invalid').searchParams;
 const roundId=q.get('dot-xet')??q.get('archiveRound')??'',semesterId=q.get('hoc-ky')??'';
 const tab=roundTabs.find(tab=>tab.key===(q.get('buoc')??'thong-tin'));
 const error=!tab||!!roundId&&!id(roundId)||!!semesterId&&!id(semesterId)
  ||['dot-xet','hoc-ky','buoc','danh-sach','archiveRound'].some(key=>q.getAll(key).length>1)
  ||q.has('dot-xet')&&q.has('archiveRound')&&q.get('dot-xet')!==q.get('archiveRound')
  ||q.has('buoc')&&!roundId||q.has('dot-xet')&&!roundId;
 return {view:tab?.view??'rounds',roundId,semesterId,list:q.get('danh-sach')==='1',error:!!error};
}
/** Preserve the chosen round when existing business screens replace their document/version URL. */
export function keepRoundWorkspace(next,current){
 const at=new URL(current,'https://ctsv.invalid');
 if(at.pathname!==ROUND_WORKSPACE||!at.searchParams.has('buoc'))return next;
 const result=new URL(next,'https://ctsv.invalid');
 result.pathname=ROUND_WORKSPACE;
 for(const key of ['buoc','dot-xet','hoc-ky'])if(at.searchParams.has(key))result.searchParams.set(key,at.searchParams.get(key));
 return result.pathname+result.search;
}
/** Old workflow links (including dossier deep links) stay inside the chosen round. */
export function roundRelatedHref(href,round){
 if(!href.startsWith('/')||href.startsWith('//'))return null;
 const url=new URL(href,'https://ctsv.invalid');
 const slug=url.pathname.replace(/^\/(?:quan-ly\/)?mghp\//,'');
 const view=({'dot-xet':'rounds','tiep-nhan-ho-so':'staff-applications','danh-gia':'evaluations','hoi-dong-quyet-dinh':'decisions','ky-so':'signing','cong-bo':'publication'})[slug];
 if(!view)return null;
 if(url.searchParams.has('dot-xet')&&url.searchParams.get('dot-xet')!==round.id)return null;
 if(url.searchParams.has('archiveRound')&&url.searchParams.get('archiveRound')!==round.id)return null;
 const target=new URL(roundWorkspaceHref(view,round),'https://ctsv.invalid');
 for(const [key,value] of url.searchParams)if(!['dot-xet','hoc-ky','buoc'].includes(key))target.searchParams.append(key,value);
 return target.pathname+target.search;
}
const memories=new WeakMap();
export function roundLocationMemory(client,storage){
 if(memories.has(client))return memories.get(client);
 let lastKey=null;
 const accountKey=()=>{const account=client.accountId?.();const key=typeof account==='string'&&/^[\w-]{1,128}$/.test(account)?'ctsv.mghp.round-location:'+account:null;if(key)lastKey=key;return key;};
 const store={
  get(permissions){
   try{const key=accountKey();if(!key)return null;const value=JSON.parse(storage?.getItem(key)??'null');
    if(!value||!id(value.roundId)||!id(value.semesterId)||!allowedRoundTabs(permissions).some(tab=>tab.view===value.view))return null;
    return {view:value.view,roundId:value.roundId,semesterId:value.semesterId};
   }catch{return null;}
  },
  set(value){try{const key=accountKey();if(key&&id(value.roundId)&&id(value.semesterId)&&roundTabs.some(tab=>tab.view===value.view))storage?.setItem(key,JSON.stringify({view:value.view,roundId:value.roundId,semesterId:value.semesterId}));}catch{/* Optional navigation preference. */}},
  clear(){try{const key=accountKey();if(key)storage?.removeItem(key);}catch{/* Blocked storage must not block navigation. */}},
 };
 client.onSessionEnded?.(()=>{try{if(lastKey)storage?.removeItem(lastKey);}catch{/* Logout also works after Auth has cleared the account. */}lastKey=null;});
 memories.set(client,store);
 return store;
}
