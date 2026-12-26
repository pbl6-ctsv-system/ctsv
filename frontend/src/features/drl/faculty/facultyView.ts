import type { AuthClient } from '../../../shared/types/api';
import type { FacultyRound } from '../api/faculty';
import { progress, type Progress } from '../api/results';
import { isId } from '../api/codec';
import { collectPages } from '../shared/collectPages';
import { checkTotals } from '../progress/progressView';

export async function loadClasses(client: AuthClient, scope: FacultyRound, signal: AbortSignal) {
  let meta: Awaited<ReturnType<typeof progress>>['meta'] | undefined;
  const seen = new Set<string>();
  const rows = await collectPages<Progress>(async page => {
    const data = await progress(client, undefined, page, signal, scope.facultyRoundId, '', 100, scope.roundId);
    if (meta) checkTotals(meta, data.meta);
    meta = data.meta;
    for (const r of data.items) {
      if (r.roundId !== scope.roundId || r.roundStatus !== scope.roundStatus || seen.has(r.classRoundId)
          || r.selfConfirmedCount > r.studentCount || r.classScoredCount > r.studentCount || r.signedCount > 5
          || (r.confirmedAt && !r.facultySignedAt) || (r.facultySignedAt && !r.submittedAt)
          || (r.submittedAt ? !r.locked || !isId(r.minutesDocumentId) || !isId(r.summaryDocumentId)
            || r.minutesDocumentId === r.summaryDocumentId : r.minutesDocumentId || r.summaryDocumentId)) {
        throw new Error('Phạm vi hoặc hồ sơ đã thay đổi. Hãy tải lại đợt.');
      }
      seen.add(r.classRoundId);
    }
    return data;
  });
  const sent = rows.filter(r=>r.submittedAt);
  const signed = sent.filter(r=>r.facultySignedAt).length;
  const total = rows.reduce((sum,r)=>sum+r.studentCount,0);
  if (!meta || !rows.length || meta.submittedClassCount !== sent.length || meta.facultySignedClassCount !== signed
      || meta.studentCount !== total || meta.lockedClassCount !== rows.filter(r=>r.locked).length
      || meta.selfConfirmedCount !== rows.reduce((sum,r)=>sum+r.selfConfirmedCount,0)
      || meta.confirmedClassCount !== rows.filter(r=>r.confirmedAt).length)
    throw new Error('Dữ liệu lớp đã thay đổi. Hãy tải lại đợt.');
  sent.sort((a,b) => a.facultySignedAt && b.facultySignedAt
    ? Date.parse(b.facultySignedAt)-Date.parse(a.facultySignedAt)
    : a.facultySignedAt ? 1 : b.facultySignedAt ? -1 : Date.parse(a.submittedAt!)-Date.parse(b.submittedAt!));
  return { rows, sent, signed, total, pending:sent.length-signed, updated:new Date().toLocaleTimeString('vi-VN',{hour:'2-digit',minute:'2-digit'}),
    totals:{selfConfirmedCount:meta.selfConfirmedCount,lockedClassCount:meta.lockedClassCount,
      publication:{ unit:true as const, ballotCount:total, classCount:rows.length, sentCount:sent.length,
        signedCount:signed, confirmedCount:meta.confirmedClassCount }} };
}
export type ClassData = Awaited<ReturnType<typeof loadClasses>>;
