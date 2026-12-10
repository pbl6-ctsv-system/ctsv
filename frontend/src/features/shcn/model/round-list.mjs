export function isRoundCreationBlocked(semester,items=[]){return semester?.coDotDangMo===true||items.some(row=>['NHAP','BI_TRA_LAI','CHO_PHO_PHONG_DUYET_KY'].includes(row.trangThai)&&(!semester||row.maHocKy===semester.ma));}
export function unavailableRoundSemester(semester){return semester.coDotDangMo?'Học kỳ đã có đợt đang mở':null;}
// Undefined selects the first item in the existing server id:desc order; null keeps All.
export async function readRoundSemester(load,code,signal){
 for(let page=0;;page++){
  if(signal?.aborted)throw new DOMException('Aborted','AbortError');
  const result=await load(code??'',page,signal);
  if(code===undefined)return result.items[0]??null;if(code===null)return null;
  const found=result.items.find(item=>item.ma===code);if(found)return found;
  if(!result.items.length||(page+1)*result.size>=result.totalElements)throw new Error('Học kỳ đang chọn không còn trong danh mục. Hãy chọn lại học kỳ.');
 }
}
