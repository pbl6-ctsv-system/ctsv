import { useState } from 'react';
import type { CopySection, ReportRecommendation } from '../../types/faculty-reports';
import { Badge, Button, Card, Select, Table } from '../../ui';
import styles from '../../pages/FacultyReports.module.css';

function CopyAction({
  row,
  disabled,
  copied,
  onCopy,
}: {
  row: ReportRecommendation;
  disabled: boolean;
  copied: boolean;
  onCopy: (row: ReportRecommendation, target: CopySection) => void;
}) {
  const [target, setTarget] = useState<CopySection>(
    row.loaiNguoiDeXuat === 'GVCN' ? 'kienNghiGvcn' : 'yKienSvVoiKhoa'
  );
  return (
    <div className={styles.copyActions}>
      <Select
        label={`Đích chép kiến nghị lớp ${row.tenLop || row.maLop}`}
        value={target}
        disabled={disabled}
        onChange={e => setTarget(e.target.value as CopySection)}
      >
        <option value="yKienSvVoiKhoa">2. Ý kiến SV → Khoa</option>
        <option value="yKienSvVoiTruong">3. Ý kiến SV → Trường</option>
        <option value="kienNghiGvcn">4. Kiến nghị GVCN → Khoa/Trường</option>
      </Select>
      <Button size="sm" disabled={disabled} onClick={() => onCopy(row, target)}>
        Chép
      </Button>
      <span className={styles.copyStatus} aria-live="polite">
        {copied && <Badge tone="success">Đã chép</Badge>}
      </span>
    </div>
  );
}

export function FacultyRecommendationsPicker({
  items,
  readOnly,
  disabled = false,
  copiedIds = new Set<string>(),
  onCopy,
}: {
  items: ReportRecommendation[];
  readOnly: boolean;
  disabled?: boolean;
  copiedIds?: ReadonlySet<string>;
  onCopy: (row: ReportRecommendation, target: CopySection) => void;
}) {
  if (!items.length) return null;
  return (
    <Card
      title="Kiến nghị từ các lớp trong Khoa"
      description="Toàn bộ kiến nghị được gửi kèm báo cáo lên CTSV. Chọn tiểu mục để chép nhanh vào Mục II."
    >
      <Table
        caption="Kiến nghị gốc từ các lớp trong Khoa"
        rows={items}
        rowKey={r => r.kienNghiId}
        columns={[
          { key: 'class', label: 'Lớp', render: r => r.tenLop || r.maLop },
          { key: 'who', label: 'Đối tượng', render: r => (r.loaiNguoiDeXuat === 'GVCN' ? 'GVCN' : 'SV') },
          {
            key: 'content',
            label: 'Nội dung kiến nghị',
            render: r => <p className={styles.prose}>{r.noiDung}</p>,
          },
          ...(!readOnly
            ? [
                {
                  key: 'copy',
                  label: 'Chép vào Mục II',
                  render: (r: ReportRecommendation) => (
                    <CopyAction
                      row={r}
                      disabled={disabled}
                      copied={copiedIds.has(r.kienNghiId)}
                      onCopy={onCopy}
                    />
                  ),
                },
              ]
            : []),
        ]}
      />
    </Card>
  );
}
