/** @typedef {{id:string,label:string,path:string}} NavigationItem */
const pages=Object.freeze([
 {kind:'classMinutes',codes:['shcn.bienBanLop.read'],item:{id:'shcn-class-minutes',label:'Biên bản cấp lớp',path:'/shcn/bien-ban-lop'}},
 {kind:'facultyReports',codes:['shcn.baoCaoKhoa.read'],item:{id:'shcn-faculty-reports',label:'Báo cáo tổng hợp Khoa',path:'/shcn/bao-cao-khoa'}},
 {kind:'recommendations',codes:['shcn.kienNghi.read'],item:{id:'shcn-recommendations',label:'Tiếp nhận & Phân loại kiến nghị',path:'/shcn/kien-nghi'}},
 {kind:'rounds',codes:['shcn.dot.read','shcn.dot.prepare'],item:{id:'shcn-rounds',label:'Quản lý đợt SHCN',path:'/shcn/dot-sinh-hoat'}},
 {kind:'faculty',codes:['shcn.phanCongKhoa.read','shcn.phanCongKhoa.prepare','shcn.phanCongKhoa.submit'],item:{id:'shcn-assignments',label:'Phân công GVCN',path:'/shcn/phan-cong-gvcn'}},
 {kind:'consolidated',codes:['shcn.phanCongTongHop.read','shcn.phanCongTongHop.prepare','shcn.phanCongTongHop.submit','shcn.phanCongTongHop.confirm','shcn.phanCongTongHop.sign'],item:{id:'shcn-consolidated-assignments',label:'Tổng hợp phân công GVCN',path:'/shcn/phan-cong-tong-hop'}},
]);
/** @param {ReadonlyArray<{code:string,active:boolean}>} functions */
function candidates(functions){const active=new Set(functions.filter(f=>f.active===true).map(f=>f.code));return pages.filter(p=>p.codes.some(code=>active.has(code)));}
/** @param {ReadonlyArray<{code:string,active:boolean}>} functions */
export function hasShcnNavigation(functions){return candidates(functions).length>0;}
/**
 * Only probe SHCN for an eligible profile. The backend still decides each capability.
 * Students come from the verified CTSV identity, not an IAM role name.
 * @param {ReadonlyArray<{code:string,active:boolean}>} functions
 * @param {string|null} studentId
 */
export function shouldLoadShcnNavigation(functions,studentId){
 return (typeof studentId==='string'&&studentId.length>0)
  ||hasShcnNavigation(functions)
  ||functions.some(permission=>permission.active===true&&permission.code==='shcn.lichHop.readOwn');
}
/**
 * IAM codes select which existing read operations to call; only their server response grants a menu.
 * This compatibility boundary does not synthesize Foundation AUTHZ grants or change route guards.
 * @param {ReadonlyArray<{code:string,active:boolean}>} functions
 * @param {{rounds?:()=>Promise<any>,faculty?:()=>Promise<any>,consolidated?:()=>Promise<any>,classMinutes?:()=>Promise<any>,facultyReports?:()=>Promise<any>,recommendations?:()=>Promise<any>,mySchedules?:()=>Promise<any>}} probes
 * @param {AbortSignal} signal
 * @returns {Promise<{items:readonly NavigationItem[],error:boolean,sessionEnded:boolean}>}
 */
export async function loadShcnNavigation(functions,probes,signal){
 signal.throwIfAborted();const selected=[...candidates(functions)];
 // Students are identified by Foundation, without requiring an IAM SHCN role.
 if(probes.mySchedules)selected.push({kind:'mySchedules',item:{id:'shcn-schedules',label:'Lịch sinh hoạt của tôi',path:'/shcn/lich-hop'}});
 const results=await Promise.allSettled(selected.map(p=>probes[p.kind]()));signal.throwIfAborted();
 const items=[];let error=false,sessionEnded=false;
 results.forEach((result,index)=>{
  if(result.status==='rejected'){sessionEnded ||= result.reason?.status===401;error ||= result.reason?.status!==403;return;}
  const value=result.value;sessionEnded ||= value?.sessionEnded===true;error ||= value?.error===true;
  const allowed=selected[index].kind==='mySchedules'?value?.xemLich===true:selected[index].kind==='faculty'
   ?Array.isArray(value?.khoa)&&value.khoa.some(k=>k.duocDoc===true||k.duocLapNhap===true)
   :value?.read===true;
  if(allowed)items.push(selected[index].item);
 });
 return {items:sessionEnded?[]:items,error:!sessionEnded&&error,sessionEnded};
}
