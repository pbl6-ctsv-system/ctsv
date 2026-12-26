import type { ClassItem } from '../api/classes';
import type { ClassProps, Location } from './ClassNavigation';
import { semesterLabel } from '../shared/semester';

export type Props = Pick<ClassProps,'client'|'onNavigate'|'historyOnly'> & {state:Location; leader:(view:LeaderView)=>React.ReactNode};
export type AdvisorView = Pick<Props,'client'|'onNavigate'|'state'> & {item:ClassItem; refresh:()=>void; lost:()=>void};
export type LeaderView = AdvisorView & {
  panelId:string;
  updated:(row:ClassItem)=>void; busy:(value:boolean)=>void;
  tabs:(select?:(section:Location['section'])=>void)=>React.ReactNode;
};
export const termOf = (item:ClassItem) => semesterLabel(item);
export const byName = new Intl.Collator('vi',{numeric:true});
export const isAdvisor = (row:ClassItem) => row.readRoles?.includes('gvcn') && !row.readRoles.includes('lop_truong');

export function work(item:ClassItem) {
  const h = item.handover;
  const leader=item.readRoles?.includes('lop_truong');
  if (!item.readRoles?.length || item.roundStatus==='PUBLISHED') return {order:5,label:''};
  if (h?.facultySignedAt) return {order:4,label:'Đã chuyển CTSV'};
  if (h?.submittedAt) return {order:4,label:'Đã chuyển Khoa'};
  if (!leader && item.advisorConfirmed) return {order:4,label:'Bạn đã ký đủ hai văn bản'};
  if (leader && !item.scoreVisible) return {order:3,label:'Chờ đánh giá cấp lớp'};
  if (leader && !item.classLockedAt) return {order:2,label:Date.parse(item.serverTime)>=Date.parse(item.classDeadline)
    ? 'Đã hết hạn chấm' : 'Đã chấm '+item.classScoredCount+'/'+item.studentCount};
  if (!item.classLockedAt) return {order:2,label:item.selfConfirmedCount+'/'+item.studentCount+' SV đã xác nhận'};
  if (!h?.dossierCreatedAt) return {order:3,label:leader?'Đã chốt điểm':'Chờ Lớp trưởng lập hồ sơ'};
  const states = leader ? [h.leaderMinutes,h.leaderSummary] : [h.advisorMinutes,h.advisorSummary];
  if (states.every(s=>s==='SIGNED')) return {order:4,label:leader && !item.advisorConfirmed?'Chờ GVCN ký':'Đã ký đủ hai văn bản'};
  if (states.includes('PENDING_SAVE')) return {order:0,label:'Chờ lưu bản ký'};
  if (states.includes('PENDING_RECONCILIATION')) return {order:0,label:'Cần đối chiếu chữ ký'};
  if (states.includes('IN_PROGRESS')) return {order:0,label:'Đang xử lý chữ ký'};
  if (states.includes(null)) return {order:1,label:'Kiểm tra trạng thái hồ sơ'};
  return {order:1,label:states[0]==='SIGNED' ? 'Còn Bảng tổng hợp cần ký' :
    states[1]==='SIGNED' ? 'Còn Biên bản cần ký' : 'Còn 2 văn bản cần ký'};
}
