import type { Recommendation, RecommendationAccess } from '../../types/recommendations';
import { recommendationStatuses } from '../../model/recommendations.mjs';
import { Badge, Button } from '../../ui';
import styles from '../../pages/Recommendations.module.css';
import { RecommendationUnitCell, type UnitCellActions } from './RecommendationUnitCell';
export function RecommendationsTable({
  rows,
  selected,
  access,
  busy,
  assignmentBusy = busy,
  onSelect,
  onEdit,
  onUnmerge,
  ...unitActions
}: {
  rows: Recommendation[];
  selected: string[];
  access: RecommendationAccess;
  busy: boolean;
  assignmentBusy?: boolean;
  onSelect: (ids: string[]) => void;
  onEdit: (row: Recommendation) => void;
  onUnmerge: (row: Recommendation) => void;
} & UnitCellActions) {
  const selectable = rows.filter(r => r.trangThaiPhanLoai !== 'DA_GOP');
  return (
    <div className="ds-table-scroll">
      <table className="ds-table">
        <caption className="sr-only">Kiến nghị đã tiếp nhận</caption>
        <thead>
          <tr>
            {access.canManage && (
              <th scope="col">
                <input
                  type="checkbox"
                  aria-label="Chọn tất cả kiến nghị trên trang"
                  disabled={busy || !selectable.length}
                  checked={selectable.length > 0 && selectable.every(r => selected.includes(r.id))}
                  onChange={e => onSelect(e.target.checked ? selectable.map(r => r.id) : [])}
                />
              </th>
            )}
            <th scope="col">Nguồn Khoa / Lớp</th>
            <th scope="col">Nội dung đề xuất, kiến nghị</th>
            <th scope="col">Đơn vị xử lý</th>
            <th scope="col">Trạng thái</th>
            <th scope="col">Thao tác</th>
          </tr>
        </thead>
        <tbody>
          {rows.map(row => (
            <tr key={row.id}>
              {access.canManage && (
                <td>
                  <input
                    type="checkbox"
                    aria-label={'Chọn kiến nghị ' + row.id}
                    disabled={busy || row.trangThaiPhanLoai === 'DA_GOP'}
                    checked={selected.includes(row.id)}
                    onChange={e =>
                      onSelect(
                        e.target.checked ? [...selected, row.id] : selected.filter(id => id !== row.id)
                      )
                    }
                  />
                </td>
              )}
              <td>
                {[...new Set(row.nguon.map(s => s.tenKhoa + ' / ' + (s.tenLop ?? s.maLop)))].map(source => (
                  <div key={source}>{source}</div>
                ))}
                <small>
                  {[
                    ...new Set(
                      row.nguon.map(s => (s.loaiNguoiDeXuat === 'GVCN' ? 'Giảng viên' : 'Sinh viên'))
                    ),
                  ].join(', ')}
                </small>
              </td>
              <td className={styles.contentCell}>
                <p className={styles.prose}>{row.noiDung}</p>
                {row.loaiBanGhi === 'TONG_HOP' && (
                  <details>
                    <summary>Đã gộp từ {row.nguon.length} kiến nghị</summary>
                    {row.nguon.map(s => (
                      <blockquote key={s.kienNghiId}>
                        <strong>
                          {s.tenKhoa} / {s.tenLop ?? s.maLop}
                        </strong>
                        <p className={styles.prose}>{s.noiDung}</p>
                      </blockquote>
                    ))}
                  </details>
                )}
              </td>
              <td>
                <RecommendationUnitCell
                  row={row}
                  access={access}
                  busy={assignmentBusy}
                  disabled={busy}
                  {...unitActions}
                />
              </td>
              <td>
                <Badge tone={row.trangThaiPhanLoai === 'DA_GAN_DON_VI' ? 'success' : 'neutral'}>
                  {recommendationStatuses[row.trangThaiPhanLoai]}
                </Badge>
              </td>
              <td>
                {row.loaiBanGhi === 'TONG_HOP' && access.canManage && (
                  <div className={styles.rowActions}>
                    <Button size="sm" disabled={busy} onClick={() => onEdit(row)}>
                      Sửa tổng hợp
                    </Button>
                    <Button size="sm" disabled={busy} onClick={() => onUnmerge(row)}>
                      Tách gộp
                    </Button>
                  </div>
                )}
                {row.trangThaiPhanLoai === 'DA_GOP' && <small>Thao tác trên bản tổng hợp.</small>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
