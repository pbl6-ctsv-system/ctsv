export function reportQuery(view,filters,compare=[]){
 const q=new URLSearchParams({view});for(const key of ['academicYear','semesterId','roundId'])if(filters[key]&&!(key==='roundId'&&compare.length))q.set(key,filters[key]);
 if(compare.length)q.set('compareRoundIds',compare.join(','));return q;
}
export const percent=n=>n===null||n===undefined?'Chưa có dữ liệu':new Intl.NumberFormat('vi-VN',{maximumFractionDigits:1}).format(n)+'%';
export const count=n=>new Intl.NumberFormat('vi-VN').format(n??0);
export const dateTime=v=>v?new Intl.DateTimeFormat('vi-VN',{timeZone:'Asia/Ho_Chi_Minh',dateStyle:'short',...(String(v).length>10?{timeStyle:'short'}:{})}).format(new Date(v)):'Chưa ghi nhận';
/** @param {import('./types').Round[]} rounds */
export const comparisonRows=rounds=>rounds.map(r=>({id:r.id,label:r.name,applications:r.totals.applicationCount,students:r.totals.studentCount,granted:r.totals.grantedStudentCount,rate:r.totals.grantRate}));
