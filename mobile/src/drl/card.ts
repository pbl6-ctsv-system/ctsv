import type {Lifecycle,PersonalItem} from './personal';
import {semester} from './ballot.ts';

export function tabTitle(life:Lifecycle,items:PersonalItem[]|null|undefined){
  const name=life==='ACTIVE'?'Hiện hành':'Lịch sử';
  return items?name+' ('+items.length+')':name;
}

export function historyGroups(items:PersonalItem[],year:string,half:string){
  const years=[...new Set(items.map(item=>semester(item.semesterCode).year))]
    .sort((a,b)=>a==='Học kỳ khác'?1:b==='Học kỳ khác'?-1:b.localeCompare(a));
  const selected=years.includes(year)?year:'';
  const matching=items.filter(item=>{
    const period=semester(item.semesterCode);
    return (!half||period.half===half)&&(!selected||period.year===selected);
  });
  return {years,selected,matching};
}

export function cardState(item:PersonalItem,canInteract=true){
  const view='Xem phiếu';
  if(item.published)return {label:'Đã công bố',action:'Xem kết quả'};
  if(item.classLockedAt)return {label:'Lớp đã chốt',action:view};
  if(item.selfConfirmed)return {label:'Đã xác nhận',action:view};
  if(item.draftState==='HIDDEN')return {label:'Chưa mở',action:view};
  if(item.allowedActions.length&&!canInteract)return {label:'Chỉ xem',action:view};
  if(item.allowedActions.length)return item.draftState==='SAVED'
    ?{label:'Đã lưu nháp',action:'Tiếp tục đánh giá'}:{label:'Đang mở',action:'Tự đánh giá'};
  return {label:Date.now()>=Date.parse(item.effectiveSelfDeadline)?'Đã hết hạn':'Chỉ xem',action:view};
}
