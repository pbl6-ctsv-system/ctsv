import {id} from './validation.mjs';
/** Old hocKyNguonId already identified Foundation, unlike legacy JSON semesterId. */
export const roundScreens={'overview':'Tổng quan đợt','pham-vi-cau-hinh':'Phạm vi cấu hình','quy-nhom':'Quỹ nhóm','chay-xet':'Chạy xét và lịch sử','xuat-truoc-hoi-dong':'Xuất trước Hội đồng','ket-qua-hoi-dong':'Kết quả Hội đồng'};
export function groupedLocation(search){
 const q=new URLSearchParams(search),canonical=q.get('hocKyId'),old=q.get('hocKyNguonId'),roundId=q.get('dotXetId'),semesterId=canonical??old,runId=q.get('lanXetId'),requested=q.get('manHinh')??(runId?'chay-xet':'overview'),screen=requested==='du-lieu-sinh-vien'?'overview':requested;
 const bad=['hocKyId','hocKyNguonId','dotXetId','manHinh','lanXetId'].some(k=>q.getAll(k).length>1)
  ||canonical!==null&&old!==null&&canonical!==old||semesterId!==null&&!id(semesterId)||roundId!==null&&!id(roundId)
  ||!Object.hasOwn(roundScreens,screen)||q.has('manHinh')&&!roundId||runId!==null&&(!roundId||!id(runId));
 return{semesterId,roundId,screen,error:bad?'Đường dẫn học kỳ, đợt xét hoặc màn hình không hợp lệ. Hãy chọn lại học kỳ.':''};
}
/** @param {string} search @param {string} screen @param {string|null} runId */
export function roundScreenSearch(search,screen,runId=null){
 const loc=groupedLocation(search);if(loc.error||!loc.roundId||!Object.hasOwn(roundScreens,screen)||runId!==null&&!id(runId))throw new Error('Đường dẫn đợt xét không hợp lệ.');
 const q=new URLSearchParams();if(loc.semesterId)q.set('hocKyId',loc.semesterId);q.set('dotXetId',loc.roundId);
 if(screen!=='overview')q.set('manHinh',screen);if((screen==='chay-xet'||screen==='xuat-truoc-hoi-dong'||screen==='ket-qua-hoi-dong')&&runId)q.set('lanXetId',runId);
 return'?'+q.toString();
}
