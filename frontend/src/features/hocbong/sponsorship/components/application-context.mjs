const states=['AVAILABLE','SEMESTER_UNAVAILABLE','SEMESTER_AMBIGUOUS','ACADEMIC_UNAVAILABLE','ACADEMIC_AMBIGUOUS','SCORES_INCOMPLETE'];
const object=v=>v!==null&&typeof v==='object'&&!Array.isArray(v),text=(v,max)=>typeof v==='string'&&!!v.trim()&&v.length<=max;
const id=v=>typeof v==='string'&&/^[1-9][0-9]*$/.test(v);
const score=(v,max)=>v===null||typeof v==='string'&&/^\d+(?:\.\d{1,10})?$/.test(v)&&Number(v)<=max;
const bad=()=>{throw Error('Thông tin đối chiếu hồ sơ chưa hợp lệ. Vui lòng thử đọc lại.');};
export function parseAcademic(v){
 if(!object(v)||!/^\d{4}-\d{2}-\d{2}$/.test(v.referenceDate)||!states.includes(v.status)||v.semesterId!==null&&!id(v.semesterId)||v.semesterName!==null&&!text(v.semesterName,512)||v.academicYear!==null&&!text(v.academicYear,512)||!score(v.average,10)||!score(v.conduct,100))bad();
 if(v.status==='AVAILABLE'&&(v.semesterId===null||v.average===null||v.conduct===null)||['SEMESTER_UNAVAILABLE','SEMESTER_AMBIGUOUS','ACADEMIC_UNAVAILABLE','ACADEMIC_AMBIGUOUS'].includes(v.status)&&(v.average!==null||v.conduct!==null))bad();
 return v;
}
export function parseApplicationContext(v,applicationId){if(!object(v)||v.applicationId!==applicationId||!object(v.notice)||!text(v.notice.content,20000)||!text(v.notice.conditions,10000))bad();parseAcademic(v.academic);return v;}
export function academicIssue(status){return {SEMESTER_UNAVAILABLE:'Chưa xác định được học kỳ chứa ngày nộp hồ sơ từ mốc thời gian của học kỳ.',SEMESTER_AMBIGUOUS:'Có nhiều học kỳ trùng ngày nộp hồ sơ. Cần kiểm tra mốc học kỳ tại nguồn.',ACADEMIC_UNAVAILABLE:'Chưa có bản ghi học vụ trong học kỳ này.',ACADEMIC_AMBIGUOUS:'Có nhiều bản ghi học vụ trong cùng học kỳ. Cần kiểm tra tại nguồn.',SCORES_INCOMPLETE:'Điểm còn thiếu hoặc ngoài khoảng hợp lệ tại nguồn; phần chưa xác định được để trống.'}[status]??'';}
export const formatAcademicScore=v=>v==null?'—':new Intl.NumberFormat('vi-VN',{maximumFractionDigits:2}).format(Number(v));
