import type { FacultyReceipt, ReceiptProgress } from '../../types/recommendations';
import { Badge, Button, StateView, Table } from '../../ui';
import styles from '../../pages/Recommendations.module.css';
export function FacultyReportInboxTab({
  progress,
  onView,
}: {
  progress: ReceiptProgress;
  onView: (row: FacultyReceipt) => void;
}) {
  return (
    <section className={styles.stack}>
      <p className={styles.progress}>{progress.nhanTienDo}</p>
      {!progress.items.length ? (
        <StateView state="empty" title="Chưa có Khoa trong đợt" />
      ) : (
        <Table
          caption="Tiếp nhận báo cáo các Khoa"
          rows={progress.items}
          rowKey={r => r.maKhoa}
          columns={[
            { key: 'faculty', label: 'Khoa', render: r => r.tenKhoa },
            {
              key: 'state',
              label: 'Trạng thái nộp',
              render: r => (
                <Badge tone={r.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? 'success' : 'neutral'}>
                  {r.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? 'Đã gửi CTSV' : 'Chưa gửi'}
                </Badge>
              ),
            },
            {
              key: 'date',
              label: 'Ngày gửi CTSV',
              render: r =>
                r.ngayGuiCtsv
                  ? new Date(r.ngayGuiCtsv).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })
                  : '—',
            },
            { key: 'count', label: 'Kiến nghị gửi CTSV', numeric: true, render: r => r.soKienNghiGuiCtsv },
            {
              key: 'pdf',
              label: 'PDF báo cáo Khoa',
              render: r =>
                r.trangThai === 'HOAN_TAT_DA_GUI_CTSV' && r.tepPdfDaKyId ? (
                  <Button size="sm" onClick={() => onView(r)}>
                    Xem / Tải PDF
                  </Button>
                ) : r.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? (
                  'PDF chưa sẵn sàng'
                ) : (
                  '—'
                ),
            },
          ]}
        />
      )}
    </section>
  );
}
