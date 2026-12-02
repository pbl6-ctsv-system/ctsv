import {id} from './validation.mjs';
/** Old hocKyNguonId already identified Foundation, unlike legacy JSON semesterId. */
export function groupedLocation(search){
 const q=new URLSearchParams(search),canonical=q.get('hocKyId'),old=q.get('hocKyNguonId'),roundId=q.get('dotXetId'),semesterId=canonical??old;
 const bad=['hocKyId','hocKyNguonId','dotXetId'].some(k=>q.getAll(k).length>1)
  ||canonical!==null&&old!==null&&canonical!==old||semesterId!==null&&!id(semesterId)||roundId!==null&&!id(roundId);
 return{semesterId,roundId,error:bad?'Đường dẫn học kỳ hoặc đợt xét không hợp lệ. Hãy chọn lại học kỳ.':''};
}
