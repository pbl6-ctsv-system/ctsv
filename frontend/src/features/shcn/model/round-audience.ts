import type { Audience, RoundGroups } from '../types/rounds';

export type MeetingConfig = Pick<Audience, 'tuNgay' | 'denNgay' | 'hinhThuc'>;

// Existing drafts may contain a subset of receivers or different settings per class.
export function sharedConfig(members: Audience[]): MeetingConfig {
  const first = members[0];
  return {
    tuNgay: first && members.every(m => m.tuNgay === first.tuNgay) ? first.tuNgay : '',
    denNgay: first && members.every(m => m.denNgay === first.denNgay) ? first.denNgay : '',
    hinhThuc: first && members.every(m => m.hinhThuc === first.hinhThuc) ? first.hinhThuc : '',
  };
}

export function setDelayedGroup(
  value: Audience[],
  receivers: RoundGroups['lopTreTienDo'],
  config: MeetingConfig | null
): Audience[] {
  const cohorts = value.filter(g => g.loaiDoiTuong === 'KHOA_HOC');
  if (!config) return cohorts;
  return [
    ...cohorts,
    ...receivers.map(({ ma }) => ({
      loaiDoiTuong: 'LOP' as const,
      maDoiTuong: ma,
      tuNgay: config.tuNgay,
      denNgay: config.denNgay,
      hinhThuc: config.hinhThuc,
    })),
  ];
}

export function audienceSummary(value: Audience[], catalog: RoundGroups | null, total: number) {
  const delayed = value.filter(g => g.loaiDoiTuong === 'LOP');
  const cohorts = value.filter(g => g.loaiDoiTuong === 'KHOA_HOC');
  const rows = cohorts.map(g => ({
    key: 'KHOA_HOC:' + g.maDoiTuong,
    name: catalog?.khoaHoc.find(k => k.ma === g.maDoiTuong)?.ten ?? 'Khóa ' + g.maDoiTuong,
    count: cohorts.length === 1 ? total - delayed.length : null,
    config: sharedConfig([g]),
  }));
  if (delayed.length)
    rows.push({ key: 'REN', name: 'Trễ tiến độ', count: delayed.length, config: sharedConfig(delayed) });
  return rows;
}
