import {id,record} from './validation.mjs';
const uuid=v=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(v);
const hash=v=>typeof v==='string'&&/^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/.test(v);
const key=(account,round,run)=>`ctsv.hocbong.export-intent:${account}:${round}:${run}`;
// Only command references; no token, names, grades, tuition or workbook in browser storage.
export function storeExportIntent(storage,intent){storage.setItem(key(intent.accountId,intent.roundId,intent.runId),JSON.stringify(intent));}
export function removeExportIntent(storage,account,round,run){storage.removeItem(key(account,round,run));}
export function restoreExportIntent(storage,account,round,run){
 const raw=storage.getItem(key(account,round,run));if(!raw)return null;
 try{const v=record(JSON.parse(raw)),s=record(v?.input?.selection);if(!v||v.accountId!==account||v.roundId!==round||v.runId!==run||!id(round)||!id(run)||!hash(v.input?.resultHash)||!uuid(v.selectionRequestId)||!uuid(v.exportRequestId)||!(v.selectionId===null||id(v.selectionId))||!s||!(s.mode==='all'&&Object.keys(s).length===1||s.mode==='explicit'&&Object.keys(s).length===2&&Array.isArray(s.resultIds)&&s.resultIds.every(id)&&new Set(s.resultIds).size===s.resultIds.length))throw Error();return v;}
 catch{throw new Error('Thông tin yêu cầu xuất trong phiên không hợp lệ. Hãy kiểm tra lịch sử trước khi thao tác tiếp.');}
}
/** Read only the chosen group's eligible prefix, in bounded pages, including hidden rows before the cut. */
export async function groupPrefix(loadPage,group,rank,resultHash,signal){
 const resultIds=[];let total=null;
 for(let page=0;page<=5000;page++){
  if(signal?.aborted)throw new DOMException('Aborted','AbortError');
  const data=await loadPage(page,group,signal);if(data.resultHash!==resultHash||total!==null&&data.totalElements!==total)throw new Error('Phiên kết quả đã thay đổi. Hãy mở lại lần xét.');total=data.totalElements;
  for(const row of data.items){if(row.status!=='DAT'||row.cohortId+':'+row.internalMajorId!==group||row.displayOrder!==resultIds.length+1)throw new Error('Thứ tự nhóm không hợp lệ. Chưa áp dụng lựa chọn.');if(row.displayOrder>rank)return resultIds;resultIds.push(row.id);if(resultIds.length===rank)return resultIds;}
  if((page+1)*data.size>=total)break;
 }
 throw new Error('Không tìm thấy đủ sinh viên tới vị trí đã chọn. Chưa áp dụng lựa chọn.');
}
export function replaceGroupSelection(currentIds,groupIds,prefix){const removed=new Set(groupIds);return{mode:'explicit',resultIds:[...new Set([...currentIds.filter(v=>!removed.has(v)),...prefix])]};}
// Preview IDs concatenate each group's selected IDs in the same manifest order as groups.
export function selectedInGroup(preview,key){let offset=0;for(const g of preview.groups){const end=offset+g.selectedCount;if(g.cohortId+':'+g.internalMajorId===key)return preview.resultIds.slice(offset,end);offset=end;}throw new Error('Nhóm không thuộc phiên kết quả.');}
