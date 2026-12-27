import type {Session} from '../auth/session';

type Meeting={
  lichHopId:string; tenDot:string; maHocKy:string; tenHocKy:string|null; namHoc:string|null;
  trangThaiDot:'DA_PHAT_HANH'; maLop:string; tenLop:string; tenGiaoVien:string;
  hinhThuc:'ONLINE'|'OFFLINE'; ngayHop:string; tietDau:number; tietCuoi:number;
  phongHienThi:string; laLopTruong:boolean; loaiHienThiGvcn:null; cheDoBanGiao:false; duocKyBienBan:false;
};
type Page={items:Meeting[];page:number;size:number;totalElements:number};

export function validTerm(term:string){
  return term.length<=32&&!/[\s\x00-\x1f\x7f-\x9f]/.test(term);
}
function text(s:unknown){return typeof s==='string'&&s.trim().length>0}
function validMeeting(row:Meeting,term:string){
  if(!row||row.trangThaiDot!=='DA_PHAT_HANH'||row.loaiHienThiGvcn!==null||
    row.cheDoBanGiao!==false||row.duocKyBienBan!==false||typeof row.laLopTruong!=='boolean')return false;
  if(![row.lichHopId,row.maHocKy,row.tenDot,row.maLop,row.tenLop,row.tenGiaoVien,row.phongHienThi,row.ngayHop].every(text)
    ||!/^\d{4}-\d{2}-\d{2}$/.test(row.ngayHop)||!Number.isFinite(Date.parse(row.ngayHop)))return false;
  return /^[1-9]\d{0,18}$/.test(row.lichHopId)&&(!term||row.maHocKy===term)
    &&[row.tenHocKy,row.namHoc].every(s=>s===null||typeof s==='string')
    &&new Date(row.ngayHop).toISOString().slice(0,10)===row.ngayHop
    &&(row.hinhThuc==='ONLINE'||row.hinhThuc==='OFFLINE')
    &&Number.isSafeInteger(row.tietDau)&&Number.isSafeInteger(row.tietCuoi)
    &&row.tietDau>0&&row.tietCuoi>=row.tietDau;
}

export async function schedule(session:Pick<Session,'get'>,term:string,page:number){
  const size=25;
  if(!validTerm(term)||!Number.isInteger(page)||page<0||page*size>100000)throw new Error('INVALID_FILTER');
  const query='?page='+page+'&size='+size+(term?'&maHocKy='+encodeURIComponent(term):'');
  const result=await session.get<Page>('/api/shcn/lich-cua-toi'+query);
  if(!result||result.page!==page||result.size!==size||!Number.isSafeInteger(result.totalElements)
    ||result.totalElements<0||!Array.isArray(result.items)
    ||result.items.length!==Math.max(0,Math.min(size,result.totalElements-page*size))
    ||!result.items.every(item=>validMeeting(item,term))
    ||new Set(result.items.map(item=>item.lichHopId)).size!==result.items.length)throw new Error('INVALID_SCHEDULE');
  return result;
}
