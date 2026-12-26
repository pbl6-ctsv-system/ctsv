import type { AuthClient } from '../../../shared/types/api';
import { progress, type Progress } from '../api/results';
import { progress as publicationProgress, type Progress as Publication } from '../api/publication';
import { collectPages } from '../shared/collectPages';
import { checkTotals, summarize } from './progressView';

export async function loadProgress(client: AuthClient, round: string, signal: AbortSignal, snapshot?: Publication) {
  const [first, publication] = await Promise.all([
    progress(client, round, 0, signal, '', '', 100),
    snapshot ?? publicationProgress(client, round, signal),
  ]);
  if (publication.published) return { published: true } as const;
  const rows = await collectPages<Progress>(async page => {
    if (!page) return first;
    signal.throwIfAborted();
    const part = await progress(client, round, page, signal, '', '', 100);
    checkTotals(first.meta, part.meta);
    return part;
  });
  const faculties = summarize(rows, first.meta, publication);
  const { lockedClassCount, selfConfirmedCount } = first.meta;
  return { published: false, rows, faculties, totals: { publication, lockedClassCount, selfConfirmedCount },
    updated: new Date().toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' }) } as const;
}
