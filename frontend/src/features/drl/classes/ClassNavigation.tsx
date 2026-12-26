import type { MouseEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import type { ClassStatus } from '../api/classes';
import type { Lifecycle } from '../api/personal';
import type { ClassSection } from '../dossier/ClassDossierPage';
import { isPlainClick } from '../shared/drlUi';

export type ClassProps = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };
export type Location = { lifecycle: Lifecycle; classId?: string; ballotId?: string; classPage?: number; classSize?: number; keyword: string; status: ClassStatus; page: number; size: number; section: ClassSection };
export function location(currentUrl: string, historyOnly: boolean): Location {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const page = Number(params.get('page'));
  const classPage = Number(params.get('classPage'));
  return {
    section: params.get('classSection') === 'meeting' ? 'meeting' : params.get('classSection') === 'dossier' ? 'dossier' : 'assessment',
    lifecycle: historyOnly || params.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE', classId: params.get('classRoundId') ?? undefined,
    ballotId: params.get('ballotId') ?? undefined, classPage: Number.isInteger(classPage) && classPage > 0 && classPage <= 2147483647 ? classPage : undefined,
    classSize: [20, 50, 100].includes(Number(params.get('classSize'))) ? Number(params.get('classSize')) : undefined,
    keyword: params.get('keyword') ?? '', status: (['ALL', 'WAITING_SELF', 'WAITING_CLASS', 'CLASS_SAVED', 'BLOCKING'].includes(params.get('status') ?? '') ? params.get('status') : 'ALL') as ClassStatus,
    page: Number.isInteger(page) && page >= 0 && page <= 2147483647 ? page : 0, size: [20, 50, 100].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20
  };
}
export function classUrl(state: Location, changes: Partial<Location> = {}): string {
  const next = { ...state, ...changes };
  const params = new URLSearchParams({ roundLifecycle: next.lifecycle });
  if (next.classId) params.set('classRoundId', next.classId);
  if (next.classId && next.section !== 'assessment') params.set('classSection', next.section);
  if (next.ballotId) params.set('ballotId', next.ballotId);
  if (next.classPage) params.set('classPage', String(next.classPage));
  if (next.classSize) params.set('classSize', String(next.classSize));
  if (next.keyword) params.set('keyword', next.keyword);
  if (next.status !== 'ALL') params.set('status', next.status);
  if (next.page) params.set('page', String(next.page));
  if (next.size !== 20) params.set('size', String(next.size));
  return '/lop/drl?' + params;
}
export function routeLink(event: MouseEvent<HTMLAnchorElement>, url: string, navigate: ClassProps['onNavigate']) {
  if (isPlainClick(event)) {
    event.preventDefault();
    navigate(url);
  }
}
