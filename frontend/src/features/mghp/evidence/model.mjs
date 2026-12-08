/** Uses the registered dossier version; never chooses a newer selectable policy. */
export function registeredPolicyVersion(application){
 const id=application?.policyVersionId;
 if(!/^[1-9]\d*$/.test(String(id??'')))throw new Error('Hồ sơ chưa có phiên bản chính sách đã đăng ký. Vui lòng đọc lại dữ liệu.');
 return String(id);
}
/** @type {Record<string,string>} */
export const stateLabels={needed:'Chưa gửi yêu cầu',waiting:'Chờ sinh viên',verification:'Chờ xác minh',satisfied:'Đã đủ căn cứ',unsatisfied:'Chưa đáp ứng',overdue:'Quá hạn',expiring:'Sắp hết hạn',missing_dates:'Cần xác minh ngày',paper_expired:'Giấy đã hết hạn',open:'Chờ sinh viên',responded:'Chờ xác minh',completed:'Đã xử lý',cancelled:'Đã hủy',expired:'Quá hạn'};
/** @type {Record<string,string>} */
export const outcomeLabels={all_satisfied:'Đã đáp ứng đầy đủ',partly_unsatisfied:'Đã xử lý · còn giấy chưa đáp ứng',no_response:'Không phản hồi đúng hạn',cancelled:'Đã hủy yêu cầu'};
/** @type {Record<string,string>} */
export const checkLabels={form:'Hình thức và thẩm quyền',content:'Nội dung phù hợp',validity:'Hiệu lực phù hợp',subject:'Đúng người được chứng minh',hard_copy:'Đã đối chiếu bản cứng'};
/** @type {Record<string,string>} */
export const ruleLabels={initialRequired:'Nộp lần đầu',eachSemester:'Nộp lại mỗi học kỳ',eachAcademicYear:'Nộp lại mỗi năm học',trackActualExpiry:'Theo dõi ngày hết hạn thực tế',onConditionChange:'Cập nhật khi điều kiện thay đổi',allowManual:'Chuyên viên có thể yêu cầu riêng',requireFullPeriod:'Chứng minh đủ thời gian xét'};
/** @returns {Record<string,any>} */
export function latestChecks(checks=[]){/** @type {Record<string,any>} */ const current={};for(const c of checks)current[c.kind]=c;return current;}
export function hasPreparedPdf(entry){return entry?.mode==='provided'?!!entry.fileId:entry?.mode==='reused'&&!!entry.sourceDocumentId;}
export function paperSignal(row,today){
 if(row.expiryKind==null||row.expiryKind==='unknown')return 'missing_dates';
 if(row.expiryKind!=='dated'||!row.expiresOn)return null;
 const end=new Date(today+'T00:00:00Z');end.setUTCDate(end.getUTCDate()+30);
 return row.expiresOn<today?'paper_expired':row.expiresOn<=end.toISOString().slice(0,10)?'expiring':null;
}
export function workState(row,now=new Date()){
 if(['open','expired'].includes(row.requestStatus)&&row.deadline&&new Date(row.deadline)<now)return 'overdue';
 return row.status;
}
export function officialResponse(request,draft,operationId){return {operationId,revisionId:request.revisionId,items:request.items.map(item=>{
 const entry=draft[item.id]??{},mode=entry.mode??'missing';return {itemId:item.id,mode,fileId:mode==='provided'?entry.fileId??null:null,
 sourceDocumentId:mode==='reused'?entry.sourceDocumentId??null:null,documentNumber:mode==='provided'?entry.documentNumber||null:null,
 issuer:mode==='provided'?entry.issuer||null:null,issuedOn:mode==='provided'?entry.issuedOn||null:null,expiresOn:mode==='provided'?entry.expiresOn||null:null};
})};}
export function verificationInput(item,metadata,result,reason){return {result,reason:result==='unsatisfied'?reason.trim():null,
 expiryKind:metadata.expiryKind??'unknown',issuedOn:metadata.issuedOn||null,expiresOn:metadata.expiryKind==='dated'?metadata.expiresOn||null:null,
 proofFrom:metadata.proofFrom||null,proofUntil:metadata.proofUntil||null,
 checkIds:Object.values(latestChecks(item.checks)).map(c=>c.id),sourceConfirmationId:metadata.sourceConfirmationId||null};}
/** @type {Record<string,string>} */
export const errorLabels={EVIDENCE_UPDATE_WORKFLOW_MOVED:"Cập nhật giấy sau công bố đã chuyển sang Quản lý minh chứng và yêu cầu bổ sung.",EVIDENCE_CONTEXT_LOCKED:'Nguồn của đợt này đã chốt. Chỉ được xem lại dữ liệu.',EVIDENCE_NOT_PUBLISHED:'Chỉ cập nhật giấy trên hồ sơ đã công bố.',EVIDENCE_POLICY_MISMATCH:'Chính sách hoặc học kỳ chưa phù hợp với hồ sơ và đợt xét.',EVIDENCE_ALREADY_PLANNED:'Nghĩa vụ này đã có. Mở lại công việc đang tồn tại để xử lý.',SUPPLEMENT_ACTIVE_EXISTS:'Hồ sơ đang có một yêu cầu bổ sung. Kết thúc yêu cầu đó trước khi gửi yêu cầu tiếp.',SUPPLEMENT_CONTENT_LOCKED:'Yêu cầu đã nhận phản hồi hoặc đã qua hạn. Không thể sửa nội dung đã gửi.',SUPPLEMENT_DEADLINE_PASSED:'Đã hết hạn nộp. Liên hệ chuyên viên để được xem xét gia hạn; hệ thống chưa nhận phản hồi.',SUPPLEMENT_NOT_READY:'Cần xử lý xong các giấy trong yêu cầu trước khi kết thúc.',SUPPLEMENT_EXCEPTION_NOT_ALLOWED:'Không thể gia hạn ở bước hiện tại. Kiểm tra hạn nộp và nguồn đã chốt.',EVIDENCE_CHECKS_INCOMPLETE:'Chưa đủ kết quả kiểm tra cho đúng bản giấy. Kiểm các mục còn thiếu trước khi xác nhận.',EVIDENCE_PERIOD_NOT_COVERED:'Giấy chưa đủ căn cứ cho toàn bộ thời gian xét của học kỳ, hoặc còn nghĩa vụ nộp giấy mới.',EVIDENCE_SOURCE_CONFLICT:'Căn cứ hoặc phiên bản không còn khớp. Đọc lại dữ liệu trước khi xử lý tiếp.',EVIDENCE_WORKFLOW_REQUIRED:'Giấy cập nhật sau công bố được xử lý tại Quản lý minh chứng và yêu cầu bổ sung.'};
