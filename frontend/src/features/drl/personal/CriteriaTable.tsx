import { useEffect, useLayoutEffect, useState } from 'react';
import type { PinnedForm } from '../api/personal';
import { evaluateScores, formatTenths, parseScore, type Scores, type ScoreIssue } from './personalModel';
import drl from '../shared/DrlChrome.module.css';
import styles from './Personal.module.css';

export function CriteriaTable({ form, scores, editable, busy, hidden, absent, errors, onChange }: {
  form: PinnedForm; scores: Scores; editable: boolean; busy: boolean; hidden: boolean; absent: boolean;
  errors: ScoreIssue[]; onChange: (id: string, raw: string) => void;
}) {
  const [closed, setClosed] = useState<Set<string>>(new Set());
  const [blurred, setBlurred] = useState<Set<string>>(new Set());
  const [focus, setFocus] = useState<string>();
  const result = evaluateScores(form, scores);
  useEffect(() => {
    if (!errors.length) return;
    setClosed(current => new Set([...current].filter(id => !errors.some(error => error.groupId === id))));
    const first = errors[0];
    setFocus(first.criterionId ? `score-${first.criterionId}` : first.groupId ? `group-${first.groupId}` : 'personal-total');
  }, [errors]);
  useLayoutEffect(() => {
    if (!focus || busy) return;
    const target = document.getElementById(focus);
    target?.focus();
    target?.scrollIntoView({ block: 'center', inline: 'nearest' });
    setFocus(undefined);
  }, [focus, busy]);
  return <>
    <p className={styles.scrollHint}>Kéo ngang để xem đủ các cột điểm trên màn hình hẹp.</p>
    <div
      className={`${drl.tableFrame} ${styles.tableScroll}`}
      tabIndex={0}
      role="region"
      aria-label="Bảng tiêu chí, có thể cuộn ngang">
      <table className={styles.criteria} aria-label="Bảng tự đánh giá">
        <colgroup>
          <col className={styles.numberCol} />
          <col />
          <col className={styles.maxCol} />
          <col className={styles.scoreCol} />
        </colgroup>
        <thead>
          <tr>
            <th scope="col">STT</th>
            <th scope="col">Tiêu chí và hướng dẫn</th>
            <th scope="col">Tối đa</th>
            <th scope="col">Tự chấm</th>
          </tr>
        </thead>
        {[...form.groups].sort((a, b) => a.displayOrder - b.displayOrder).map((group, groupIndex) => {
          const rows = [...group.criteria].sort((a, b) => a.displayOrder - b.displayOrder);
          const scoring = rows.filter(row => row.kind === 'SCORING');
          const summary = result.groups[group.groupId];
          const groupError = errors.find(error => error.groupId === group.groupId && !error.criterionId)?.message;
          return <tbody key={group.groupId}>
            <tr className={styles.group}>
              <th scope="rowgroup" colSpan={2}>
                <button
                  type="button"
                  id={`group-${group.groupId}`}
                  className={styles.groupToggle}
                  aria-expanded={!closed.has(group.groupId)}
                  aria-controls={`personal-group-${group.groupId}`}
                  onClick={() => setClosed(current => {
                    const next = new Set(current);
                    if (next.has(group.groupId)) next.delete(group.groupId); else next.add(group.groupId);
                    return next;
                  })}>
                  <span aria-hidden="true">{closed.has(group.groupId) ? '▸' : '▾'}</span>
                  <span>{groupIndex + 1}. {group.name}</span>
                  <small>{hidden ? '—' : summary.count}/{scoring.length} tiêu chí</small>
                </button>
                {groupError && <span role="alert" className={styles.fieldError}>{groupError}</span>}
              </th>
              <td className={styles.numeric}>{group.maxScore.replace('.', ',')}</td>
              <td className={styles.numeric}>
                {hidden || absent ? '—' : summary.valid ? formatTenths(summary.tenths) : 'Chưa hợp lệ'}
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
                id={index === 0 ? `personal-group-${group.groupId}` : undefined}
                hidden={closed.has(group.groupId)}>
                <th scope="row">{row.outlineLabel || index + 1}</th>
                <td className={styles.content}>
                  <label htmlFor={`score-${row.criterionId}`}>{row.content}</label>
                  {guidance.length > 0 && <ul>{guidance.map(note => <li key={note.criterionId}>{note.content}</li>)}</ul>}
                </td>
                <td className={styles.numeric}>{row.maxScore!.replace('.', ',')}</td>
                <td className={styles.inputCell}>
                  <input
                    id={`score-${row.criterionId}`}
                    type="text"
                    inputMode="decimal"
                    autoComplete="off"
                    aria-label={`Tự chấm tiêu chí ${groupIndex + 1}.${index + 1}`}
                    value={hidden || absent ? '' : shown}
                    readOnly={!editable}
                    disabled={busy}
                    aria-invalid={!!error}
                    aria-describedby={`limit-${row.criterionId}${error ? ` error-${row.criterionId}` : ''}`}
                    onChange={event => {
                      setBlurred(current => {
                        const next = new Set(current);
                        next.delete(row.criterionId);
                        return next;
                      });
                      onChange(row.criterionId, event.target.value);
                    }}
                    onBlur={() => setBlurred(current => new Set(current).add(row.criterionId))} />
                  <span id={`limit-${row.criterionId}`} className={styles.srOnly}>Tối đa {row.maxScore!.replace('.', ',')} điểm.</span>
                  {error && <span id={`error-${row.criterionId}`} className={styles.fieldError}>{error}</span>}
                </td>
              </tr>;
            })}
          </tbody>;
        })}
        <tfoot>
          <tr id="personal-total" tabIndex={-1}>
            <th scope="row" colSpan={2}>Tổng điểm tự chấm</th>
            <td className={styles.numeric}>{form.maxScore.replace('.', ',')}</td>
            <td className={styles.numeric}>
              <strong>{hidden || absent ? '—' : result.valid ? formatTenths(result.total) : 'Chưa hợp lệ'}</strong>
            </td>
          </tr>
        </tfoot>
      </table>
    </div>
  </>;
}
