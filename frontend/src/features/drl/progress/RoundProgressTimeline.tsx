import { fmt } from '../shared/display';
import { readyForPublication, type Progress } from '../api/publication';
import styles from './RoundProgressTimeline.module.css';

export type RoundTotals = {
  selfConfirmedCount: number;
  lockedClassCount: number;
  publication: Pick<Progress, 'ballotCount' | 'classCount' | 'sentCount' | 'signedCount' | 'confirmedCount'> &
    ({ unit: true } | (Progress & { unit?: false }));
};

type Step = { label: string; value?: string; state?: 'done' | 'active' };

function countStep(label: string, count: number, total: number): Step {
  return {
    label, value: fmt(count) + '/' + fmt(total),
    state: total > 0 && count === total ? 'done' : count > 0 ? 'active' : undefined,
  };
}

function steps(totals?: RoundTotals): Step[] {
  const labels = ['Chuẩn bị', 'SV tự đánh giá', 'Lớp chốt điểm', 'Lớp bàn giao', 'Khoa ký', 'CTSV xác nhận', 'Công bố'];
  if (!totals) return labels.map((label, index) => ({ label, state: index === 0 ? 'active' : undefined }));
  const p = totals.publication;
  const ready = !p.unit && readyForPublication(p);
  return [
    { label: labels[0], value: 'Hoàn tất', state: 'done' },
    countStep(labels[1], totals.selfConfirmedCount, p.ballotCount),
    countStep(labels[2], totals.lockedClassCount, p.classCount),
    countStep(labels[3], p.sentCount, p.classCount),
    countStep(labels[4], p.signedCount, p.classCount),
    countStep(labels[5], p.confirmedCount, p.classCount),
    { label: labels[6], value: p.unit ? 'Chưa công bố' : ready ? (p.allowedActions.includes('publish') ? 'Sẵn sàng công bố' : 'Đủ điều kiện') : 'Chưa đủ điều kiện', state: ready ? 'active' : undefined },
  ];
}

export function RoundProgressTimeline({ totals }: { totals?: RoundTotals }) {
  return <ol className={styles.timeline} aria-label="Tiến độ đánh giá">
    {steps(totals).map(step => <li key={step.label} data-state={step.state}>
      <span className={styles.dot} aria-hidden="true">{step.state === 'done' ? '✓' : ''}</span>
      <span>{step.label}</span>
      {step.value && <strong>{step.value}</strong>}
    </li>)}
  </ol>;
}
