export const STORE='ctsv.prototype.p12.v1';
export const students=[
 {id:'sv-an',code:'DEMO-P12-001',name:'Nguyễn Minh An',className:'23T_Nhat1',policy:'M2',policyName:'Sinh viên khuyết tật',rate:'100%',from:'01/09/2026',to:'31/01/2027'},
 {id:'sv-yen',code:'DEMO-P12-002',name:'Trần Hải Yến',className:'23KTHH1',policy:'M8',policyName:'Con cán bộ đang công tác',rate:'50%',from:'01/09/2026',to:'31/10/2026'},
 {id:'sv-bao',code:'DEMO-P12-003',name:'Lê Quốc Bảo',className:'23DT1',policy:'M2',policyName:'Sinh viên khuyết tật',rate:'100%',from:'01/09/2026',to:'31/01/2027'},
 {id:'sv-ha',code:'DEMO-P12-004',name:'Phạm Thu Hà',className:'23QLCN1',policy:'M9',policyName:'Con cán bộ đã nghỉ hưu',rate:'25%',from:'01/09/2026',to:'31/01/2027'}
];
export const rounds=[
 {id:'round-current',name:'Xét MGHP bổ sung học kỳ I · SYNTHETIC',code:'DEMO-P12-HKI-D2',semester:'2026-1',semesterName:'Học kỳ I · 2026–2027',decision:'DEMO-126/QĐ-CTSV',decisionDate:'25/11/2026',revision:2,planned:'27/11/2026 — 30/11/2026',published:false},
 {id:'round-previous',name:'Xét MGHP đầu học kỳ I · SYNTHETIC',code:'DEMO-P12-HKI-D1',semester:'2026-1',semesterName:'Học kỳ I · 2026–2027',decision:'DEMO-091/QĐ-CTSV',decisionDate:'01/09/2026',revision:2,planned:'01/09/2026 — 05/09/2026',published:true},
 {id:'round-old',name:'Xét MGHP học kỳ II · SYNTHETIC',code:'DEMO-P12-HKII',semester:'2025-2',semesterName:'Học kỳ II · 2025–2026',decision:'DEMO-032/QĐ-CTSV',decisionDate:'06/02/2026',revision:2,planned:'06/02/2026 — 10/02/2026',published:true}
];
export const scenarios=[['normal','Luồng thông thường'],['unsigned','Quyết định còn thiếu chữ ký PHT'],['support','P11 đang cần Admin hỗ trợ'],['integrity','PDF chưa đáp ứng kiểm tra toàn vẹn'],['known-wrong','Bộ văn bản đã được xác định sai'],['stale','Dữ liệu đổi khi đang xác nhận'],['publish-error','Lỗi ghi nhận công bố'],['lost-response','Đã ghi nhận, mất phản hồi công bố'],['portal-error','Công bố xong, Portal chưa cập nhật được'],['student-empty','Sinh viên chưa có kết quả công bố'],['student-error','Sinh viên gặp lỗi tải kết quả'],['identity','Sinh viên chưa khớp danh tính']];
export function initial(){return {role:'staff',scenario:'normal',view:'publish-list',semester:'2026-1',roundFilter:'',status:'all',selected:'round-current',tab:'documents',search:'',policyFilter:'',published:false,portal:'pending',publicNote:'',publicationCode:null,publishedAt:null,unknown:false,commits:0,studentTab:'current',studentSemester:'2026-1',studentId:'sv-yen'};}
export function dayTime(){return new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'short',timeZone:'Asia/Ho_Chi_Minh'}).format(new Date());}
export const safe=value=>String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
export function isPublished(state,round){return round.id!=='round-current'||state.published;}
export function problems(state){switch(state.scenario){case 'unsigned':return ['Quyết định còn chờ Phó Hiệu trưởng ký.'];case 'support':return ['Kết quả ký đang chờ bộ phận quản trị hỗ trợ; chưa có PDF cuối được lưu đầy đủ.'];case 'integrity':return ['Bản PDF quyết định chưa khớp bằng chứng toàn vẹn của bộ đã chốt.'];case 'known-wrong':return ['Bộ văn bản đã được xác định có sai sót. Không được công bố bộ này.'];default:return [];}}
