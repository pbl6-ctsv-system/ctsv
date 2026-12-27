import type {ClassStatus,ClassItem} from './classes';

export function confirmation({studentCount,selfConfirmedCount}:Pick<ClassItem,'studentCount'|'selfConfirmedCount'>){
  const remaining=studentCount-selfConfirmedCount;
  const percent=studentCount===0?null:remaining===0?100:Math.min(99,Math.round(100*selfConfirmedCount/studentCount));
  return {remaining,percent};
}
export function filters(visible:boolean):[ClassStatus,string][] {
  const all:[ClassStatus,string][]=[['ALL','Tất cả'],['WAITING_SELF','Chưa xác nhận'],
    ['WAITING_CLASS','Chờ lớp chấm'],['CLASS_SAVED','Lớp đã lưu'],['BLOCKING','Chặn chốt']];
  return visible?all:all.slice(0,2);
}
export function signing(state:string|null) {
  switch(state){
    case 'SIGNED':return 'Đã ký';
    case 'PREPARED':return 'Đã chuẩn bị';
    case 'IN_PROGRESS':return 'Đang ký';
    case 'PENDING_SAVE':return 'Chờ lưu';
    case 'PENDING_RECONCILIATION':return 'Chờ đối soát';
    default:return 'Chưa xác định';
  }
}
