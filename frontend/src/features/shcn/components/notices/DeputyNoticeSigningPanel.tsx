import { useState } from 'react';
import type { PdfGeometry } from '../../../../shared/ui/pdf';
import type { NoticeDossier } from '../../types/round-notices';
import { canSelectNoticePage, noticeReason } from '../../model/round-notice.mjs';
import { Banner, Button, Card, Textarea } from '../../ui';
import styles from './RoundNotice.module.css';
export function DeputyNoticeSigningPanel({
  dossier,
  page,
  selection,
  disabled,
  signedVisible,
  onSign,
  onReturn,
  onReconcile,
  onRead,
}: {
  dossier: NoticeDossier;
  page: number;
  selection: PdfGeometry | null;
  disabled: boolean;
  signedVisible: boolean;
  onSign: () => void;
  onReturn: () => void;
  onReconcile: (reason: string) => void;
  onRead: () => void;
}) {
  const [reason, setReason] = useState(''),
    [validation, setValidation] = useState('');
  const working = ['queued', 'signing'].includes(dossier.yeuCauKy?.status ?? ''),
    waiting = dossier.trangThai === 'CHO_PHO_PHONG_DUYET_KY';
  return (
    <aside className={styles.sidebar}>
      <Card title={waiting ? 'Duyệt & ký số' : 'Kết quả duyệt ký'}>
        <div className={styles.actions}>
          {dossier.yeuCauKy?.errorCode && (
            <Banner tone="warning" title="Phiên ký chưa hoàn tất">
              Thử đọc lại hồ sơ để kiểm tra kết quả. Nếu hệ thống cho phép đối soát, dùng phiên hiện tại để
              tiếp tục.
            </Banner>
          )}
          {working && (
            <div role="status">
              <p>Phiên ký đang xử lý. Hệ thống đang đọc lại trạng thái.</p>
              <progress aria-label="Tiến trình ký thông báo" />
            </div>
          )}
          {waiting && dossier.choPhepKy && (
            <>
              <p>Đặt chữ ký trong phần Thông báo (trang 1–{dossier.soTrangThongBao}).</p>
              <p>
                {selection
                  ? `Đã chọn vùng ký ở trang ${selection.page}.`
                  : 'Đi tới trang Thông báo và kéo chọn vùng ký trên PDF.'}
              </p>
              {page > dossier.soTrangThongBao && (
                <Banner tone="warning" title="Đang xem trang Phụ lục">
                  Quay lại phần Thông báo để chọn vùng và ký.
                </Banner>
              )}
              <Button
                variant="primary"
                icon="signature"
                disabled={
                  disabled ||
                  signedVisible ||
                  !selection ||
                  selection.page !== page ||
                  !canSelectNoticePage(dossier, page, true)
                }
                onClick={onSign}
              >
                Duyệt & ký số
              </Button>
            </>
          )}
          {waiting && dossier.choPhepTraLai && (
            <Button variant="danger" disabled={disabled} onClick={onReturn}>
              Trả lại kèm lý do
            </Button>
          )}
          {waiting && dossier.choPhepDoiSoat && (
            <form
              className={styles.actions}
              onSubmit={e => {
                e.preventDefault();
                try {
                  const text = noticeReason(reason);
                  setValidation('');
                  onReconcile(text);
                } catch (error) {
                  setValidation((error as Error).message);
                }
              }}
            >
              <p>Đối soát phiên hiện tại để kiểm tra và tiếp tục nhận PDF đã ký.</p>
              <Textarea
                label="Lý do đối soát"
                value={reason}
                onChange={e => {
                  setReason(e.target.value);
                  setValidation('');
                }}
                disabled={disabled}
                required
                maxLength={4000}
                hint={`${reason.length}/4000 ký tự`}
                error={validation}
              />
              <Button type="submit" disabled={disabled || !reason.trim()}>
                Đối soát phiên ký
              </Button>
            </form>
          )}
          {dossier.yeuCauKy?.status === 'unknown' && !dossier.choPhepDoiSoat && (
            <Banner tone="warning" title="Chưa xác định kết quả ký">
              Thử đọc lại; nếu trạng thái chưa thay đổi, liên hệ quản trị để đối chiếu phiên hiện tại.
            </Banner>
          )}
          <Button icon="refresh-cw" disabled={disabled} onClick={onRead}>
            Thử đọc lại
          </Button>
        </div>
      </Card>
    </aside>
  );
}
