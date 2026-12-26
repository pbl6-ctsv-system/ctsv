import {id} from './validation.mjs';
const steps=new Set(['ho-so','trinh-hoi-dong','ket-qua-hoi-dong','ky-bien-ban','danh-sach-nhan','cong-bo']);
const key=account=>typeof account==='string'&&/^[A-Za-z0-9-]{1,128}$/.test(account)?'ctsv.hocbong.sponsored-location:'+account:null;
export function sponsoredNavigationStorage(){try{return window.sessionStorage;}catch{return null;}}
function canonical(search){
 const q=new URLSearchParams(search),notice=q.get('hocBongId'),step=q.get('buoc')??'ho-so';
 if(!id(notice)||q.getAll('hocBongId').length!==1||q.getAll('buoc').length>1||!steps.has(step))return null;
 return '?'+new URLSearchParams({hocBongId:notice,buoc:step}).toString();
}
export function forgetSponsoredLocation(storage,account){try{const k=key(account);if(k)storage?.removeItem(k);}catch{/* Optional navigation preference. */}}
export function rememberSponsoredLocation(storage,account,search,generation=0){try{const k=key(account),value=canonical(search);if(k&&value&&Number.isSafeInteger(generation)&&generation>=0)storage?.setItem(k,JSON.stringify({search:value,generation}));}catch{/* Unavailable preference storage must not block the workflow. */}}
export function rememberedSponsoredLocation(storage,account,search,generation=0){
 if(search)return search;
 try{const k=key(account),raw=k?storage?.getItem(k):null;if(raw){const saved=JSON.parse(raw),value=typeof saved?.search==='string'?canonical(saved.search):null;if(value&&saved.generation===generation)return value;forgetSponsoredLocation(storage,account);}}catch{forgetSponsoredLocation(storage,account);/* Start at the list if preference storage is unavailable. */}
 return search;
}
