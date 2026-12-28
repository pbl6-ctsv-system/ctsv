import { useState } from 'react';
import type {
  ConsolidatedCapabilities,
  ConsolidatedSnapshot,
  ConsolidatedSummary,
} from '../../types/consolidated-assignments';
import {
  canCreate,
  consolidatedError,
  consolidatedRole,
  reviewFilters,
  statusLabels,
  statusTones,
} from '../../model/consolidated-assignments.mjs';
import { FacultyCoverageTable } from './FacultyCoverageTable';
import { formatTime } from '../Controls';
import { Badge, Button, Card, FilterBar, Pager, Select, StateView, Table, Tabs } from '../../ui';
import type { TableColumn, Tone } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

type Props = {
  capabilities: ConsolidatedCapabilities;
  snapshot: ConsolidatedSnapshot | null;
  years: string[];
  year: string;
  status: string;
  loading: boolean;
  locked: boolean;
  blocked: boolean;
  error: string;
  onYear: (year: string) => void;
  onStatus: (status: string) => void;
  onPage: (page: number) => void;
  onOpen: (id: string) => void;
  onDelete: (row: ConsolidatedSummary) => void;
  onCreate: (source?: ConsolidatedSummary) => void;
  onRead: () => void;
};
export function ConsolidatedVersionList({
  capabilities,
  snapshot,
  years,
  year,
  status,
  loading,
  locked,
  blocked,
  error,
  onYear,
  onStatus,
  onPage,
  onOpen,
  onDelete,
  onCreate,
  onRead,
}: Props) {
  const role = consolidatedRole(capabilities),
    specialist = role === 'specialist',
    deputy = role === 'deputy';
  const [tab, setTab] = useState('versions'),
    [selectedStatus, setSelectedStatus] = useState(status);
  const coverage = snapshot?.coverage,
    versions = snapshot?.list;
  const enabled = !!coverage && years.includes(year) && canCreate(capabilities, snapshot?.draft, coverage);
  const createHint = coverage?.lyDoChanTaoMoi
    ? consolidatedError({ code: coverage.lyDoChanTaoMoi })
    : undefined;
  const source = versions?.items.find(
    row => row.trangThai === 'BI_TRA_LAI' || row.trangThai === 'CO_HIEU_LUC'
  );
  const columns: TableColumn<ConsolidatedSummary>[] = [
    { key: 'version', label: 'Phiên bản', render: row => <strong>Phiên bản {row.phienBan}</strong> },
    {
      key: 'year',
      label: 'Năm học',
      render: row => (
        <div className={styles.cell}>
          <span>{row.namHoc}</span>
          {row.maHocKy && <small>Học kỳ {row.maHocKy}</small>}
        </div>
      ),
    },
    ...(!specialist
      ? [
          {
            key: 'sent',
            label: status === 'CHO_PHO_PHONG_XAC_NHAN' ? 'Thời điểm gửi' : 'Cập nhật',
            render: (row: ConsolidatedSummary) => formatTime(row.ngayCapNhat),
          },
        ]
      : []),
    {
      key: 'status',
      label: 'Trạng thái',
      render: row => <Badge tone={statusTones[row.trangThai] as Tone}>{statusLabels[row.trangThai]}</Badge>,
    },
    ...(specialist || status.includes('CO_HIEU_LUC')
      ? [
          {
            key: 'effective',
            label: 'Ngày hiệu lực',
            render: (row: ConsolidatedSummary) => formatTime(row.ngayCoHieuLuc),
          },
        ]
      : []),
    ...(specialist || status === 'BI_TRA_LAI'
      ? [
          {
            key: 'returned',
            label: 'Lý do trả lại',
            render: (row: ConsolidatedSummary) => (
              <span className={styles.returnReason}>{row.lyDoTraLai || '—'}</span>
            ),
          },
        ]
      : []),
    {
      key: 'actions',
      label: 'Thao tác',
      render: row => (
        <div className={styles.actions}>
          <Button size="sm" disabled={locked} onClick={() => onOpen(row.id)}>
            Mở
          </Button>
          {specialist && row.trangThai === 'NHAP' && (
            <Button
              size="sm"
              variant="danger"
              icon="trash-2"
              disabled={locked || blocked}
              onClick={() => onDelete(row)}
            >
              Xóa nháp
            </Button>
          )}
        </div>
      ),
    },
  ];
  const content = (
    <Card
      title="Các phiên bản phân công tổng hợp"
      action={
        specialist ? (
          <Button
            variant="primary"
            icon="plus"
            title={createHint}
            disabled={locked || blocked || !enabled}
            onClick={() => onCreate(source)}
          >
            {source ? 'Tạo phiên bản kế thừa' : 'Tạo bản tổng hợp mới'}
          </Button>
        ) : undefined
      }
    >
      <FilterBar
        onSubmit={event => {
          event.preventDefault();
          onStatus(selectedStatus);
        }}
      >
        <Select label="Năm học" value={year} disabled={locked} onChange={event => onYear(event.target.value)}>
          <option value="">Chọn năm học</option>
          {years.map(item => (
            <option key={item} value={item}>
              {item}
            </option>
          ))}
        </Select>
        {specialist && (
          <>
            <Select
              label="Trạng thái"
              value={selectedStatus}
              disabled={locked}
              onChange={event => setSelectedStatus(event.target.value)}
            >
              <option value="">Tất cả trạng thái</option>
              {Object.entries(statusLabels).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
            <Button type="submit" icon="filter" disabled={locked || !year}>
              Lọc phiên bản
            </Button>
          </>
        )}
      </FilterBar>
      {!specialist && (
        <div className={styles.resourceSummary} aria-label="Lọc phiên bản theo công việc">
          {reviewFilters(role).map(item => (
            <Button
              key={item.id}
              className={styles.resourceMetric}
              aria-pressed={status === item.id}
              disabled={locked}
              onClick={() => onStatus(item.id)}
            >
              {item.label}
            </Button>
          ))}
        </div>
      )}
      {!years.length ? (
        <StateView state="empty" title="Chưa có năm học trong nguồn dữ liệu" onRetry={onRead} />
      ) : loading ? (
        <StateView state="loading" />
      ) : !versions ? (
        <StateView state="error" detail={error} onRetry={onRead} />
      ) : (
        <>
          {versions.items.length ? (
            <div className={styles.versionTable}>
              <Table
                caption="Các phiên bản phân công GVCN tổng hợp"
                rows={versions.items}
                rowKey={row => row.id}
                columns={columns}
              />
            </div>
          ) : (
            <StateView
              state="empty"
              title="Chưa có phiên bản khớp bộ lọc"
              detail="Chọn năm học hoặc nhóm trạng thái khác để xem các bản phân công."
            />
          )}
          <Pager
            page={versions.page}
            size={versions.size}
            total={versions.totalElements}
            onChange={onPage}
            disabled={locked}
            label="phiên bản"
          />
        </>
      )}
    </Card>
  );
  return (
    <>
      <header className="page-heading">
        <div>
          <p className="eyebrow">
            SINH HOẠT CHỦ NHIỆM · {specialist ? 'TOÀN TRƯỜNG' : deputy ? 'XÁC NHẬN PHÂN CÔNG' : 'BAN GIÁM HIỆU'}
          </p>
          <h1>
            {specialist
              ? 'Tổng hợp phân công GVCN'
              : deputy
                ? 'Xác nhận phân công GVCN'
                : 'Ký số phân công GVCN'}
          </h1>
          <p>
            {specialist
              ? 'Nháp → Chờ Phó phòng xác nhận → Chờ BGH ký → Có hiệu lực.'
              : deputy
                ? 'Xem và xác nhận các bản phân công GVCN tổng hợp Chuyên viên đã trình trước khi chuyển BGH ký.'
                : 'Xem và ký số Danh sách phân công GVCN toàn trường đã được Phòng CTSV xác nhận.'}
          </p>
        </div>
        {specialist && coverage && (
          <Badge tone={coverage.soKhoaDaGui === coverage.tongSoKhoaCoLop ? 'success' : 'warning'}>
            {coverage.soKhoaDaGui} / {coverage.tongSoKhoaCoLop} khoa đã gửi
          </Badge>
        )}
      </header>
      {specialist ? (
        <Tabs
          label="Tổng hợp phân công toàn trường"
          value={tab}
          onChange={setTab}
          items={[
            { id: 'versions', label: 'Các phiên bản phân công tổng hợp', content },
            {
              id: 'intake',
              label: `Tiến độ tiếp nhận từ các Khoa (${coverage?.soKhoaDaGui ?? 0}/${coverage?.tongSoKhoaCoLop ?? 0})`,
              content: (
                <>
                  <div className={styles.intakeYear}>
                    <Select
                      label="Năm học tiếp nhận"
                      value={year}
                      disabled={locked}
                      onChange={event => onYear(event.target.value)}
                    >
                      {years.map(item => (
                        <option key={item} value={item}>
                          {item}
                        </option>
                      ))}
                    </Select>
                  </div>
                  {loading ? (
                    <StateView state="loading" />
                  ) : coverage ? (
                    <FacultyCoverageTable key={coverage.namHoc} data={coverage} />
                  ) : (
                    <StateView state="error" detail={error} onRetry={onRead} />
                  )}
                </>
              ),
            },
          ]}
        />
      ) : (
        content
      )}
    </>
  );
}
