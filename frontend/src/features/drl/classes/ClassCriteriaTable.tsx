import { useEffect, useLayoutEffect, useState } from 'react';
import type { ClassDetail } from '../api/classes';
import { evaluateScores, formatTenths, parseScore, type Scores, type ScoreIssue } from '../personal/personalModel';
import drl from '../shared/DrlChrome.module.css';
import styles from '../personal/Personal.module.css';
import classStyles from './Classes.module.css';
import { scoreText } from './classModel';

export function ClassCriteriaTable({ detail, scores, editable, busy, errors, onChange }: {
  detail: ClassDetail; scores: Scores; editable: boolean; busy: boolean; errors: ScoreIssue[]; onChange: (id: string, raw: string) => void;
}) {
  const [closed, setClosed] = useState<Set<string>>(new Set());
  const [blurred, setBlurred] = useState<Set<string>>(new Set());
  const [focus, setFocus] = useState<string>();
  const result = evaluateScores(detail.form, scores);
  const self = Object.fromEntries(detail.scores.map(row => [row.criterionId, row.selfScore ?? '']));
  const selfResult = evaluateScores(detail.form, self);
  const hasClassValues = detail.classScored || editable || Object.values(scores).some(value => value !== '');
  useEffect(() => {
    if (!errors.length) return;
    setClosed(current => new Set([...current].filter(id => !errors.some(error => error.groupId === id))));
    const first = errors[0];
    setFocus(first.criterionId ? `class-score-${first.criterionId}` : first.groupId ? `class-group-${first.groupId}` : 'class-total');
  }, [errors]);
  useLayoutEffect(() => {
    if (!focus || busy) return;
    const target = document.getElementById(focus);
    target?.focus();
    target?.scrollIntoView({ block: 'center', inline: 'nearest' });
    setFocus(undefined);
  }, [focus, busy]);
  return <>
    <div
      className={`${drl.tableFrame} ${styles.tableScroll}`}
      tabIndex={0}
      role="region"
      aria-label="Bảng điểm lớp, có thể cuộn ngang">
      <table className={`${styles.criteria} ${classStyles.criteria}`} aria-label="Bảng chấm điểm lớp">
        <colgroup>
          <col className={styles.numberCol} />
          <col />
          <col className={styles.maxCol} />
          <col className={classStyles.selfCol} />
          <col className={styles.scoreCol} />
        </colgroup>
        <thead>
          <tr>
            <th scope="col">STT</th>
            <th scope="col">Tiêu chí và hướng dẫn</th>
            <th scope="col">Tối đa</th>
            <th scope="col">Điểm SV đã xác nhận</th>
            <th scope="col">Điểm lớp</th>
          </tr>
        </thead>
        {[...detail.form.groups].sort((a, b) => a.displayOrder - b.displayOrder).map((group, groupIndex) => {
          const rows = [...group.criteria].sort((a, b) => a.displayOrder - b.displayOrder);
          const scoring = rows.filter(row => row.kind === 'SCORING');
          const summary = result.groups[group.groupId];
          const groupError = errors.find(error => error.groupId === group.groupId && !error.criterionId)?.message;
          return <tbody key={group.groupId}>
            <tr className={styles.group}>
              <th scope="rowgroup" colSpan={2}>
                <button
                  id={`class-group-${group.groupId}`}
                  type="button"
                  className={styles.groupToggle}
                  aria-expanded={!closed.has(group.groupId)}
                  aria-controls={`class-rows-${group.groupId}`}
                  onClick={() => setClosed(current => {
                    const next = new Set(current);
                    if (next.has(group.groupId)) next.delete(group.groupId); else next.add(group.groupId);
                    return next;
                  })}>
                  <span aria-hidden="true">{closed.has(group.groupId) ? '▸' : '▾'}</span>
                  <span>{groupIndex + 1}. {group.name}</span>
                  <small>{hasClassValues ? summary.count : 0}/{scoring.length} tiêu chí</small>
                </button>
                {groupError && <span role="alert" className={styles.fieldError}>{groupError}</span>}
              </th>
              <td className={styles.numeric}>{group.maxScore.replace('.', ',')}</td>
              <td className={styles.numeric}>{detail.selfConfirmed ? formatTenths(selfResult.groups[group.groupId].tenths) : '—'}</td>
              <td className={styles.numeric}>
                {hasClassValues ? summary.valid ? formatTenths(summary.tenths) : 'Chưa hợp lệ' : '—'}
              </td>
            </tr>
            {scoring.map((row, index) => {
              const raw = scores[row.criterionId] ?? '';
              const parsed = raw ? parseScore(raw, row.maxScore!) : undefined;
              const error = errors.find(issue => issue.criterionId === row.criterionId)?.message ?? (blurred.has(row.criterionId) ? parsed?.error : undefined);
              const shown = raw && blurred.has(row.criterionId) && !parsed?.error ? formatTenths(parsed!.tenths) : raw;
              const guidance = rows.filter(note => note.kind === 'GUIDANCE' && note.parentCriterionId === row.criterionId);
              return <tr
                key={row.criterionId}
                id={index === 0 ? `class-rows-${group.groupId}` : undefined}
                hidden={closed.has(group.groupId)}>
                <th scope="row">{row.outlineLabel || index + 1}</th>
                <td className={styles.content}>
                  {detail.allowedActions.includes('update') ? <label htmlFor={`class-score-${row.criterionId}`}>{row.content}</label> : <span>{row.content}</span>}
                  {guidance.length > 0 && <ul>{guidance.map(note => <li key={note.criterionId}>{note.content}</li>)}</ul>}
                </td>
                <td className={styles.numeric}>{row.maxScore!.replace('.', ',')}</td>
                <td className={styles.numeric}>{self[row.criterionId]?.replace('.', ',') || '—'}</td>
                <td className={detail.allowedActions.includes('update') ? styles.inputCell : styles.numeric}>
                  {detail.allowedActions.includes('update') ? <input
                    id={`class-score-${row.criterionId}`}
                    type="text"
                    inputMode="decimal"
                    autoComplete="off"
                    spellCheck={false}
                    aria-label={`Điểm lớp tiêu chí ${groupIndex + 1}.${index + 1}`}
                    value={hasClassValues ? shown : ''}
                    readOnly={!editable}
                    disabled={busy}
                    aria-invalid={!!error}
                    aria-describedby={`class-limit-${row.criterionId}${error ? ` class-error-${row.criterionId}` : ''}`}
                    onChange={event => {
                      setBlurred(current => {
                        const next = new Set(current);
                        next.delete(row.criterionId);
                        return next;
                      });
                      onChange(row.criterionId, event.target.value);
                    }}
                    onBlur={() => setBlurred(current => new Set(current).add(row.criterionId))} /> : <span id={`class-score-${row.criterionId}`} tabIndex={-1}>{hasClassValues ? shown.replace('.', ',') || '—' : '—'}</span>}
                  <span id={`class-limit-${row.criterionId}`} className={styles.srOnly}>Tối đa {row.maxScore!.replace('.', ',')} điểm.</span>
                  {error && <span id={`class-error-${row.criterionId}`} className={styles.fieldError}>{error}</span>}
                </td>
              </tr>;
            })}
          </tbody>;
        })}
        <tfoot>
          <tr id="class-total" tabIndex={-1}>
            <th scope="row" colSpan={2}>Tổng điểm</th>
            <td className={styles.numeric}>{detail.form.maxScore.replace('.', ',')}</td>
            <td className={styles.numeric}>{scoreText(detail.selfTotal)}</td>
            <td className={styles.numeric}>
              <strong>{hasClassValues ? result.valid ? formatTenths(result.total) : 'Chưa hợp lệ' : scoreText(detail.lockedClassTotal ?? detail.classTotal)}</strong>
            </td>
          </tr>
        </tfoot>
      </table>
    </div>
  </>;
}
