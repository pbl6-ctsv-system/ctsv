import type { MySchedule, MySchedulePermissions } from '../../types/my-schedules';
import { handoverLabel, minutesHref, scheduleLocation } from '../../model/my-schedule.mjs';
import { roundDate } from '../../model/round.mjs';
import { Badge, Table } from '../../ui';
import styles from '../../pages/MySchedules.module.css';

export function MyScheduleTable({
  items,
  permissions,
}: {
  items: MySchedule[];
  permissions: MySchedulePermissions;
}) {
  return (
    <Table
      caption="Lịch sinh hoạt đã phát hành"
      rows={items}
      rowKey={r => r.lichHopId}
      columns={[
        {
          key: 'round',
          label: 'Đợt / Lớp',
          render: r => (
            <div className={styles.cell}>
              <strong>{r.tenDot}</strong>
              <span>
                {r.tenLop} · {r.tenKhoa}
              </span>
              <small>
                {r.tenHocKy || r.maHocKy} · {r.namHoc}
              </small>
              <Badge tone="success">Đã phát hành</Badge>
            </div>
          ),
        },
        {
          key: 'time',
          label: 'Ngày / Tiết',
          render: r => (
            <div className={styles.cell + ' ' + styles.time}>
              <strong>{roundDate(r.ngayHop)}</strong>
              <span>
                Tiết {r.tietDau}–{r.tietCuoi}
              </span>
            </div>
          ),
        },
        {
          key: 'location',
          label: 'Hình thức / Phòng',
          render: r => (
            <div className={styles.cell}>
              {r.hinhThuc === 'OFFLINE' && <span>Trực tiếp</span>}
              <strong>{scheduleLocation(r)}</strong>
            </div>
          ),
        },
        {
          key: 'teacher',
          label: 'GVCN chủ trì',
          render: r => (
            <div className={styles.cell}>
              <strong>{r.tenGiaoVien}</strong>
              {handoverLabel(r) && (
                <span className={styles.badge}>
                  <Badge tone={r.loaiHienThiGvcn === 'DANG_PHU_TRACH' ? 'neutral' : 'history'}>
                    {handoverLabel(r)}
                  </Badge>
                </span>
              )}
            </div>
          ),
        },
        ...(permissions.bienBanLop
          ? [
              {
                key: 'minutes',
                label: 'Biên bản',
                render: (r: MySchedule) => {
                  const href = minutesHref(r, permissions);
                  return href ? (
                    <a className={styles.link} href={href}>
                      {r.cheDoBanGiao || r.loaiHienThiGvcn === 'LICH_SU_DA_PHU_TRACH'
                        ? 'Xem biên bản'
                        : 'Mở biên bản'}
                    </a>
                  ) : (
                    '—'
                  );
                },
              },
            ]
          : []),
      ]}
    />
  );
}
