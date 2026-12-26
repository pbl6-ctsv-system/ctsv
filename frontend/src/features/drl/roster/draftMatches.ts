import type { AuthClient } from '../../../shared/types/api';
import { listSavedRoster, previewCandidates, type BallotItem, type CandidateItem } from '../api/roster';
import type { Roster } from './selection';

const size = 20;
const changed = 'Danh sách đã thay đổi. Vui lòng tải lại danh sách để kiểm tra.';

// Ballots are authoritative even when the student's current placement has changed.
// In edit mode the live API also returns ALREADY_IN_ROUND rows. Only eligible
// matches extend the saved page sequence. Never treat a source page as a merged page.
export async function loadDraftMatches(
  client: AuthClient, roundId: string, roster: Roster, choosing: boolean,
  keyword: string, number: number, signal: AbortSignal,
) {
  const hasSaved = roster.saved.size > 0;
  const includeSource = choosing && roster.students.size > roster.saved.size;
  const savedPage = hasSaved ? listSavedRoster(client, roundId,
    { keyword, studentOnly: true, page: number, size }, signal) : undefined;
  const candidates = (page: number) => previewCandidates(client, roundId,
    { keyword, page, size: hasSaved ? 100 : size }, signal);
  const [saved, first] = await Promise.all([savedPage, includeSource ? candidates(hasSaved ? 0 : number) : undefined]);
  const items: (BallotItem | CandidateItem)[] = [...(saved?.items ?? [])];
  const savedCount = saved?.page.totalElements ?? 0;
  let totalElements = savedCount;

  if (first && !hasSaved) {
    if (first.items.some(row => row.reason !== 'ELIGIBLE')) throw new Error(changed);
    items.push(...first.items);
    totalElements = first.page.totalElements;
  } else if (first) {
    const eligible = first.meta.countsByReason?.ELIGIBLE ??
      first.items.filter(row => row.reason === 'ELIGIBLE').length;
    totalElements += eligible;
    let skip = Math.max(0, number * size - savedCount);
    let remaining = Math.min(size - items.length, eligible - skip);
    const start = eligible === first.page.totalElements ? Math.floor(skip / first.page.size) : 0;
    skip -= start * first.page.size;
    for (let page = start; remaining > 0 && page < first.page.totalPages; page++) {
      signal.throwIfAborted();
      const source = page === 0 ? first : await candidates(page);
      for (const item of source.items) {
        if (item.reason !== 'ELIGIBLE') continue;
        if (skip > 0) {
          skip--;
          continue;
        }
        items.push(item);
        if (--remaining === 0) break;
      }
    }
    if (remaining > 0) throw new Error(changed);
  }

  for (const item of items) {
    const id = item.studentId;
    const expected = roster.students.get(id);
    if (!expected || expected.evaluationClassId !== item.evaluationClassId ||
        ('ballotId' in item ? roster.saved.get(id) !== item.ballotId : roster.saved.has(id))) {
      throw new Error(changed);
    }
  }
  return { items, page: { number, size, totalElements, totalPages: Math.ceil(totalElements / size) } };
}
