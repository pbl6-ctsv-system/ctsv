import { ApiError } from '../auth/auth-client.mjs';

const messages: Record<string, string> = {
  UNAUTHENTICATED: 'Vui lòng đăng nhập.',
  TOKEN_MISSING: 'Phiên đăng nhập chưa được xác thực. Vui lòng đăng nhập lại.',
  TOKEN_EXPIRED: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
  TOKEN_REVOKED: 'Tài khoản hoặc phiên đăng nhập đã bị thu hồi. Vui lòng đăng nhập lại.',
  ACCOUNT_DISABLED: 'Tài khoản CTSV của bạn đã bị vô hiệu hóa. Vui lòng liên hệ Phòng CTSV.',
  CTSV_ACCESS_DENIED: 'Tài khoản chưa được kích hoạt quyền truy cập Cổng Công tác Sinh viên.',
  FORBIDDEN: 'Bạn không có quyền thực hiện thao tác này.',
  PERMISSION_DENIED: 'Bạn không có quyền thực hiện thao tác này.',
  PERMISSION_REVOKED_OR_CHANGED: 'Quyền truy cập của bạn vừa thay đổi. Hệ thống đang cập nhật lại danh mục chức năng.',
  FEATURE_DISABLED_BY_KILLSWITCH: 'Chức năng này đang tạm ngưng trên hệ thống. Vui lòng thử lại sau.',
  ACTION_FORBIDDEN_IN_STATE: 'Thao tác không hợp lệ trong trạng thái hiện tại của hồ sơ.',
  ROUND_READ_ONLY: 'Đợt đã kết thúc hoặc đang ở chế độ chỉ đọc.',
  NOT_FOUND: 'Không tìm thấy dữ liệu.',
  RESOURCE_NOT_FOUND: 'Không tìm thấy tài nguyên yêu cầu.',
  VERSION_CONFLICT: 'Dữ liệu đã thay đổi. Hãy đọc lại trước khi lưu.',
  ETAG_MISMATCH: 'Dữ liệu đã được người khác cập nhật. Vui lòng tải lại bản mới nhất.',
  PRECONDITION_REQUIRED: 'Thiếu điều kiện phiên bản dữ liệu (If-Match). Vui lòng tải lại trước khi lưu.',
  INVALID_PRECONDITION_HEADER: 'Thông tin phiên bản dữ liệu (If-Match) không hợp lệ.',
  IDEMPOTENCY_KEY_REUSED: 'Mã giao dịch đã được sử dụng cho yêu cầu khác.',
  IDEMPOTENCY_IN_PROGRESS: 'Yêu cầu cùng mã giao dịch đang được xử lý. Vui lòng chờ và đọc lại kết quả.',
  GRANT_TIME_OVERLAP: 'Khoảng thời gian cấp quyền bị chồng lấn với bản cấp hiện có.',
  GRANT_ALREADY_ENDED: 'Bản cấp quyền đã kết thúc hoặc bị thu hồi, không thể chỉnh sửa.',
  GRANT_ALREADY_ACTIVE: 'Bản cấp quyền đang có hiệu lực, không thể thay đổi ngày bắt đầu.',
  SELF_LOCKOUT_FORBIDDEN: 'Không thể tự thu hồi hoặc tự khóa quyền quản trị của chính bạn.',
  LAST_ADMIN_PROTECTED: 'Hệ thống phải duy trì tối thiểu một quản trị viên CTSV hoạt động vô thời hạn.',
  PROTECTED_PERMISSION_LOCKED: 'Quyền được bảo vệ hệ thống không thể tắt hoặc bỏ tích.',
  PROTECTED_ROLE_LOCKED: 'Vai trò được bảo vệ hệ thống không thể tắt hoặc sửa trái quy định.',
  TARGET_ACCOUNT_DISABLED: 'Tài khoản đích hiện đang bị khóa hoặc chưa có quyền vào CTSV.',
  GRANT_RECIPIENT_INELIGIBLE: 'Hồ sơ hiện tại không đủ điều kiện nhận vai trò này.',
  EMPLOYMENT_CONFIRMATION_REQUIRED: 'Hãy xác nhận cán bộ vẫn đang công tác trước khi cấp quyền.',
  STAFF_IDENTITY_REQUIRED: 'Vai trò này yêu cầu tài khoản đã gắn hồ sơ cán bộ.',
  SCOPE_CEILING_VIOLATION: 'Quyền chọn nằm ngoài phạm vi trần quyền của vai trò.',
  BUSINESS_STATE_CONFLICT: 'Trạng thái dữ liệu hiện tại không cho phép thực hiện thao tác này.',
  VALIDATION_ERROR: 'Dữ liệu nhập chưa hợp lệ. Vui lòng kiểm tra lại các trường đánh dấu.',
  SIS_SOURCE_CHANGED: 'Dữ liệu Đào tạo đã thay đổi. Đọc lại dữ liệu nguồn, kiểm tra và gửi lại; nội dung đang soạn vẫn được giữ.',
  SIS_SOURCE_INCOMPLETE: 'Chưa đủ dữ liệu Đào tạo để xác định sinh viên hoặc chương trình học. Liên hệ bộ phận CTSV để đối chiếu.',
  BENEFIT_PROGRAM_CONFLICT: 'Sinh viên đã được công nhận MGHP ở chương trình khác; không thể cấp thêm cho chương trình này.',
  BENEFIT_PROGRAM_UNVERIFIED: 'Chưa xác định được chương trình của quyền hưởng đã có. Cần đối chiếu lịch sử trước khi xử lý tiếp.',
  PAYLOAD_TOO_LARGE: 'Dữ liệu hoặc tệp tải lên vượt quá giới hạn cho phép.',
  UNSUPPORTED_MEDIA_TYPE: 'Định dạng dữ liệu hoặc tệp gửi lên không được hỗ trợ.',
  DEPENDENCY_UNAVAILABLE: 'Hệ thống đang tạm gián đoạn. Vui lòng thử lại sau.',
  INTERNAL_ERROR: 'Máy chủ gặp sự cố nội bộ. Vui lòng thử lại sau.',
  LOGIN_REQUIRED: 'Lượt làm mới phiên trước chưa được xác nhận. Vui lòng đăng nhập lại.',
};

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (Object.hasOwn(messages, error.code)) return messages[error.code];
    return error.status === 403 ? messages.FORBIDDEN : 'Không thể hoàn tất yêu cầu. Vui lòng kiểm tra lại thông tin.';
  }
  if (error instanceof Error) {
    return error.message;
  }
  return 'Có lỗi xảy ra. Vui lòng thử lại.';
}
