import type { BallotItem, CandidateItem } from '../api/roster';
import { foldVietnamese } from '../shared/drlUi';

export function classView(
  data: (BallotItem | CandidateItem)[],
  scope: ReadonlySet<string>,
  picked: ReadonlySet<string> | undefined,
  query: string,
  stage: string,
  compare: boolean,
) {
  const text = foldVietnamese(query.trim());
  const matches = data.filter(item => (compare || scope.has(item.studentId))
    && (!text || foldVietnamese(item.studentCode).includes(text) || foldVietnamese(item.studentName).includes(text)));
  const selected = picked ? matches.filter(item => picked.has(item.studentId)).length : 0;
  const pending = matches.filter(item => 'ballotId' in item && !item.confirmed);
  const shown = stage === 'pending' ? pending : picked && stage !== 'all'
    ? matches.filter(item => picked.has(item.studentId) === (stage === 'picked')) : matches;
  // Only the complete filtered class may be selected. Search and comparison never widen this scope.
  const missing = picked && !compare && !text && stage !== 'picked' && matches.length === scope.size
    ? (stage === 'pending' ? pending.map(item => item.studentId) : [...scope]).filter(id => !picked.has(id)) : undefined;
  return { pending: pending.length, count: matches.length, selected, shown, missing };
}
