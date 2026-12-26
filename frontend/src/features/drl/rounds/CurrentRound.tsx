import { useCallback } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { progress as publication } from '../api/publication';
import { progress } from '../api/results';
import { RoundScheduleSummary } from './RoundScheduleSummary';
import { RoundStatusBadge } from '../shared/roundStatus';
import { useDrlRead } from '../shared/useDrlRead';
import { semesterLabel } from '../shared/semester';
import { roundShortcut, scopeLabel } from './roundPresentation';
import type { RoundLinkProps } from './RoundListView';
import { RoundProgressTimeline } from '../progress/RoundProgressTimeline';
import styles from './RoundListView.module.css';

class RoundChanged extends Error {}

export function CurrentRound({ row, client, canManage, canApprove, canReadRound, buildRoundUrl, follow, now, reloadList }: RoundLinkProps & {
  now: number;
  reloadList: () => void;
}) {
  const { roundId, scope, schedule } = row;
  const totals = scope ?? row.totals;
  const draft = row.status === 'DRAFT';
  const shortcut = roundShortcut(row, canManage, now, canReadRound, canApprove);
  const actionUrl = buildRoundUrl(roundId, shortcut.tab) + (shortcut.check ? '&check=1' : '');
  const load = useCallback(async (signal: AbortSignal) => {
    const [summary, counts] = await Promise.all([
      progress(client, roundId, 0, signal, '', '', 1),
      publication(client, roundId, signal),
    ]);
    if (counts.published || summary.meta.studentCount !== counts.ballotCount
      || summary.page.totalElements !== counts.classCount
      || (scope && (scope.studentCount !== counts.ballotCount || scope.classCount !== counts.classCount))) {
      throw new RoundChanged('Đợt đã thay đổi. Thử lại để cập nhật danh sách.');
    }
    return { publication: counts, selfConfirmedCount: summary.meta.selfConfirmedCount, lockedClassCount: summary.meta.lockedClassCount };
  }, [client, roundId, scope]);
  const read = useDrlRead(load, !draft && canReadRound);
  const label = !canManage && canApprove && !draft
    ? read.data?.publication.allowedActions.includes('publish') ? 'Rà soát và công bố'
      : canReadRound ? 'Xem tiến độ' : 'Điều kiện công bố'
    : shortcut.label;
  const expired = draft && schedule && Date.parse(schedule.commonSelfDeadline) <= now;
  return <article className={styles.current} aria-labelledby={'drl-round-' + roundId}>
    <div className={styles.top}>
      <div className={styles.info}>
        <div className={styles.titleRow}>
          <h3><a id={'drl-round-' + roundId} href={buildRoundUrl(roundId)} onClick={follow}>{row.title}</a></h3>
          <RoundStatusBadge status={row.status} />
        </div>
        <div className={styles.summary}>
          <span>{semesterLabel(row)}</span>
          {totals && <span>{scopeLabel(totals)}</span>}
        </div>
      </div>
      {(canManage || canReadRound || canApprove) && <a className={kit.btn + ' ' + kit.btnPrimary} href={actionUrl} onClick={follow}>
        {label}<Icon name="arrow" size={16} />
      </a>}
    </div>
    {draft ? <RoundProgressTimeline /> : canReadRound && (read.data
      ? <RoundProgressTimeline totals={read.data} />
      : <StatePanel loading={read.loading} error={read.error} onRetry={read.error instanceof RoundChanged ? reloadList : read.retry} />)}
    {canManage && draft && (expired || (scope?.studentCount && scope.missingCount) ? <p className={styles.warning}>
      {expired ? 'Đã quá hạn tự đánh giá. Cần điều chỉnh lịch trước khi mở đợt.'
        : 'Còn thiếu ' + scope?.missingCount + ' vị trí phân công.'}
    </p> : null)}
    {schedule && <RoundScheduleSummary className={styles.schedule} schedule={schedule} now={now} />}
  </article>;
}
