import type { RoundSchedule } from '../api/rounds';
import { formatVnDateTime } from '../shared/roundTime';

export function RoundScheduleSummary({ schedule, now, className }: { schedule: RoundSchedule; now?: number; className: string }) {
  const period = (label: string, start: string, end: string) =>
    <span data-current={now !== undefined && Date.parse(start) <= now && now < Date.parse(end)}>
      <b>{label}</b> <time dateTime={start}>{formatVnDateTime(start)}</time> – <time dateTime={end}>{formatVnDateTime(end)}</time>
    </span>;
  return <div className={className} aria-label="Lịch chung">
    {period('Sinh viên', schedule.selfStartAt, schedule.commonSelfDeadline)}
    {period('Lớp', schedule.classStartAt, schedule.classDeadline)}
  </div>;
}
