import type { ReactNode } from 'react';
import type { ReportContext, ReportDetail } from '../../types/faculty-reports';
import { reportPresented, reportStatuses } from '../../model/faculty-reports.mjs';
import { Badge, Select, StateView } from '../../ui';
import styles from '../../pages/FacultyReports.module.css';

export function FacultyReportContextPicker({
  contexts,
  faculty,
  dotId,
  disabled = false,
  onChange,
}: {
  contexts: ReportContext[];
  faculty: string;
  dotId: string;
  disabled?: boolean;
  onChange: (faculty: string, dot: string) => void;
}) {
  const faculties = [...new Map(contexts.map(c => [c.maKhoa, c])).values()],
    rounds = contexts.filter(c => c.maKhoa === faculty);
  return (
    <div className={styles.filters}>
      {faculties.length > 1 ? (
        <Select
          label="Khoa"
          value={faculty}
          disabled={disabled}
          onChange={e => {
            const rows = contexts.filter(c => c.maKhoa === e.target.value);
            onChange(e.target.value, rows.length === 1 ? rows[0].dotId : '');
          }}
        >
          <option value="">Chọn Khoa</option>
          {faculties.map(c => (
            <option key={c.maKhoa} value={c.maKhoa}>
              {c.tenKhoa}
            </option>
          ))}
        </Select>
      ) : (
        faculties[0] && <Badge icon="building-2">{faculties[0].tenKhoa}</Badge>
      )}
      <Select
        label="Đợt sinh hoạt"
        value={dotId}
        disabled={disabled || !faculty}
        onChange={e => onChange(faculty, e.target.value)}
      >
        <option value="">{faculty ? 'Chọn đợt SHCN' : 'Chọn Khoa trước'}</option>
        {rounds.map(c => (
          <option key={c.dotId} value={c.dotId}>
            {c.tenDot}
          </option>
        ))}
      </Select>
    </div>
  );
}

export function FacultyReportSelectionState({ faculty }: { faculty: string }) {
  return (
    <StateView
      state="empty"
      title={faculty ? 'Chọn đợt SHCN để xem báo cáo' : 'Chọn Khoa để xem báo cáo'}
      detail={
        faculty
          ? 'Chọn đợt sinh hoạt ở phía trên để mở báo cáo của Khoa đã chọn.'
          : 'Chọn một Khoa ở phía trên. Nếu Khoa chỉ có một đợt SHCN, báo cáo sẽ được mở tự động.'
      }
    />
  );
}

export function FacultyReportReadView({ detail, pdf }: { detail: ReportDetail | null; pdf: ReactNode }) {
  if (!reportPresented(detail))
    return (
      <StateView
        state="empty"
        title="Chưa có báo cáo tổng hợp trình ký"
        detail="Báo cáo PDF sẽ hiển thị tại đây sau khi Thư ký khoa hoàn tất tổng hợp và ký gửi."
      />
    );
  return (
    <div className={styles.stack}>
      <div className={styles.actions}>
        <Badge tone={detail!.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? 'success' : 'neutral'}>
          {reportStatuses[detail!.trangThai]}
        </Badge>
      </div>
      {pdf}
    </div>
  );
}
