import { useEffect, useRef, useState } from 'react';
import type { SchedulesApi } from '../../api/schedules';
import type { Round } from '../../types/rounds';
import type { Meeting, ScheduleFilters, SchedulePage } from '../../types/schedules';
import {
  isSchedulingActive,
  meetingLocation,
  scheduleError,
  scheduleProgress,
  scheduleStates,
  scheduleTone,
} from '../../model/schedule.mjs';
import { roundDate } from '../../model/round.mjs';
import { useRoundSchedule } from '../../hooks/useRoundSchedule';
import { StartScheduleDialog } from './StartScheduleDialog';
import { RetryFailedScheduleDialog } from './RetryFailedScheduleDialog';
import { ManualScheduleDialog } from './ManualScheduleDialog';
import { Badge, Banner, Button, Card, FilterBar, Icon, Input, Pager, Select, StateView, Table } from '../../ui';
import styles from './RoundSchedule.module.css';

type Faculty = { maKhoa: string; tenKhoa: string };
type Props = {
  api: SchedulesApi;
  round: Round;
  active: boolean;
  configurationDirty: boolean;
  loadFaculties: (year: string, signal?: AbortSignal) => Promise<Faculty[]>;
  onSnapshot: (page: SchedulePage) => void;
  refreshRound: (signal?: AbortSignal) => Promise<unknown>;
  onLock: (locked: boolean) => void;
  onAccepted: () => void;
};
export function RoundSchedulePanel(props: Props) {
  const { api, round, active } = props;
  const state = useRoundSchedule({
    api,
    roundId: round.id,
    active,
    onSnapshot: props.onSnapshot,
    refreshRound: props.refreshRound,
    onLock: props.onLock,
    onAccepted: props.onAccepted,
  });
  const [filters, setFilters] = useState<ScheduleFilters>({}),
    [faculties, setFaculties] = useState<Faculty[]>([]),
    [facultyError, setFacultyError] = useState(''),
    [dialog, setDialog] = useState<'start' | 'retry' | Meeting | null>(null);
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (state.error) {
      feedback.current?.focus();
      feedback.current?.scrollIntoView({ block: 'nearest' });
    }
  }, [state.error]);
  useEffect(() => {
    if (!active) setDialog(null);
  }, [active]);
  useEffect(() => {
    if (!active || !round.namHoc) return;
    const abort = new AbortController();
    setFacultyError('');
    void props
      .loadFaculties(round.namHoc, abort.signal)
      .then(values => {
        if (!abort.signal.aborted) setFaculties(values);
      })
      .catch(error => {
        if (!abort.signal.aborted) {
          setFaculties([]);
          setFacultyError(
            'Chưa tải được danh mục Khoa. Bạn vẫn có thể dùng các bộ lọc còn lại. ' + scheduleError(error)
          );
        }
      });
    return () => abort.abort();
  }, [props.loadFaculties, round.namHoc, active]);
  const data = state.data,
    running = isSchedulingActive(data),
    enabled = state.mayWrite && !props.configurationDirty;
  const showActions = !!data && (data.canSchedule || (running && state.knownScheduler));
  function apply(next: ScheduleFilters) {
    setFilters(next);
    state.setQuery({ ...next, page: 0, size: state.query.size, sort: state.query.sort });
  }
  function quick(kind: string) {
    if (kind === 'all') {
      apply({});
      return;
    }
    const next: ScheduleFilters = {
      ...filters,
      trangThai: undefined,
      hinhThuc: undefined,
      ngoaiTietUuTien: undefined,
    };
    if (kind === 'outside') next.ngoaiTietUuTien = !filters.ngoaiTietUuTien || undefined;
    else if (kind === 'OFFLINE' || kind === 'ONLINE')
      next.hinhThuc = filters.hinhThuc === kind ? undefined : kind;
    else next.trangThai = filters.trangThai === kind ? undefined : kind;
    apply(next);
  }
  if (state.denied)
    return (
      <StateView
        state="forbidden"
        detail="Bạn chưa có quyền xem lịch họp của đợt này."
        action={<Button onClick={state.reload}>Đọc lại quyền</Button>}
      />
    );
  return (
    <section className={styles.panel} aria-label="Xếp lịch và xếp phòng">
      <div className={styles.toolbar}>
        <div>
          <h2>Xếp lịch &amp; Xếp phòng</h2>
          {data && (
            <div className={styles.runIndicator} data-running={running} aria-live="polite">
              <div>
                {running && <Icon name="loader-circle" />}
                <strong>{scheduleProgress(data.thongKe)}</strong>
              </div>
              <progress
                value={data.thongKe.soLopDaXepLich}
                max={Math.max(1, data.thongKe.tongSoLop)}
                aria-label="Tiến độ xếp lịch"
              />
              {running && <small>Đang xếp lịch, tự cập nhật mỗi 2 giây.</small>}
            </div>
          )}
        </div>
        <div className={styles.actions}>
          {showActions && (
            <>
              <Button
                variant="primary"
                icon="calendar-check"
                disabled={!enabled}
                onClick={() => setDialog('start')}
              >
                Chạy tự động xếp lịch hàng loạt
              </Button>
              {data && data.thongKe.soLopLoiXepLich + data.thongKe.soLopChuaXepLich > 0 && (
                <Button icon="rotate-ccw" disabled={!enabled} onClick={() => setDialog('retry')}>
                  Chạy lại các lớp lỗi
                </Button>
              )}
            </>
          )}
        </div>
      </div>
      {props.configurationDirty && (
        <Banner tone="warning" title="Cấu hình còn thay đổi chưa lưu">
          Hoàn tất hoặc bỏ thay đổi ở tab Cấu hình &amp; Đối tượng trước khi xếp lịch.
        </Banner>
      )}
      {data && !showActions && !running && (
        <p className={styles.readonly}>Chế độ chỉ đọc — xem tiến độ, lọc và tra cứu lịch họp.</p>
      )}
      {running && (
        <Banner tone="warning" title="Đợt đang chạy xếp lịch">
          Các thao tác chạy lại, sửa lịch, cấu hình và mẫu biên bản được khóa đến khi hoàn tất.
        </Banner>
      )}
      {state.notice && <Banner tone="success" title={state.notice} />}
      {state.blocked && (
        <Banner tone="warning" title="Đối chiếu kết quả thao tác">
          <p>Chưa gửi thêm lệnh ghi. Đọc lại lịch và thông tin đợt để xác định kết quả đã lưu.</p>
          <div className={styles.actions}>
            <Button disabled={state.loading || state.writing} onClick={() => void state.reconcile()}>
              Đọc lại kết quả
            </Button>
            {state.reconciled && (
              <Button disabled={state.loading} onClick={state.acknowledge}>
                Đã đối chiếu, tiếp tục
              </Button>
            )}
          </div>
        </Banner>
      )}
      {state.error && (
        <div className={styles.feedback} ref={feedback} tabIndex={-1}>
          <Banner
            tone={state.error.code === 'VERSION_CONFLICT' ? 'warning' : 'danger'}
            title="Chưa thể hoàn tất xếp lịch"
            action={
              !state.blocked ? (
                <Button disabled={state.loading || state.writing} onClick={() => void state.reconcile()}>
                  Thử lại
                </Button>
              ) : undefined
            }
          >
            {scheduleError(state.error)}
          </Banner>
        </div>
      )}
      <Card title="Lịch họp theo lớp">
        {data && (
          <div className={styles.metrics} aria-label="Lọc nhanh lịch họp">
            {[
              {
                id: 'all',
                label: 'Tổng lớp',
                count: data.thongKe.tongSoLop,
                selected:
                  !filters.maKhoa &&
                  !filters.q &&
                  !filters.hinhThuc &&
                  !filters.trangThai &&
                  !filters.ngoaiTietUuTien,
              },
              {
                id: 'DA_XEP_LICH',
                label: 'Đã xếp lịch',
                count: data.thongKe.soLopDaXepLich,
                selected: filters.trangThai === 'DA_XEP_LICH',
              },
              {
                id: 'LOI_XEP_LICH',
                label: 'Lỗi xếp lịch',
                count: data.thongKe.soLopLoiXepLich,
                selected: filters.trangThai === 'LOI_XEP_LICH',
              },
              {
                id: 'outside',
                label: 'Ngoài tiết ưu tiên',
                count: data.thongKe.soLopNgoaiTietUuTien,
                selected: filters.ngoaiTietUuTien === true,
              },
              {
                id: 'OFFLINE',
                label: 'Offline',
                count: data.thongKe.soLopOffline,
                selected: filters.hinhThuc === 'OFFLINE',
              },
              {
                id: 'ONLINE',
                label: 'Online',
                count: data.thongKe.soLopOnline,
                selected: filters.hinhThuc === 'ONLINE',
              },
            ].map(metric => (
              <button
                type="button"
                key={metric.id}
                className={styles.metric}
                aria-pressed={metric.selected}
                disabled={state.writing}
                onClick={() => quick(metric.id)}
              >
                {metric.label}
                <strong>{metric.count}</strong>
              </button>
            ))}
            <span className={styles.priority}>
              Tiết ưu tiên: {data.tietUuTienDau}–{data.tietUuTienCuoi}
            </span>
          </div>
        )}
        <FilterBar
          className={styles.filters}
          onSubmit={event => {
            event.preventDefault();
            apply(filters);
          }}
        >
          <Input
            label="Tìm lớp / GVCN"
            type="search"
            maxLength={200}
            value={filters.q ?? ''}
            onChange={event => setFilters(current => ({ ...current, q: event.target.value || undefined }))}
          />
          <Select
            label="Khoa"
            value={filters.maKhoa ?? ''}
            disabled={state.writing || !faculties.length}
            onChange={event =>
              setFilters(current => ({ ...current, maKhoa: event.target.value || undefined }))
            }
          >
            <option value="">Tất cả Khoa</option>
            {faculties.map(faculty => (
              <option key={faculty.maKhoa} value={faculty.maKhoa}>
                {faculty.tenKhoa}
              </option>
            ))}
          </Select>
          <Select
            label="Hình thức"
            value={filters.hinhThuc ?? ''}
            disabled={state.writing}
            onChange={event =>
              setFilters(current => ({ ...current, hinhThuc: event.target.value || undefined }))
            }
          >
            <option value="">Tất cả</option>
            <option value="OFFLINE">Offline</option>
            <option value="ONLINE">Online</option>
          </Select>
          <Select
            label="Trạng thái xếp lịch"
            value={filters.trangThai ?? ''}
            disabled={state.writing}
            onChange={event =>
              setFilters(current => ({ ...current, trangThai: event.target.value || undefined }))
            }
          >
            <option value="">Tất cả</option>
            {Object.entries(scheduleStates).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Button type="submit" icon="filter" disabled={state.writing}>
            Lọc lịch
          </Button>
        </FilterBar>
        {facultyError && (
          <div className={styles.padded}>
            <Banner tone="warning" title="Bộ lọc Khoa chưa sẵn sàng">
              {facultyError}
            </Banner>
          </div>
        )}
        {state.loading ? (
          <StateView state="loading" />
        ) : state.error && !data ? (
          <StateView state="error" detail={scheduleError(state.error)} onRetry={state.reload} />
        ) : data ? (
          <>
            {data.items.length ? (
              <div className={styles.tableWrap}>
                <Table
                  caption="Lịch họp SHCN theo lớp"
                  rowKey={row => row.id}
                  rows={data.items}
                  columns={[
                    {
                      key: 'class',
                      label: 'Lớp / Khoa',
                      render: row => (
                        <div className={styles.cell}>
                          <strong>{row.maLop}</strong>
                          {row.tenLop && row.tenLop !== row.maLop && <span>{row.tenLop}</span>}
                          <small>{row.tenKhoa ?? row.maKhoa}</small>
                        </div>
                      ),
                    },
                    {
                      key: 'teacher',
                      label: 'GVCN',
                      render: row => (
                        <div className={styles.cell}>
                          <strong>{row.tenGiaoVien ?? row.maGiaoVien}</strong>
                          <small>{row.maGiaoVien}</small>
                        </div>
                      ),
                    },
                    {
                      key: 'mode',
                      label: 'Hình thức',
                      render: row => <Badge>{row.hinhThuc === 'ONLINE' ? 'Online' : 'Offline'}</Badge>,
                    },
                    {
                      key: 'date',
                      label: 'Ngày / Tiết họp',
                      render: row => (
                        <div className={styles.cell}>
                          <span className={styles.time}>{roundDate(row.ngayHop)}</span>
                          {row.tietDau !== null && (
                            <span className={styles.time}>
                              Tiết {row.tietDau}–{row.tietCuoi}
                            </span>
                          )}
                        </div>
                      ),
                    },
                    {
                      key: 'room',
                      label: 'Phòng / Địa điểm',
                      render: row => <div className={styles.cell}>{meetingLocation(row)}</div>,
                    },
                    {
                      key: 'state',
                      label: 'Trạng thái',
                      render: row => (
                        <Badge tone={scheduleTone(row.trangThaiXepLich)}>
                          {scheduleStates[row.trangThaiXepLich]}
                        </Badge>
                      ),
                    },
                    {
                      key: 'warning',
                      label: 'Cảnh báo / Lỗi',
                      render: row => (
                        <div className={styles.cell}>
                          {row.ngoaiTietUuTien && <Badge tone="warning">Xếp ngoài tiết ưu tiên</Badge>}
                          {row.ngoaiKhungNgayDoiTuong && (
                            <Badge tone="warning">Ngoài khung ngày đối tượng</Badge>
                          )}
                          {row.loiXepLich && <span className={styles.errorText}>{row.loiXepLich}</span>}
                          {!row.ngoaiTietUuTien && !row.ngoaiKhungNgayDoiTuong && !row.loiXepLich && (
                            <small>—</small>
                          )}
                        </div>
                      ),
                    },
                    ...(showActions
                      ? [
                          {
                            key: 'action',
                            label: 'Thao tác',
                            render: (row: Meeting) => (
                              <Button
                                size="sm"
                                icon="pencil"
                                disabled={!enabled}
                                onClick={() => setDialog(row)}
                              >
                                Sửa
                              </Button>
                            ),
                          },
                        ]
                      : []),
                  ]}
                />
              </div>
            ) : (
              <StateView
                state="empty"
                title={
                  data.thongKe.tongSoLop ? 'Không có lịch phù hợp bộ lọc' : 'Đợt chưa có lớp để xếp lịch'
                }
                detail={
                  data.thongKe.tongSoLop
                    ? 'Thay đổi bộ lọc để xem các lớp khác.'
                    : 'Kiểm tra đối tượng áp dụng và đồng bộ lớp trước khi xếp lịch.'
                }
              />
            )}
            <div className={styles.pageSize}>
              <Select
                label="Số lớp mỗi trang"
                value={state.query.size ?? 50}
                disabled={state.writing}
                onChange={event =>
                  state.setQuery(current => ({ ...current, page: 0, size: Number(event.target.value) }))
                }
              >
                <option value={25}>25</option>
                <option value={50}>50</option>
                <option value={100}>100</option>
              </Select>
            </div>
            <Pager
              page={state.query.page ?? 0}
              size={state.query.size ?? 50}
              total={data.totalElements}
              disabled={state.loading || state.writing}
              onChange={page => state.setQuery(current => ({ ...current, page }))}
              label="lớp"
            />
          </>
        ) : (
          <StateView state="loading" />
        )}
      </Card>
      {active && dialog === 'start' && (
        <StartScheduleDialog enabled={enabled} submit={state.start} close={() => setDialog(null)} />
      )}
      {active && dialog === 'retry' && (
        <RetryFailedScheduleDialog enabled={enabled} submit={state.retry} close={() => setDialog(null)} />
      )}
      {active && data && typeof dialog === 'object' && dialog !== null && (
        <ManualScheduleDialog
          api={api}
          roundId={round.id}
          meeting={dialog}
          priorityFirst={data.tietUuTienDau}
          priorityLast={data.tietUuTienCuoi}
          enabled={enabled}
          blocked={state.blocked}
          reconciled={state.reconciled}
          reconcile={state.reconcile}
          acknowledge={state.acknowledge}
          submit={input => state.manual(dialog.id, input)}
          close={() => setDialog(null)}
        />
      )}
    </section>
  );
}
