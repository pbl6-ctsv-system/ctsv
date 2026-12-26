import type { PersonalItem } from '../api/personal';
import { classSourceLabel, scoreText } from '../shared/display';
import { formatShortVnDateTime as date } from '../shared/format';
import { statusLabel } from './personalModel';
import styles from '../scoring/Ballot.module.css';

export function BallotStatus({item, now}: {item: PersonalItem; now?: number}) {
  const pending = !item.published && !item.classLockedAt && !item.selfConfirmed && item.draftState === 'SAVED';
  return <span className={pending ? styles.pending : styles.badge}>{statusLabel(item, now)}</span>;
}

function rated(score: string | null, rating: string | null) {
  return rating ? scoreText(score) + ' · ' + rating : scoreText(score);
}

export function PersonalResult({item, compact = false}: {item: PersonalItem; compact?: boolean}) {
  if (item.draftState === 'HIDDEN') return null;
  const adjusted = item.officeTotal !== null;
  const missed = !item.selfConfirmed && item.selfTotal === '0.0';
  if (!item.published && !adjusted && item.selfTotal === null && item.classTotal === null) return null;
  return <section className={styles.results} aria-label="Kết quả đánh giá">
    <div className={styles.bar}>
      {!compact && <h2 className={styles.formTitle}>Kết quả đánh giá</h2>}
      {!item.published && (item.classTotal !== null || adjusted) && <span>Chưa chính thức</span>}
    </div>
    <dl className={styles.points}>
      <div><dt>Điểm cá nhân</dt><dd>{scoreText(item.selfTotal)}</dd></div>
      <div><dt>Điểm lớp</dt><dd>{item.classTotal === null ? 'Chưa có' : rated(item.classTotal,item.classRating)}</dd>
        {item.lockedClassScoreSource && <dd><small>{classSourceLabel(item.lockedClassScoreSource)}</small></dd>}
      </div>
      {(adjusted || item.published) && <div><dt>Điểm cuối</dt><dd><strong>{rated(item.finalScore,item.finalRating)}</strong></dd></div>}
    </dl>
    {missed && <p className={styles.context}>{item.lockedClassScoreSource === 'KHONG_TU_DANH_GIA'
      ? 'Lớp đã chốt 0 điểm do bạn chưa xác nhận tự đánh giá.'
      : 'Bạn chưa xác nhận trước hạn. Điểm cá nhân được tính là 0.'}</p>}
    {adjusted && (compact ? <span>CTSV đã điều chỉnh</span> : <dl className={styles.adjustment}>
      <dt>Điểm CTSV</dt><dd>{scoreText(item.officeTotal)}</dd>
      {item.adjustedAt && <><dt>Thời điểm điều chỉnh</dt><dd>{date(item.adjustedAt)}</dd></>}
      {item.adjustmentReason && <><dt>Lý do điều chỉnh</dt><dd>{item.adjustmentReason}</dd></>}
    </dl>)}
  </section>;
}
