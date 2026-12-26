import { useState, type ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import type { FormDetail, FormPayload } from '../api/forms';
import { formatScore } from '../shared/format';
import drl from '../shared/DrlChrome.module.css';
import { formCounts } from './formModel';
import styles from './FormsPage.module.css';

type Model = FormDetail | FormPayload;
type Group = Model['groups'][number];
type Row = Group['criteria'][number];

export function FormPreview({ model, onOpenBase, children, action }: {
  model: Model; onOpenBase?: (id: string) => void; children?: ReactNode; action?: ReactNode;
}) {
  const detail = 'formVersionId' in model ? model : undefined;
  const Heading = detail ? 'h1' : 'h2';
  const Section = detail ? 'h2' : 'h3';
  const [closed, collapse] = useState(new Set<number>());
  const [visible, show] = useState(new Set<string>());
  const keys = model.groups.flatMap(group => group.criteria.filter(c => c.kind === 'GUIDANCE')
    .map(c => group.displayOrder + ':' + ('parentCriterionId' in c ? c.parentCriterionId : c.parentCriterionCode)));
  const all = keys.length > 0 && keys.every(key => visible.has(key));
  const collapsed = closed.size === model.groups.length;
  let position = 0;
  return <div className={styles.tree}>
    <div className={drl.pageHeader}>
      <Heading className={drl.pageTitle}>{model.title}</Heading>{action}
    </div>
    <div className={styles.total}>
      {detail && <span>{!detail.title.startsWith('[' + detail.formCode + ']') && <b>{detail.formCode} · </b>}
        Phiên bản {detail.formVersion}</span>}
      <span>{formCounts(model)}</span><strong>Tối đa {formatScore(model.maxScore)} điểm</strong>
    </div>
    {detail?.baseFormVersionId && onOpenBase && <p className={styles.origin}>Kế thừa từ{' '}
      <button type="button" className={styles.originLink} onClick={() => onOpenBase(detail.baseFormVersionId!)}>
        {detail.baseFormVersion ? 'phiên bản ' + detail.baseFormVersion : 'phiên bản gốc'}
      </button></p>}
    {children}
    <Section className={styles.ratingTitle}>Ngưỡng xếp loại</Section>
    <dl className={drl.factStrip + ' ' + drl.factStripCompact}>
      {[...model.ratingThresholds].sort((a, b) => Number(a.minScore) - Number(b.minScore)).map(t =>
        <div key={t.minScore}><dt>{t.label}</dt><dd>Từ {formatScore(t.minScore)} điểm</dd></div>)}
    </dl>
    {model.generalInstructions && <><Section className={styles.ratingTitle}>Hướng dẫn chung</Section>
      <p className={styles.instructions}>{model.generalInstructions}</p></>}
    <div className={styles.tools}>
      <Section>Nội dung tiêu chí</Section>
      {!!keys.length && <label><input type="checkbox" checked={all} onChange={() => {
        show(new Set(all ? [] : keys));
        if (!all) collapse(new Set());
      }} /> Hiện hướng dẫn</label>}
      <button type="button" className={styles.originLink} onClick={() => collapse(new Set(collapsed ? [] : model.groups.map(g => g.displayOrder)))}>
        {collapsed ? 'Mở tất cả' : 'Thu gọn tất cả'}</button>
    </div>
    <div className={drl.tableFrame + ' ' + styles.criteriaFrame}>
      <table className={styles.criteria} aria-label="Tiêu chí đánh giá">
        <thead><tr><th scope="col">STT</th><th scope="col">Nội dung tiêu chí</th><th scope="col">Điểm tối đa</th></tr></thead>
        {model.groups.map((group, i) => {
          const expanded = !closed.has(group.displayOrder);
          const notes = new Map<string, Row[]>();
          for (const row of group.criteria) {
            const key = 'parentCriterionId' in row ? row.parentCriterionId : row.parentCriterionCode;
            if (key) {
              if (!notes.has(key)) notes.set(key, []);
              notes.get(key)!.push(row);
            }
          }
          return <tbody key={group.displayOrder}>
            <tr className={styles.group}>
              <td colSpan={2}><button type="button" aria-expanded={expanded} onClick={() => {
                const next = new Set(closed);
                if (expanded) next.add(group.displayOrder); else next.delete(group.displayOrder);
                collapse(next);
              }}><Icon name={expanded ? 'chevron-down' : 'chevron'} size={16} />Nhóm {i + 1}. {group.name}</button></td>
              <td>{formatScore(group.maxScore)} điểm</td>
            </tr>
            {group.criteria.filter(c => c.kind === 'SCORING').map(row => {
              const id = 'criterionId' in row ? row.criterionId : row.criterionCode;
              const key = group.displayOrder + ':' + id;
              const children = notes.get(id);
              return <tr key={key} hidden={!expanded}>
                <th scope="row">{++position}.</th>
                <td>{row.outlineLabel && !/^\d+\.?$/.test(row.outlineLabel) && <b>{row.outlineLabel} </b>}
                  <span>{row.content}</span>
                  {children && <details open={visible.has(key)}>
                    <summary onClick={e => {
                      e.preventDefault();
                      const next = new Set(visible);
                      if (next.has(key)) next.delete(key); else next.add(key);
                      show(next);
                    }}>{children.length} hướng dẫn <Icon name="chevron-down" size={14} /></summary>
                    <ul>{children.map(note => <li key={note.criterionCode}>{note.outlineLabel && <b>{note.outlineLabel} </b>}{note.content}</li>)}</ul>
                  </details>}
                </td>
                <td>{row.maxScore !== null && formatScore(row.maxScore) + ' điểm'}</td>
              </tr>;
            })}
          </tbody>;
        })}
      </table>
    </div>
  </div>;
}
