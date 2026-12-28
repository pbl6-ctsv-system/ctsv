export function assignmentError(error: unknown): string {
  const e = error as { code?: string; message?: string };
  const messages: Record<string, string> = {
    VERSION_CONFLICT: 'Dữ liệu đã thay đổi ở phiên khác. Hãy đọc bản mới để đối chiếu trước khi tiếp tục.',
    VALIDATION_ERROR: 'Có thông tin chưa hợp lệ. Hãy kiểm tra các trường được đánh dấu.',
    FORBIDDEN: 'Bạn không còn quyền thực hiện thao tác này.',
    NOT_FOUND: 'Không tìm thấy dữ liệu hoặc bạn không có quyền truy cập.',
    DEPENDENCY_UNAVAILABLE: 'Nguồn dữ liệu tạm thời chưa sẵn sàng. Hãy thử lại sau.',
    SHCN_DA_CO_BAN_NHAP: 'Năm học này đã có bản nháp. Hãy mở bản đó để chỉnh sửa hoặc xóa trước khi tạo mới.',
    SHCN_KHONG_CON_LA_NHAP: 'Danh sách đã khóa, không còn là bản nháp để chỉnh sửa.',
    SHCN_DANH_SACH_LOP_KHOA_TRONG: 'Chưa có lớp có sinh viên đủ điều kiện SHCN trong năm học này.',
    SHCN_CHUA_DU_100_PHAN_TRAM_LOP:
      'Cần phân công đủ các lớp có sinh viên đủ điều kiện SHCN trong năm học này.',
    SHCN_THAM_CHIEU_KHONG_CON_HOP_LE:
      'Có lớp hoặc giảng viên không còn hợp lệ. Hãy kiểm tra và cập nhật lại.',
    SHCN_NGUON_KE_THUA_KHONG_HOP_LE: 'Chỉ kế thừa bản đã gửi chuyên viên hoặc đã thay thế của cùng Khoa.',
    SHCN_HET_MIEN_PHIEN_BAN: 'Chưa thể tạo thêm phiên bản. Vui lòng liên hệ quản trị.',
    SHCN_CAN_REVIEW_GIOI_HAN: 'Danh sách nguồn vượt giới hạn xử lý hiện tại.',
    PAYLOAD_TOO_LARGE: 'Nội dung gửi vượt giới hạn 1 MiB.',
    UNSUPPORTED_MEDIA_TYPE: 'Dữ liệu gửi chưa đúng định dạng.',
    INTERNAL_ERROR: 'Chưa xác nhận được kết quả xử lý. Hãy đọc lại để đối chiếu.',
    UNAUTHENTICATED: 'Phiên đăng nhập đã hết hiệu lực. Vui lòng đăng nhập lại.',
    TOKEN_REVOKED: 'Phiên đăng nhập đã bị thu hồi. Vui lòng đăng nhập lại.',
  };
  return e.code
    ? (messages[e.code] ?? 'Chưa xử lý được yêu cầu. Hãy đọc lại dữ liệu để kiểm tra.')
    : (e.message ?? 'Kết nối bị gián đoạn. Chưa xác nhận được kết quả.');
}
