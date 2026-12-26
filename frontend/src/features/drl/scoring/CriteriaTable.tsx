import type { ClassDetail } from '../api/classes';
import { scoreText } from '../shared/display';
import { memo, useMemo } from 'react';
import { ScoreCell } from './ScoreCell';
import { useCriteriaGroups } from './useCriteriaGroups';
import type { PinnedForm } from '../api/personal';
import { evaluateScores, formatTenths, type Scores, type ScoreIssue } from './scoreModel';
import drl from '../shared/DrlChrome.module.css';
import styles from './Ballot.module.css';

type Common = {
  scores: Scores; editable: boolean; busy: boolean;
  errors: ScoreIssue[]; onChange: (id: string, raw: string) => void;
};
type Personal = {
  form: PinnedForm; collapsed: boolean; draft: boolean;
  readOnly: boolean; hidden: boolean; absent: boolean;
};
type Props = Common & (Personal | { detail: ClassDetail });

function orderedGroups(form: PinnedForm) {
  return [...form.groups].sort((a, b) => a.displayOrder - b.displayOrder).map(group => {
    const rows = [...group.criteria].sort((a, b) => a.displayOrder - b.displayOrder);
    const notes = new Map<string, typeof rows>();
    for (const row of rows) {
      if (row.kind !== 'GUIDANCE' || !row.parentCriterionId) continue;
      const groupNotes = notes.get(row.parentCriterionId) ?? [];
      groupNotes.push(row);
      notes.set(row.parentCriterionId, groupNotes);
    }
    const scoring = rows.filter(row => row.kind === 'SCORING').map(row => ({
      ...row, guidance: notes.get(row.criterionId) ?? [],
    }));
    return { ...group, scoring };
  });
}

export const CriteriaTable = memo(function CriteriaTable(props: Props) {
  const { scores, editable, busy, errors, onChange } = props;
  const detail = 'detail' in props ? props.detail : undefined;
  const personal = 'form' in props ? props : undefined;
  const form = 'form' in props ? props.form : props.detail.form;
  const groups = useMemo(() => orderedGroups(form), [form]);
  const ids = groups.map(group => group.groupId);
  const mode = detail ? 'class' : 'personal';
  const prefix = detail ? 'class-' : '';
  const rowsPrefix = detail ? 'class-rows-' : 'personal-group-';
  const { closed, setClosed, toggle } = useCriteriaGroups(errors, busy, mode, personal?.collapsed ? ids : []);
  const result = evaluateScores(form, scores);
  const self = useMemo(() => {
    if (!detail) return;
    const values = Object.fromEntries(detail.scores.map(row => [row.criterionId, row.selfScore ?? '']));
    return { values, groups: evaluateScores(form, values).groups };
  }, [detail, form]);
  const readOnly = detail ? !detail.allowedActions.includes('update') : personal?.readOnly ?? true;
  const hidden = personal?.hidden;
  const absent = detail ? !(detail.classScored || editable || Object.values(scores).some(Boolean)) : personal?.absent;
  const draft = personal?.draft;
  const fallback = detail ? scoreText(detail.lockedClassTotal ?? detail.classTotal) : '—';
  return <>
    {personal && <div className={styles.bar}>
      <h2 className={styles.formTitle}>{draft ? 'Bản nháp đã lưu' : 'Phiếu tự đánh giá'}</h2>
      <button type="button" className={drl.tableLink} onClick={() => setClosed(new Set(closed.size ? [] : ids))}>
        {closed.size ? 'Mở rộng tất cả' : 'Thu gọn tất cả'}
      </button>
    </div>}
    <div
      className={`${drl.tableFrame} ${styles.tableScroll}`}
      tabIndex={0}
      role="region"
      aria-label={detail ? "Bảng điểm lớp, có thể cuộn ngang" : "Bảng tiêu chí, có thể cuộn ngang"}>
      <table className={styles.criteria + ' ' + (detail ? styles.classTable : styles.personalTable)} aria-label={detail ? "Bảng chấm điểm lớp" : "Bảng tự đánh giá"}>
        <colgroup>
          <col className={styles.numberCol} />
          <col />
          <col className={styles.maxCol} />
          {detail && <col className={styles.selfCol} />}
          <col className={styles.scoreCol} />
        </colgroup>
        <thead>
          <tr>
            <th scope="col">STT</th>
            <th scope="col">Tiêu chí và hướng dẫn</th>
            <th scope="col">Tối đa</th>
            {detail && <th scope="col">Điểm SV đã xác nhận</th>}
            <th scope="col">{detail ? "Điểm lớp" : "Tự chấm"}</th>
          </tr>
        </thead>
        {groups.map((group, groupIndex) => {
          const { scoring } = group;
          const summary = result.groups[group.groupId];
          const groupError = errors.find(error => error.groupId === group.groupId && !error.criterionId)?.message;
          return <tbody key={group.groupId}>
            <tr className={styles.group}>
              <th scope="rowgroup" colSpan={2}>
                <button
                  type="button"
                  id={`${prefix}group-${group.groupId}`}
                  className={styles.groupToggle}
                  aria-expanded={!closed.has(group.groupId)}
                  aria-controls={`${rowsPrefix}${group.groupId}`}
                  onClick={() => toggle(group.groupId)}>
                  <span aria-hidden="true">{closed.has(group.groupId) ? '▸' : '▾'}</span>
                  <span>{groupIndex + 1}. {group.name}</span>
                  <small>{hidden ? '—' : detail && absent ? 0 : summary.count}/{scoring.length} tiêu chí</small>
                </button>
                {groupError && <span role="alert" className={styles.fieldError}>{groupError}</span>}
              </th>
              <td className={styles.numeric}>{group.maxScore.replace('.', ',')}</td>
              {self && <td className={styles.numeric}>{detail?.selfConfirmed ? formatTenths(self.groups[group.groupId].tenths) : "—"}</td>}
              <td className={styles.numeric}>
                {hidden || absent ? '—' : summary.valid ? formatTenths(summary.tenths) : 'Chưa hợp lệ'}
              </td>
            </tr>
            {scoring.map((row, index) => {
              const { guidance } = row;
              return <tr
                key={row.criterionId}
                id={index === 0 ? `${rowsPrefix}${group.groupId}` : undefined}
                hidden={closed.has(group.groupId)}>
                <th scope="row">{row.outlineLabel || index + 1}</th>
                <td className={styles.content}>
                  {readOnly ? (detail ? <span>{row.content}</span> : <strong>{row.content}</strong>) : <label htmlFor={`${prefix}score-${row.criterionId}`}>{row.content}</label>}
                  {guidance.length > 0 && <ul>{guidance.map(note => <li key={note.criterionId}>{note.content}</li>)}</ul>}
                </td>
                <td className={styles.numeric}>{row.maxScore!.replace('.', ',')}</td>
                {self && <td className={styles.numeric}>{self.values[row.criterionId]?.replace(".", ",") || "—"}</td>}
                <ScoreCell
                  id={row.criterionId}
                  prefix={prefix}
                  label={`${detail ? "Điểm lớp" : "Tự chấm"} tiêu chí ${groupIndex + 1}.${index + 1}`}
                  raw={hidden || absent ? undefined : scores[row.criterionId]}
                  max={row.maxScore!}
                  asText={readOnly}
                  editable={editable}
                  busy={busy}
                  issue={errors.find(issue => issue.criterionId === row.criterionId)?.message}
                  onChange={onChange} />
              </tr>;
            })}
          </tbody>;
        })}
        <tfoot>
          <tr id={mode + "-total"} tabIndex={-1}>
            <th scope="row" colSpan={2}>{detail ? 'Tổng điểm' : draft ? 'Tổng điểm nháp' : 'Tổng điểm tự chấm'}</th>
            <td className={styles.numeric}>{form.maxScore.replace('.', ',')}</td>
            {detail && <td className={styles.numeric}>{scoreText(detail.selfTotal)}</td>}
            <td className={styles.numeric}>
              <strong>{hidden || absent ? fallback : result.valid ? formatTenths(result.total) : 'Chưa hợp lệ'}</strong>
            </td>
          </tr>
        </tfoot>
      </table>
    </div>
  </>;
});
