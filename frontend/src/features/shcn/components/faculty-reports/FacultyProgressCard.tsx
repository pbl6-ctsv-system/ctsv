import type { FacultyProgress, ReportAccess } from '../../types/faculty-reports';
import { canCreateFacultyReport } from '../../model/faculty-reports.mjs';
import { Badge, Button, Card, Table } from '../../ui';
import styles from '../../pages/FacultyReports.module.css';

export function FacultyProgressCard({
  progress,
  access,
  hasReport = false,
  busy = false,
  disabled = false,
  onCreate,
}: {
  progress: FacultyProgress;
  access: ReportAccess;
  hasReport?: boolean;
  busy?: boolean;
  disabled?: boolean;
  onCreate: () => void;
}) {
  const missing = progress.danhSachLop.filter(row => row.trangThaiBienBan !== 'HOAN_TAT'),
    ready = canCreateFacultyReport(progress, access);
  if (hasReport)
    return (
      <Badge tone="success">
        {progress.soLopHoanTat}/{progress.tongSoLop} lớp hoàn tất
      </Badge>
    );
  return (
    <Card
      title="Tiến độ biên bản trong Khoa"
      action={
        access.canPrepare ? (
          <Button variant="primary" disabled={disabled || busy || !ready} loading={busy} onClick={onCreate}>
            Khởi tạo báo cáo tổng hợp Khoa
          </Button>
        ) : undefined
      }
    >
      <div className={styles.body}>
        <p className={styles.progressLabel}>
          {progress.soLopHoanTat}/{progress.tongSoLop} lớp đã hoàn tất biên bản
        </p>
        <progress
          aria-label="Tiến độ biên bản Khoa"
          className={styles.progress}
          value={progress.soLopHoanTat}
          max={progress.tongSoLop || 1}
        />
        {!hasReport && (
          <p>
            {!progress.tongSoLop
              ? 'Khoa chưa có lớp trong đợt này.'
              : progress.soLopHoanTat < progress.tongSoLop
                ? 'Chỉ khởi tạo báo cáo khi toàn bộ lớp đã hoàn tất biên bản.'
                : access.canPrepare
                  ? 'Đã đủ điều kiện để lập báo cáo tổng hợp.'
                  : 'Chờ Thư ký khoa khởi tạo báo cáo tổng hợp.'}
          </p>
        )}
      </div>
      {!!missing.length && (
        <Table
          caption="Các lớp chưa hoàn tất biên bản"
          rows={missing}
          rowKey={r => r.lichHopId}
          columns={[
            { key: 'class', label: 'Lớp', render: r => r.tenLop || r.maLop },
            {
              key: 'state',
              label: 'Tình trạng biên bản',
              render: r =>
                ({
                  CHUA_LAP: 'Chưa lập',
                  DANG_SOAN: 'Đang soạn',
                  CHO_LOP_TRUONG_KY: 'Chờ Lớp trưởng ký',
                  CHO_GVCN_KY: 'Chờ GVCN ký',
                })[r.trangThaiBienBan] ?? 'Chưa hoàn tất',
            },
          ]}
        />
      )}
    </Card>
  );
}
