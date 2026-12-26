import { progressClassLabel, fmt } from '../shared/display';
import type { ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { SideInspector, kitStyles as kit } from '../../../shared/ui/kit';
import type { Progress } from '../api/results';
import { formatVnDateTime } from '../shared/roundTime';
import { ratioCompare, stageOf, stages, type Faculty } from './progressView';
import styles from './RoundProgress.module.css';

const columns = [
  ['name','Khoa'], ['self','SV xác nhận'], ['locked','Lớp chốt'], ['sent','Bàn giao'],
  ['signed','Khoa ký'], ['confirmed','CTSV xác nhận'],
] as const;
export type FacultySort = { key: typeof columns[number][0]; reverse: boolean };
const collator = new Intl.Collator('vi', { numeric: true });
export const byClass = (a: Progress, b: Progress) =>
  collator.compare(a.facultyName,b.facultyName) || collator.compare(progressClassLabel(a), progressClassLabel(b)) || collator.compare(a.classCode,b.classCode);

function Ratio({ count, total }: { count: number; total: number }) {
  const done = total > 0 && count === total;
  return <span className={done ? styles.done : undefined}>{done && '✓ '}{fmt(count)}/{fmt(total)}</span>;
}

export function FacultyTable({ groups, onSelect, order, onSort }: {
  groups: Faculty[]; onSelect: (id: string) => void;
  order: FacultySort; onSort: (value: FacultySort) => void;
}) {
  const { key: sort, reverse } = order;
  const rows = [...groups].sort((a,b) => {
    const diff = sort === 'name' ? collator.compare(a.name,b.name) : sort === 'self'
      ? ratioCompare(a.self,a.students,b.self,b.students) : ratioCompare(a[sort],a.classes,b[sort],b.classes);
    return reverse ? -diff : diff;
  });
  return <table className={styles.table} aria-label="Tiến độ theo Khoa">
    <thead><tr>{columns.map(([key,label]) =>
      <th key={key} scope="col" aria-sort={sort !== key ? undefined : reverse ? 'descending' : 'ascending'}>
        <button onClick={() => onSort({ key, reverse: key === sort && !reverse })}>
          {label}<span aria-hidden="true">{key === sort ? reverse ? ' ↓' : ' ↑' : ' ↕'}</span>
        </button>
      </th>)}</tr></thead>
    <tbody>{rows.map(g => <tr key={g.id}>
      <th scope="row"><button className={styles.link} onClick={() => onSelect(g.id)}>
        {g.name}<Icon name="arrow" size={14}/></button></th>
      <td><Ratio count={g.self} total={g.students}/>
        <div className={styles.track}><div style={{ width: (g.students ? 100*g.self/g.students : 0) + '%' }}/></div>
      </td>
      {[g.locked,g.sent,g.signed,g.confirmed].map((value,i) => <td key={i}><Ratio count={value} total={g.classes}/></td>)}
    </tr>)}</tbody>
  </table>;
}

const status = { unlocked: 'Chưa chốt điểm', handover: 'Chưa bàn giao', faculty: stages.faculty,
  pending: stages.pending, confirmed: '✓ Đã xác nhận' };
function Status({ row, phase }: { row: Progress; phase?: string }) {
  const stage = stageOf(row);
  if (stage === 'unlocked' && phase) return <span className={phase === 'Chưa bắt đầu' ? undefined : styles.active}>{phase}</span>;
  return <span className={stage === 'pending' ? styles.pending : stage === 'confirmed' ? styles.done : styles.active}>
    {status[stage]}</span>;
}

type Props = { unit?: boolean; phase?: string; onReview?: (id: string) => void };
export function ClassTable({ unit, rows, selected, onSelect, phase, onReview, onSort, order }: Props & {
  rows: Progress[]; selected?: string; onSelect: (id: string) => void;
  onSort?: () => void; order?: number;
}) {
  return <table className={unit ? styles.table : styles.table + ' ' + styles.classes} aria-label="Tiến độ từng lớp">
    <thead><tr>
      <th scope="col">Lớp</th>{!unit && <th scope="col">Khoa</th>}
      {!onSort ? <th scope="col">SV xác nhận</th> : <th scope="col" aria-sort={order ? order > 0 ? 'ascending' : 'descending' : 'none'}>
        <button onClick={onSort}>SV xác nhận<span aria-hidden="true">{order ? order > 0 ? ' ↑' : ' ↓' : ' ↕'}</span></button>
      </th>}
      <th scope="col">LT chấm</th><th scope="col">Chữ ký</th><th scope="col">Tình trạng</th>
    </tr></thead>
    <tbody>{rows.map(row => {
      const id = row.classRoundId;
      return <tr key={id} data-selected={selected === id}>
        <th scope="row"><button className={styles.link} aria-expanded={selected === id}
          onClick={() => onSelect(id)}>{progressClassLabel(row)}</button></th>
        {!unit && <td title={row.facultyName}>{row.facultyName}</td>}
        <td>{fmt(row.selfConfirmedCount)}/{fmt(row.studentCount)}</td>
        <td>{row.classScoredCount}</td>
        <td>{row.locked || row.signedCount ? row.signedCount + '/5' : '—'}</td>
        <td>{onReview && stageOf(row) === 'pending'
          ? <button className={styles.link} onClick={() => onReview(id)}><span className={styles.pending}>
            {stages.pending} <Icon name="arrow" size={13}/></span></button>
          : <Status row={row} phase={phase}/>}</td>
      </tr>;
    })}</tbody>
  </table>;
}

function Milestone({ done, title, children }: { done: boolean; title: string; children?: ReactNode }) {
  return <li><span className={done ? styles.done : undefined} aria-hidden="true">{done ? '✓' : '○'}</span>
    <div><strong>{title}</strong>{children}</div></li>;
}

export function ProgressInspector({ unit, onScores, row, phase, onClose, onReview, onAssignments }: Props & {
  onScores?: (id:string)=>void; onAssignments?: (classId: string) => void; row: Progress; onClose: () => void }) {
  const title = 'Tiến độ lớp ' + progressClassLabel(row);
  const visible = unit ? row.submittedAt : row.facultySignedAt;
  return <SideInspector title={title} ariaLabel={title} focusKey={row.classRoundId} onClose={onClose}
    footer={(onAssignments || (onReview && visible)) && <>
      {onAssignments && <button type="button" className={kit.btn + ' ' + kit.btnSecondary}
        onClick={() => onAssignments(row.classRoundId)}>Xem phân công</button>}
      {onScores && visible && <button className={kit.btn} onClick={() => onScores(row.classRoundId)}>Xem bảng điểm lớp</button>}
      {onReview && visible && <button className={kit.btn + ' ' + kit.btnPrimary}
      onClick={() => onReview(row.classRoundId)}>{unit ? row.facultySignedAt ? 'Xem hồ sơ' : 'Kiểm tra và ký' : 'Mở hồ sơ lớp'}</button>}
    </>}>
    <div className={styles.detail} role="region" aria-label="Các mốc của lớp" tabIndex={0}>
      <strong>{row.facultyName} · {row.studentCount} sinh viên</strong>
      {progressClassLabel(row) !== row.classCode && <span>Mã lớp · {row.classCode}</span>}
      <Status row={row} phase={phase}/>
      <ol>
        <Milestone done={row.selfConfirmedCount === row.studentCount} title="Sinh viên tự đánh giá">
          {row.selfConfirmedCount}/{row.studentCount} SV đã xác nhận
        </Milestone>
        <Milestone done={row.locked} title={row.locked ? 'Lớp đã chốt điểm' : 'Lớp chưa chốt điểm'}>
          LT đã chấm {row.classScoredCount} phiếu
        </Milestone>
        <Milestone done={!!row.submittedAt} title="Ký và bàn giao cấp lớp">
          {row.signedCount}/5 vị trí đã ký
          <span>{row.advisorConfirmed ? 'GVCN đã ký đủ' : 'GVCN chưa ký đủ'}
            {row.advisorConfirmedAt && ' · ' + formatVnDateTime(row.advisorConfirmedAt)}</span>
          {row.submittedAt && <span>Gửi Khoa lúc {formatVnDateTime(row.submittedAt)}</span>}
        </Milestone>
        <Milestone done={!!row.facultySignedAt} title="Khoa ký">
          {row.facultySignedAt && formatVnDateTime(row.facultySignedAt)}
        </Milestone>
        <Milestone done={!!row.confirmedAt} title="CTSV xác nhận">
          {row.confirmedAt && formatVnDateTime(row.confirmedAt)}
        </Milestone>
      </ol>
    </div>
  </SideInspector>;
}
