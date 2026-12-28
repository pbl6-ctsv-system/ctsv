import { useState } from 'react';
import type { ConsolidatedCoverage } from '../../types/consolidated-assignments';
import { facultyState, managedFacultyView } from '../../model/consolidated-assignments.mjs';
import { formatTime } from '../Controls';
import { Badge, Button, Card, Input, StateView, Table } from '../../ui';
import type { Tone } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

export function FacultyCoverageTable({ data: rawData }: { data: ConsolidatedCoverage }) {
  const data = managedFacultyView(rawData).coverage as ConsolidatedCoverage;
  const [filter, setFilter] = useState('all'),
    [query, setQuery] = useState('');
  const facultyQuery = query.toLocaleLowerCase('vi');
  const rows = data.cacKhoa.filter(
    row =>
      (filter === 'all' || facultyState(row).group === filter) &&
      `${row.maKhoa} ${row.tenKhoa ?? ''}`.toLocaleLowerCase('vi').includes(facultyQuery)
  );
  return (
    <Card
      title="Tiến độ tiếp nhận từ các Khoa"
      description={`Năm học ${data.namHoc} · ${data.soKhoaDaGui}/${data.tongSoKhoaCoLop} khoa đã gửi`}
    >
      <div className={styles.resourceSummary} aria-label="Lọc nhanh tiến độ các Khoa">
        {[
          { id: 'all', label: 'Tất cả', count: data.tongSoKhoaCoLop },
          { id: 'sent', label: 'Đã gửi', count: data.soKhoaDaGui },
          { id: 'missing', label: 'Chưa gửi', count: data.tongSoKhoaCoLop - data.soKhoaDaGui },
        ].map(item => (
          <Button
            key={item.id}
            className={styles.resourceMetric}
            aria-pressed={filter === item.id}
            onClick={() => setFilter(item.id)}
          >
            <span>{item.label}</span>
            <strong>{item.count}</strong>
          </Button>
        ))}
        <Input
          label="Tìm Khoa"
          type="search"
          value={query}
          onChange={event => setQuery(event.target.value)}
          placeholder="Tên hoặc mã Khoa"
        />
      </div>
      {rows.length ? (
        <div className={styles.intakeTable}>
          <Table
            caption="Tiến độ gửi phân công GVCN của các Khoa"
            rows={rows}
            rowKey={row => row.maKhoa}
            columns={[
              {
                key: 'faculty',
                label: 'Khoa',
                render: row => (
                  <strong>{row.tenKhoa || row.maKhoa || 'Lớp chưa xác định Khoa quản lý'}</strong>
                ),
              },
              {
                key: 'version',
                label: 'Phiên bản hiện hành',
                render: row =>
                  row.phienBanHienHanh === null ? 'Chưa gửi' : `Phiên bản ${row.phienBanHienHanh}`,
              },
              { key: 'sent', label: 'Thời điểm gửi', render: row => formatTime(row.ngayGuiChuyenVien) },
              {
                key: 'status',
                label: 'Trạng thái',
                render: row => (
                  <div className={styles.cell}>
                    <div>
                      <Badge tone={facultyState(row).tone as Tone}>{facultyState(row).label}</Badge>
                      {facultyState(row).needsUpdate && (
                        <Badge tone="warning">Cần cập nhật (có lớp mới)</Badge>
                      )}
                    </div>
                    {row.daGui && row.coBanCapNhatMoi && <small>Có bản cập nhật mới</small>}
                  </div>
                ),
              },
            ]}
          />
        </div>
      ) : (
        <StateView
          state="empty"
          title={data.tongSoKhoaCoLop ? 'Không có khoa thuộc nhóm này' : 'Chưa có lớp đủ điều kiện'}
          detail="Chỉ tính khoa có lớp với sinh viên đủ điều kiện SHCN trong học kỳ hoặc năm học đã chọn."
        />
      )}
    </Card>
  );
}
