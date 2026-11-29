export const publicationLabel=c=>!c.publication?(c.canPublish?'Sẵn sàng công bố':'Chưa đủ điều kiện'):c.round?.status==='completed'?'Đợt đã hoàn tất':c.portalStatus==='pending'?'Đã công bố — đang cập nhật Portal':c.portalStatus==='ready'?'Đã công bố — đang hoàn tất đợt':c.portalStatus==='error'?'Đã công bố — Portal cần xử lý thêm':'Đã công bố';
export const portalLabel=s=>({ready:'Kết quả đã sẵn sàng trên Portal',pending:'Portal đang cập nhật kết quả',error:'Portal cần xử lý thêm',not_published:'Chưa công bố'}[s]??'Chưa xác định tình trạng Portal');
export const shortDate=value=>value?value.split('-').reverse().join('/'):'Chưa ghi';
export const rateLabel=value=>new Intl.NumberFormat('vi-VN',{style:'percent',maximumFractionDigits:3}).format(Number(value));
export function publicationError(e){
 const messages={PRECONDITION_FAILED:'Dữ liệu đã thay đổi. Đọc lại bản mới trước khi xác nhận công bố.',PRECONDITION_REQUIRED:'Cần đọc lại thông tin trước khi công bố.',PUBLICATION_NOT_READY:'Bộ văn bản chưa đủ điều kiện công bố. Đọc lại để xem điều kiện còn thiếu.',PUBLICATION_CONFLICT:'Dữ liệu công bố đã tồn tại hoặc không còn khớp. Hãy đọc lại kết quả.',PUBLICATION_PDF_INVALID:'PDF đã ký không khớp bằng chứng. Chưa công bố; liên hệ bộ phận quản trị kiểm tra.',READ_MODEL_UNAVAILABLE:'Kết quả chưa sẵn sàng để hiển thị. Vui lòng thử đọc lại sau.',IDENTITY_MAPPING_REQUIRED:'Chưa xác định được thông tin sinh viên của tài khoản. Vui lòng liên hệ CTSV.',DEPENDENCY_UNAVAILABLE:'Dịch vụ đang tạm gián đoạn. Vui lòng đọc lại trạng thái trước khi thao tác tiếp.'};
 if(e?.status===401)return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
 if(e?.status===403)return 'Tài khoản không có quyền truy cập chức năng này.';
 if(e?.status===412)return messages.PRECONDITION_FAILED;
 if(e?.status===409&&e?.code==='STUDENT_MAPPING_REQUIRED')return messages.IDENTITY_MAPPING_REQUIRED;
 return messages[e?.code]??(e?.status===400?'Thông tin chưa hợp lệ. Kiểm tra lại học kỳ và đợt đang chọn.':'Chưa nhận được kết quả thao tác. Hãy đọc lại trạng thái; không gửi công bố lần nữa khi chưa kiểm tra.');
}
