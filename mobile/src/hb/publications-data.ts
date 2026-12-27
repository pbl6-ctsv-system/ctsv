import type {Session} from '../auth/session';

const media='application/vnd.ctsv.hocbong.awards-signing-1+json';
const path='/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo';
const size=20;
type Publication={
  id:string;reviewId:string;roundName:string;publishedAt:string;
  file:{id:string;fileName:string;sha256:string};
};
type Page={items:Publication[];page:number;size:number;totalElements:number};
const id=(s:string)=>typeof s==='string'&&/^[1-9]\d{0,18}$/.test(s)&&BigInt(s)<=9223372036854775807n;
const text=(s:string)=>typeof s==='string'&&s.trim().length>0;
function valid(row:Publication){
  return row&&id(row.id)&&id(row.reviewId)&&text(row.roundName)
    &&text(row.publishedAt)&&Number.isFinite(Date.parse(row.publishedAt))
    &&row.file&&id(row.file.id)&&text(row.file.fileName)&&text(row.file.sha256)&&/^[a-f0-9]{64}$/.test(row.file.sha256);
}

export async function publications(session:Pick<Session,'read'>,page:number){
  if(!Number.isSafeInteger(page)||page<0||page*size>100000)throw Error('INVALID_PUBLICATIONS');
  const {value}=await session.read<Page>(path+'?page='+page+'&size='+size,media);
  if(!value||value.page!==page||value.size!==size||!Number.isSafeInteger(value.totalElements)
    ||value.totalElements<0||!Array.isArray(value.items)||!value.items.every(valid)
    ||value.items.length!==Math.min(size,Math.max(0,value.totalElements-page*size))
    ||new Set(value.items.map(row=>row.id)).size!==value.items.length)throw Error('INVALID_PUBLICATIONS');
  return {items:value.items,pages:Math.ceil(value.totalElements/size),hasNext:(page+1)*size<=100000&&(page+1)*size<value.totalElements};
}
