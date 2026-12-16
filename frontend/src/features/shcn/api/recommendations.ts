import type {AuthClient} from '../../../shared/types/api';
import type {ProcessingUnit,Recommendation,RecommendationAccess,RecommendationFilters,RecommendationPage,RecommendationRound,ReceiptProgress} from '../types/recommendations';
import {exportQuery} from '../model/recommendations.mjs';

export function recommendationsApi(client:AuthClient){
 const round=(id:string)=>`/api/shcn/dot-sinh-hoat/${encodeURIComponent(id)}`,base=(id:string)=>round(id)+'/kien-nghi';
 const signalFor=(signal?:AbortSignal)=>signal?AbortSignal.any([signal,AbortSignal.timeout(20000)]):AbortSignal.timeout(20000);
 async function get<T>(url:string,signal?:AbortSignal):Promise<T>{return (await client.request(url,{signal:signalFor(signal)})).json();}
 async function write<T>(url:string,body:unknown,method='POST'):Promise<T>{const text=JSON.stringify(body);if(new TextEncoder().encode(text).length>1048576)throw Object.assign(new Error('Nội dung vượt giới hạn.'),{status:413});return (await client.request(url,{method,headers:{'Content-Type':'application/json','X-CSRF-Protection':'1'},body:text,signal:AbortSignal.timeout(70000)})).json();}
 return {
  access:async(signal?:AbortSignal):Promise<RecommendationAccess&{units:ProcessingUnit[]}>=>{
   const [catalog,self]=await Promise.all([get<{items:ProcessingUnit[]}>('/api/shcn/tra-cuu/don-vi-xu-ly',signal),get<{functions:{code:string;active:boolean}[]}>('/api/xac-thuc/toi',signal)]);
   const active=new Set(self.functions.filter(f=>f.active).map(f=>f.code));
   return {read:true,canManage:active.has('shcn.kienNghi.manage'),canExport:active.has('shcn.kienNghi.export'),units:catalog.items};
  },
  rounds:async(signal?:AbortSignal):Promise<RecommendationRound[]>=>{
   const items:RecommendationRound[]=[];let page=0;
   do{const result=await get<{items:RecommendationRound[];totalElements:number}>('/api/shcn/dot-sinh-hoat?'+new URLSearchParams({trangThai:'DA_PHAT_HANH',page:String(page),size:'100',sort:'id:desc'}),signal);
    items.push(...result.items);if(items.length>=Number(result.totalElements))break;if(!result.items.length||page>=1000)throw new Error('Incomplete round lookup');page++;
   }while(true);return items;
  },
  progress:(dot:string,signal?:AbortSignal)=>get<ReceiptProgress>(round(dot)+'/tiep-nhan-bao-cao-khoa',signal),
  list:(dot:string,filters:RecommendationFilters,page=0,signal?:AbortSignal)=>{const query=new URLSearchParams({page:String(page),size:'25'});for(const key of ['trangThaiPhanLoai','maKhoa','maDonVi','loaiBanGhi','q'] as const)if(filters[key])query.set(key,filters[key]);return get<RecommendationPage>(base(dot)+'?'+query,signal);},
  assign:(dot:string,ids:string[],units:string[])=>write<{items:Recommendation[]}>(base(dot)+'/gan-don-vi',{kienNghiIds:ids,dsMaDonVi:units},'PUT'),
  merge:(dot:string,ids:string[],text:string,units:string[])=>write<Recommendation>(base(dot)+'/gop',{kienNghiGocIds:ids,noiDungTongHop:text,dsMaDonVi:units}),
  edit:(dot:string,id:string,text:string)=>write<Recommendation>(base(dot)+'/'+encodeURIComponent(id),{noiDungTongHop:text},'PATCH'),
  unmerge:(dot:string,id:string)=>write<{items:Recommendation[]}>(base(dot)+'/'+encodeURIComponent(id)+'/tach-gop',{}),
  export:async(dot:string,filters:RecommendationFilters,signal?:AbortSignal)=>{
   const response=await client.request(base(dot)+'/xuat-excel'+exportQuery(filters),{signal:signalFor(signal)});
   if(!response.headers.get('Content-Type')?.includes('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'))throw new Error('Invalid workbook response');return response.blob();
  },
 };
}
export type RecommendationsApi=ReturnType<typeof recommendationsApi>;
export async function probeRecommendationsAccess(client:AuthClient,signal?:AbortSignal){
 try{await client.request('/api/shcn/tra-cuu/don-vi-xu-ly',{signal});return {read:true,error:false,sessionEnded:false};}
 catch(error){const status=(error as {status?:number}).status;return {read:false,error:status!==401&&status!==403,sessionEnded:status===401};}
}
