import type {AuthClient} from '../../../shared/types/api';
import {id,invalid,record,requestSignal} from './validation.mjs';
const XLSX_MEDIA='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';

export async function downloadFinalAwards(client:AuthClient,round:string,run:string,revision:string,groupId?:string,signal?:AbortSignal){
 if(![round,run,revision].every(id)||groupId!==undefined&&!id(groupId))throw invalid();
 const q=groupId?'?'+new URLSearchParams({groupId}):'';
 const response=await client.request(`/api/ctsv/hoc-bong/kkht/dot-xet/${round}/lan-xet/${run}/hoi-dong/${revision}/danh-sach-nhan-hoc-bong.xlsx`+q,{headers:{Accept:XLSX_MEDIA},signal:requestSignal(signal)});
 const disposition=response.headers.get('Content-Disposition'),encoded=disposition?.match(/(?:^|;)\s*filename\*=UTF-8''([^;]+)/i)?.[1];
 if(response.status!==200||response.headers.get('Content-Type')?.split(';')[0]!==XLSX_MEDIA||!disposition?.startsWith('attachment;')||!encoded)throw invalid();
 let filename:string;try{filename=decodeURIComponent(encoded);}catch{throw invalid();}
 if(!filename.endsWith('.xlsx')||filename.length>255||/[\\/:*?"<>|\p{Cc}\p{Cf}]/u.test(filename))throw invalid();
 const blob=await response.blob();if(!blob.size)throw invalid();return {blob,filename};
}

export async function readFinalAwardsStatus(client:AuthClient,round:string,run:string,revision:string,signal?:AbortSignal){
 if(![round,run,revision].every(id))throw invalid();
 const r=await client.request(`/api/ctsv/hoc-bong/kkht/dot-xet/${round}/lan-xet/${run}/hoi-dong/${revision}/danh-sach-nhan-hoc-bong`,{headers:{Accept:'application/vnd.ctsv.hocbong.configured-groups-2+json'},signal:requestSignal(signal)}),v=record(await r.json());
 if(!v||v.roundId!==round||v.runId!==run||v.revisionId!==revision||typeof v.confirmed!=='boolean')throw invalid();return v.confirmed;
}
