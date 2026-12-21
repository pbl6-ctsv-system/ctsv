import { useEffect, useLayoutEffect, useState } from 'react';
import { Icon } from '../../src/shared/ui/Icon';
import drl from '../../src/features/drl/shared/DrlChrome.module.css';
import { form, formatScore, parseScore, validateScores, type Scores, type ScoreError } from './model';
import styles from './Prototype.module.css';

interface Props {
  scores: Scores;
  selfScores?: Scores;
  isClass: boolean;
  editable: boolean;
  busy?: boolean;
  hidden?: boolean;
  absent?: boolean;
  selfVisible?: boolean;
  errors: ScoreError[];
  onChange: (id: string, raw: string) => void;
}

export function CriteriaTable({ scores, selfScores, isClass, editable, busy = false, hidden, absent,
  selfVisible = true, errors, onChange }: Props) {
  const [closed, setClosed] = useState<Set<string>>(new Set());
  const [touched, setTouched] = useState<Set<string>>(() => new Set(Object.keys(scores)));
  const [focusTarget, setFocusTarget] = useState<string>();
  const result = validateScores(scores);
  const selfResult = selfScores ? validateScores(selfScores) : undefined;

  useEffect(() => {
    if (!errors.length) return;
    setClosed(current => new Set([...current].filter(id => !errors.some(error => error.groupId === id))));
    const first = errors[0];
    setFocusTarget(first.criterionId ? `score-${first.criterionId}` : first.groupId ? `group-${first.groupId}` : 'score-total');
  }, [errors]);

  useLayoutEffect(() => {
    if (!focusTarget) return;
    const target = document.getElementById(focusTarget);
    target?.focus();
    target?.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' });
    setFocusTarget(undefined);
  }, [focusTarget]);

  const displayTotal = hidden || absent ? '—' : result.valid ? formatScore(result.total) : '—';
  return <>
    <p className={styles.tableHint}><Icon name="chevron-left" size={14} /> Kéo ngang để xem đủ các cột điểm.</p>
    <div className={`${drl.tableFrame} ${styles.tableScroll}`} tabIndex={0} role="region" aria-label="Bảng tiêu chí, có thể cuộn ngang">
      <table className={`${styles.criteria} ${isClass ? styles.classCriteria : ''}`} aria-label={isClass ? 'Bảng chấm điểm lớp' : 'Bảng tự đánh giá'}>
        <colgroup><col className={styles.numberCol} /><col /><col className={styles.maxCol} />
          {isClass && <col className={styles.selfCol} />}<col className={styles.scoreCol} /></colgroup>
        <thead><tr><th scope="col">STT</th><th scope="col">Tiêu chí và hướng dẫn</th>
          <th scope="col">Tối đa</th>{isClass && <th scope="col">Điểm SV<br />đã xác nhận</th>}
          <th scope="col">{isClass ? 'Điểm lớp' : 'Tự chấm'}</th></tr></thead>
        {form.groups.map(group => {
          const sum = result.groups[group.id];
          const groupError = result.errors.find(error => error.groupId === group.id && !error.criterionId);
          return <tbody key={group.id}>
            <tr className={styles.group}>
              <th scope="rowgroup" colSpan={2}>
                <button type="button" id={`group-${group.id}`} className={styles.groupToggle}
                  aria-expanded={!closed.has(group.id)} aria-controls={group.criteria.map(row => `criterion-row-${row.id}`).join(' ')}
                  onClick={() => setClosed(current => {
                    const next = new Set(current); next.has(group.id) ? next.delete(group.id) : next.add(group.id); return next;
                  })}>
                  <Icon name={closed.has(group.id) ? 'chevron' : 'chevron-down'} size={16} />
                  <span>{group.roman}. {group.name}</span>
                  <small>{hidden ? '—' : sum.count}/{group.criteria.length} tiêu chí</small>
                </button>
              </th>
              <td className={styles.numeric}>{formatScore(group.max)}</td>
              {isClass && <td className={styles.numeric}>
                {selfVisible && selfResult ? formatScore(selfResult.groups[group.id].tenths / 10) : '—'}
              </td>}
              <td className={`${styles.numeric} ${!sum.valid ? styles.invalidTotal : ''}`}>
                {hidden || absent ? '—' : sum.valid ? formatScore(sum.tenths / 10) : 'Chưa hợp lệ'}
              </td>
            </tr>
            {group.criteria.map((row, index) => {
              const raw = scores[row.id] ?? '';
              const parsed = raw ? parseScore(raw, row.max) : undefined;
              const error = errors.find(item => item.criterionId === row.id)?.message
                ?? (touched.has(row.id) ? parsed?.error : undefined);
              const shown = !touched.has(row.id) || parsed?.error || !raw
                ? raw : formatScore((parsed?.tenths ?? 0) / 10);
              return <tr key={row.id} id={`criterion-row-${row.id}`} hidden={closed.has(group.id)}
                className={error ? styles.invalidRow : undefined}>
                <th scope="row" className={styles.rowNumber}>{row.number}.</th>
                <td className={styles.criterionContent}>
                  <label htmlFor={editable ? `score-${row.id}` : undefined}>{row.content}</label>
                  {row.guidance.length > 0 && <ul>{row.guidance.map((text, n) => <li key={n}>{text}</li>)}</ul>}
                  {group.roman === 'V' && index === 0 && <p className={styles.helper}>Chỉ chấm khi đủ điều kiện chức trách; lớp đối chiếu bên ngoài hệ thống.</p>}
                </td>
                <td className={`${styles.numeric} ${styles.maximum}`}>{formatScore(row.max)}</td>
                {isClass && <td className={styles.numeric}>{selfVisible && selfScores?.[row.id]
                  ? formatScore(Number(selfScores[row.id])) : '—'}</td>}
                <td className={styles.inputCell}>
                  {editable ? <>
                    <input id={`score-${row.id}`} type="text" inputMode="decimal" autoComplete="off"
                      aria-label={`${isClass ? 'Điểm lớp' : 'Tự chấm'} tiêu chí ${group.roman}.${row.number}`}
                      disabled={busy}
                      value={shown} aria-invalid={!!error} aria-describedby={`limit-${row.id}${error ? ` error-${row.id}` : ''}`}
                      onChange={event => {
                        setTouched(current => { const next = new Set(current); next.delete(row.id); return next; });
                        onChange(row.id, event.target.value);
                      }}
                      onBlur={() => setTouched(current => new Set(current).add(row.id))} />
                    <span id={`limit-${row.id}`} className={styles.srOnly}>Tối đa {formatScore(row.max)} điểm.</span>
                    {error && <span className={styles.fieldError} id={`error-${row.id}`}>{error}</span>}
                  </> : <span className={styles.readScore}>{hidden || absent || !raw ? '—' : parsed?.error ? raw : formatScore((parsed?.tenths ?? 0) / 10)}</span>}
                </td>
              </tr>;
            })}
            {groupError && <tr hidden={closed.has(group.id)}><td colSpan={isClass ? 5 : 4} className={styles.fieldError}>{groupError.message}</td></tr>}
          </tbody>;
        })}
        <tfoot><tr id="score-total" tabIndex={-1}>
          <th scope="row" colSpan={2}>Tổng điểm {isClass ? '' : 'tự chấm'}</th>
          <td className={styles.numeric}>{formatScore(form.max)}</td>
          {isClass && <td className={styles.numeric}>{selfVisible && selfResult ? formatScore(selfResult.total) : '—'}</td>}
          <td className={styles.numeric}><strong>{displayTotal}</strong></td>
        </tr></tfoot>
      </table>
    </div>
  </>;
}
