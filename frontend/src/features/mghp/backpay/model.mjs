/** @type {Record<string,string>} */
export const backpayErrors={
 BACKPAY_ROUND_NOT_READY:'Chỉ được truy lĩnh từ đợt MGHP đã Hoàn tất và có kết quả công bố.',
 BACKPAY_SOURCE_UNAVAILABLE:'Chưa đủ dữ liệu nguồn hoặc mốc học kỳ để rà soát an toàn. Vui lòng kiểm tra dữ liệu rồi thử lại.',
 BACKPAY_PERIOD_ALREADY_CONFIRMED:'Một kỳ của sinh viên đã được xác nhận truy lĩnh ở đợt khác. Hãy đọc lại danh sách kỳ.',
 BACKPAY_CONFIRMATION_CHANGED:'Xác nhận hoặc dữ liệu nguồn đã thay đổi. Hãy rà soát và xác nhận lại trước khi xuất.',
 BACKPAY_EXPORT_CONFLICT:'Mã xuất đã được dùng cho một danh sách khác. Hãy tạo lần xuất mới.',
 VERSION_CONFLICT:'Dữ liệu đã thay đổi từ khi mở trang. Hãy đọc lại dữ liệu, kiểm tra lựa chọn và xác nhận lại.',
 PRECONDITION_REQUIRED:'Chưa có phiên bản dữ liệu để xác nhận. Hãy mở lại chi tiết sinh viên.',
 FORBIDDEN:'Bạn chưa có quyền sử dụng chức năng truy lĩnh MGHP.',
 NOT_FOUND:'Không tìm thấy sinh viên hoặc bản ghi trong đợt đã chọn.',
 VALIDATION_ERROR:'Thông tin chưa hợp lệ. Kiểm tra lựa chọn kỳ và ghi chú không quá 2.000 ký tự.',
};
function decimalParts(value){const [whole,fraction='']=String(value??'0').split('.');if(!/^\d+$/.test(whole)||!/^\d{0,10}$/.test(fraction))throw new Error('Dữ liệu số tiền không hợp lệ.');return [whole,fraction];}
export function formatMoney(value){if(value===null||value===undefined)return 'Chưa có dữ liệu';const [whole,fraction]=decimalParts(value);const trimmed=fraction.replace(/0+$/,'');return whole.replace(/\B(?=(\d{3})+(?!\d))/g,'.')+(trimmed?','+trimmed:'')+' ₫';}
export function formatRate(value){const [w,f]=decimalParts(value??'0');const n=BigInt(w+f.padEnd(10,'0'))*100n;const whole=n/10000000000n,frac=(n%10000000000n).toString().padStart(10,'0').replace(/0+$/,'');return whole+(frac?','+frac:'')+'%';}
export function sumSelected(terms,ids){let sum=0n;const selected=new Set(ids);for(const t of terms)if(selected.has(t.semesterId)&&t.paidTuition!=null){const [w,f]=decimalParts(t.paidTuition);sum+=BigInt(w+f.padEnd(10,'0'));}return (sum/10000000000n).toString()+'.'+(sum%10000000000n).toString().padStart(10,'0');}
export function exportSelection(records,ids){return records.filter(r=>ids.has(r.studentId)).map(r=>({studentId:r.studentId,revision:r.revision}));}
export const periodLabel=t=>[t.semesterName,t.academicYear].filter(Boolean).join(' · ');
/** @type {Record<string,string>} */
export const reasonLabels={source_period_or_later:'Cùng kỳ / kỳ sau của đợt nguồn',positive_rate:'Đã có tỷ lệ MGHP',zero_tuition:'Học phí đã nộp bằng 0',source_unverified:'Dữ liệu nguồn cần kiểm tra',already_confirmed:'Đã xác nhận ở đợt khác'};
/** @type {Record<string,string>} */
export const exportLabels={not_exported:'Chưa xuất Excel',exported:'Đã xuất Excel',needs_export:'Cần xuất lại'};
