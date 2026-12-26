import { StatusTag, type StatusTagTone } from '../../../shared/ui/kit';
import type { RoundStatus } from '../api/rounds';

const STATUS_META: Record<RoundStatus, { label: string; tone: StatusTagTone }> = {
  DRAFT: { label: 'Đã lập', tone: 'warn' },
  OPEN: { label: 'Đang mở', tone: 'info' },
  PUBLISHED: { label: 'Đã công bố', tone: 'ok' },
};

export function RoundStatusBadge({ status }: { status: RoundStatus }) {
  const meta = STATUS_META[status];
  return <StatusTag tone={meta.tone} label={meta.label} />;
}
