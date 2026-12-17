import { StatusTag, type StatusTagTone } from '../../../shared/ui/kit';
import type { RoundStatus } from '../api/rounds';

export const ROUND_STATUS: Record<RoundStatus, { label: string; tone: StatusTagTone }> = {
  DRAFT: { label: 'Đã lập', tone: 'muted' },
  OPEN: { label: 'Đang mở', tone: 'info' },
  PUBLISHED: { label: 'Đã công bố', tone: 'ok' },
};

export function RoundStatusTag({ status }: { status: RoundStatus }) {
  return <StatusTag {...ROUND_STATUS[status]} />;
}
