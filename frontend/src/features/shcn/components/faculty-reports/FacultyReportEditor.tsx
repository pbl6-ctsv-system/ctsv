import type { ReactNode } from 'react';
import type { ReportContent, ReportDetail, ReportSectionKey } from '../../types/faculty-reports';
import { reportSections } from '../../model/faculty-reports.mjs';
import { formatSemester } from '../../model/class-minutes.mjs';
import { Card, Table, Textarea } from '../../ui';
import styles from '../../pages/FacultyReports.module.css';

export function FacultyReportEditor({
  detail,
  draft,
  readOnly,
  disabled = false,
  errors = {},
  recommendations,
  onChange,
}: {
  detail: ReportDetail;
  draft: ReportContent;
  readOnly: boolean;
  disabled?: boolean;
  errors?: Record<string, string>;
  recommendations?: ReactNode;
  onChange: (value: ReportContent) => void;
}) {
  const meeting = detail.mucITongHop.lanSinhHoat?.trim();
  return (
    <div className={styles.stack}>
      <Card
        title="I. Thông tin chung về lớp sinh viên"
        description={[meeting ? `Lần ${meeting}` : '', formatSemester(detail.tenHocKy, detail.namHoc)]
          .filter(Boolean)
          .join(' · ')}
      >
        <Table
          caption="Mục I — Thông tin lớp sinh viên"
          rows={detail.mucITongHop.danhSachLop}
          rowKey={r => String(r.tt)}
          columns={[
            { key: 'ordinal', label: 'TT', numeric: true, render: r => r.tt },
            { key: 'class', label: 'Lớp', render: r => r.maLop },
            { key: 'teacher', label: 'GVCN', render: r => r.tenGiaoVien },
            {
              key: 'time',
              label: 'Thời gian SH',
              render: r => (
                <>
                  {r.thoiGianSinhHoat.ngayHop.split('-').reverse().join('/')}
                  <br />
                  Tiết {r.thoiGianSinhHoat.tietDau}–{r.thoiGianSinhHoat.tietCuoi}
                </>
              ),
            },
            { key: 'total', label: 'Tổng SV', numeric: true, render: r => r.tongSoSv },
            { key: 'present', label: 'Có mặt', numeric: true, render: r => r.soSvCoMat },
            { key: 'absent', label: 'Vắng', numeric: true, render: r => r.soSvVangMat },
            { key: 'note', label: 'Ghi chú', render: r => r.ghiChu },
          ]}
        />
        <div className={styles.body}>
          <p>
            <em>Tổng số lớp: {detail.mucITongHop.tongSoLop}</em>
          </p>
        </div>
      </Card>
      {recommendations}
      <Card
        title="II. Tình hình kết quả sinh hoạt lớp"
        description={'Mục có dấu * là bắt buộc; các mục còn lại để trống sẽ tự in "Không có." trên PDF.'}
      >
        <div className={styles.body}>
          <div className={styles.fields}>
            {reportSections.map(section =>
              readOnly ? (
                <section key={section.key} className={styles.readSection}>
                  <h4>{section.label}</h4>
                  <p className={styles.prose}>{draft[section.key] || 'Không có.'}</p>
                </section>
              ) : (
                <Textarea
                  key={section.key}
                  id={'faculty-report-' + section.key}
                  label={section.label + (section.required ? ' *' : '')}
                  required={section.required}
                  rows={section.required ? 4 : 3}
                  value={draft[section.key] ?? ''}
                  disabled={disabled}
                  error={errors[section.key]}
                  onChange={event =>
                    onChange({ ...draft, [section.key as ReportSectionKey]: event.target.value })
                  }
                />
              )
            )}
          </div>
        </div>
      </Card>
    </div>
  );
}
