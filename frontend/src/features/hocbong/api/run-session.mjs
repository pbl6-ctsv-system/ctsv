import {id,record} from './validation.mjs';
// Only non-secret command metadata, scoped to the signed-in account. Never tokens or student data.
const key=(account,round)=>'ctsv.hocbong.run-intent:'+account+':'+round;
export function saveIntent(storage,intent){storage.setItem(key(intent.accountId,intent.roundId),JSON.stringify(intent));}
export function clearIntent(storage,account,round){storage.removeItem(key(account,round));}
export function loadIntent(storage,account,round){
 const raw=storage.getItem(key(account,round));if(!raw)return null;
 try{const v=record(JSON.parse(raw)),c=record(v?.command);if(!v||v.accountId!==account||v.roundId!==round||!id(round)||typeof v.tag!=='string'||!/^"[A-Za-z0-9_-]+"$/.test(v.tag)||!c||typeof c.requestId!=='string'||!(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(c.requestId))||![c.contextRevision,c.fundRevision].every(x=>typeof x==='string'&&/^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/.test(x)))throw new Error('Invalid saved intent');return{accountId:account,roundId:round,tag:v.tag,command:{requestId:c.requestId,contextRevision:String(c.contextRevision),fundRevision:String(c.fundRevision)}};}catch{throw new Error('Yêu cầu chạy xét lưu trong phiên không hợp lệ. Hãy kiểm tra lịch sử lần xét trước khi tiếp tục.');}
}
export function selectedRun(search){const q=new URLSearchParams(search),v=q.get('lanXetId');if(q.getAll('lanXetId').length>1||v!==null&&!id(v))throw new Error('Đường dẫn lần xét không hợp lệ. Hãy chọn lại từ lịch sử.');return v;}
export function pollDelay(run,failures=0){return Math.max(1000,failures?Math.min(30000,2000*2**Math.min(failures,4)):run.nextPollAfterSeconds*1000);}
