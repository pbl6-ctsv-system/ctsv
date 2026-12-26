import { classLabel as displayClass } from '../shared/display';
import type { ReconciliationDecision, ReconciliationRow } from '../api/reconciliation';

export const phases = [
  { value: '', label: 'Tất cả' },
  { value: 'UPLOAD', label: 'Tải lên' },
  { value: 'SIGN', label: 'Ký số' },
  { value: 'SAVE', label: 'Lưu bản ký' },
] as const;

export const states = { UPLOAD: 'Chờ xác minh tải lên', SIGN: 'Chờ xác minh ký', SAVE: 'Chờ lưu bản ký' };
export const roles = { lop_truong: 'Lớp trưởng', gvcn: 'GVCN', khoa: 'Đại diện Khoa' };
export const documents = { BIEN_BAN: 'Biên bản', BANG_TONG_HOP: 'Bảng tổng hợp' };
export function classLabel({context}: ReconciliationRow) {
  return displayClass(context, 'Chưa có tên lớp');
}

export const instructions = {
  recordUploadedDocument: 'Đã xác minh tài liệu trên CA. Sau khi ghi nhận, người ký có thể tiếp tục mà không cần tải lên lại.',
  acceptSigningReceipt: 'Đã xác minh biên nhận. Tiếp nhận sẽ chuyển lượt sang bước lưu bản ký. Hồ sơ chưa hoàn tất ký số.',
  confirmNotExecuted: 'CA xác nhận yêu cầu chưa thực hiện và không thể thực hiện muộn. Đóng lượt cũ để người ký có thể tạo lượt mới khi đủ điều kiện.',
  retrySave: 'Đã có biên nhận hợp lệ. Hệ thống sẽ kiểm tra và lưu bản đã ký, không gửi thêm yêu cầu ký.',
};

export const actionLabels = {
  recordUploadedDocument: 'Ghi nhận tệp đã tải',
  acceptSigningReceipt: 'Tiếp nhận biên nhận',
  confirmNotExecuted: 'Xác nhận chưa thực hiện',
  retrySave: 'Thử lưu lại',
};

export function resultMessage(result: ReconciliationDecision) {
  switch (result.state) {
    case 'SIGNED': return 'Đã lưu bản ký.';
    case 'UPLOAD_RESOLVED': return 'Đã ghi nhận tệp tải lên. Người ký có thể xem lại và ký.';
    case 'FAILED': return 'Đã xác nhận yêu cầu chưa được thực hiện và đóng lượt cũ.';
    case 'PENDING_SAVE': return result.action === 'retrySave'
      ? 'Đã ghi nhận lần thử lưu. Bản ký vẫn đang chờ lưu.'
      : 'Đã tiếp nhận biên nhận. Bản ký đang chờ lưu.';
  }
}
