import type { ReactNode } from 'react';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { emptyGroup, emptyRating, emptyRow, type FormDraft } from './formModel';
import styles from './FormEditor.module.css';

type Group = FormDraft['groups'][number];
type Criterion = Group['criteria'][number];
type CriterionField = Exclude<keyof Criterion, 'key'>;
type Errors = Record<string, string>;
type Option = { value: string; label: string };
const addButton = `${kit.btn} ${kit.btnSecondary}`;
const kinds = [{ value: 'SCORING', label: 'Dòng chấm' }, { value: 'GUIDANCE', label: 'Hướng dẫn' }];

interface FieldProps {
  path: string;
  label: string;
  value: string;
  onChange: (text: string) => void;
  errors: Errors;
  mode?: 'code' | 'decimal' | 'numeric' | 'multi';
  options?: Option[];
  optional?: boolean;
}

function Field({ path, label, value, onChange, errors, mode, options, optional }: FieldProps) {
  const id = 'drl-' + path;
  const error = errors[path];
  const control = {
    name: path, id, value, required: !optional,
    'aria-invalid': error ? true : undefined,
    'aria-describedby': error ? id + '-error' : undefined,
  };
  let input: ReactNode;
  if (options) {
    input = <select {...control} onChange={e => onChange(e.target.value)}>
      {options.map(({ value, label }, i) => <option value={value} key={i}>{label}</option>)}
    </select>;
  } else if (mode === 'multi') {
    input = <textarea {...control} rows={2} onChange={e => onChange(e.target.value)} />;
  } else {
    input = <input {...control} type="text" spellCheck={mode === 'code' ? false : undefined}
      inputMode={mode === 'code' ? 'text' : mode} onChange={e => onChange(e.target.value)} />;
  }
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}{optional && <span> (tùy chọn)</span>}</label>
      {input}
      {error && <span className={styles.error} id={id + '-error'}>{error}</span>}
    </div>
  );
}

function Remove({ title, filled, onRemove }: { title: string; filled: boolean; onRemove: () => void }) {
  return (
    <button type="button" className={styles.remove} onClick={() => {
      if (!filled || window.confirm(`${title} và nội dung đã nhập?`)) {
        onRemove();
      }
    }}>{title}</button>
  );
}

function nextOrder(rows: { displayOrder: string }[]) {
  return String(rows.reduce((n, row) => Math.max(n, Number(row.displayOrder) || 0), 0) + 1);
}

function clearParent(group: Group, index: number) {
  const parent = group.criteria[index];
  if (parent.kind !== 'SCORING' || !parent.criterionCode) {
    return;
  }
  for (const row of group.criteria) {
    if (row.parentCriterionCode === parent.criterionCode) {
      row.parentCriterionCode = '';
    }
  }
}

function rowFilled(row: Criterion): boolean {
  return !!(row.criterionCode || row.content || row.maxScore || row.outlineLabel || row.parentCriterionCode);
}

function groupFilled(group: Group): boolean {
  return !!(group.name.trim() || group.maxScore.trim() || group.criteria.length > 1 || group.criteria.some(rowFilled));
}

function GroupFields({ group, index, errors, change }: {
  group: Group; index: number; errors: Errors;
  change: (mutate: (group: Group) => void, focus?: string, fieldPath?: string) => void;
}) {
  const path = `groups[${index}]`;
  const parents = [{ value: '', label: 'Chọn dòng chấm' }, ...group.criteria
    .filter(row => row.kind === 'SCORING' && row.criterionCode.trim())
    .map(row => ({ value: row.criterionCode, label: row.criterionCode }))];
  const groupField = (key: 'name' | 'displayOrder' | 'maxScore') => {
    const fieldPath = path + '.' + key;
    return {
      path: fieldPath, value: group[key], errors,
      onChange: (text: string) => change(next => { next[key] = text; }, '', fieldPath),
    };
  };
  return (
    <>
      <div className={styles.groupInfo}>
        <Field {...groupField('displayOrder')} label="Thứ tự nhóm" mode="numeric" />
        <Field {...groupField('name')} label="Tên nhóm" />
        <Field {...groupField('maxScore')} label="Điểm tối đa của nhóm" mode="decimal" />
      </div>
      {errors[path + '.criteria'] && (
        <p className={styles.error} tabIndex={-1} data-invalid="true" role="alert">
          {errors[path + '.criteria']}
        </p>
      )}
      {group.criteria.map((row, i) => {
        const field = (key: CriterionField) => {
          const fieldPath = `${path}.criteria[${i}].${key}`;
          return {
            path: fieldPath, value: row[key], errors,
            onChange: (text: string) => change(next => {
              if (key === 'kind' || key === 'criterionCode') {
                clearParent(next, i);
              }
              if (key === 'kind') {
                next.criteria[i].kind = text === 'SCORING' ? 'SCORING' : 'GUIDANCE';
                next.criteria[i].parentCriterionCode = '';
              } else {
                next.criteria[i][key] = text;
              }
            }, '', fieldPath),
          };
        };
        return (
          <fieldset key={row.key} className={styles.row}>
            <legend className={kit.srOnly}>Dòng {i + 1}</legend>
            <div className={styles.rowHeader}>
              <span className={styles.rowTitle} aria-hidden="true">Dòng {i + 1}</span>
              {group.criteria.length > 1 && (
                <Remove title="Bỏ dòng" filled={rowFilled(row)}
                  onRemove={() => change(next => {
                    clearParent(next, i);
                    next.criteria.splice(i, 1);
                  })} />
              )}
            </div>
            <div className={styles.rowFields}>
              <Field {...field('displayOrder')} label="Thứ tự" mode="numeric" />
              <Field {...field('criterionCode')} label="Mã dòng" mode="code" />
              <Field {...field('kind')} label="Loại dòng" options={kinds} />
              {row.kind === 'SCORING'
                ? <Field {...field('maxScore')} label="Điểm tối đa" mode="decimal" />
                : <Field {...field('parentCriterionCode')} label="Dòng chấm" options={parents} />}
              <Field {...field('outlineLabel')} label="Ký hiệu" optional />
            </div>
            <Field {...field('content')} label="Nội dung" mode="multi" />
          </fieldset>
        );
      })}
      <button type="button" className={addButton}
        onClick={() => change(next => { next.criteria.push(emptyRow(nextOrder(next.criteria))); },
          `${path}.criteria[${group.criteria.length}].criterionCode`)}>Thêm dòng</button>
    </>
  );
}

export function FormFields({ draft, derive, errors, update }: {
  draft: FormDraft; derive: boolean; errors: Errors;
  update: (mutate: (next: FormDraft) => void, focus?: string, fieldPath?: string) => void;
}) {
  const general = (key: 'title' | 'formCode' | 'maxScore' | 'generalInstructions') => ({
    path: key, value: draft[key], errors,
    onChange: (value: string) => update(next => { next[key] = value; }, '', key),
  });
  return (
    <>
      <div className={styles.general}>
        {derive
          ? <div className={styles.fixedCode}>Mã biểu mẫu<strong translate="no">{draft.formCode}</strong></div>
          : <Field {...general('formCode')} label="Mã biểu mẫu" mode="code" />}
        <Field {...general('title')} label="Tên biểu mẫu" />
        <Field {...general('maxScore')} label="Điểm tối đa" mode="decimal" />
      </div>
      <Field {...general('generalInstructions')} label="Hướng dẫn chung" mode="multi" optional />
      <section>
        <h2>Nhóm tiêu chí</h2>
        <p>Tổng điểm tối đa của các nhóm phải bằng điểm tối đa của biểu mẫu.</p>
        {errors.groups && <p className={styles.error} tabIndex={-1} data-invalid="true" role="alert">{errors.groups}</p>}
        {draft.groups.map((group, i) => (
          <details className={styles.group} key={group.key} open={i === 0}>
            <summary>Nhóm {i + 1}{group.name && ' · ' + group.name}
              <span>{group.criteria.length} dòng</span>
            </summary>
            <GroupFields group={group} index={i} errors={errors}
              change={(change, focus, fieldPath) => update(next => change(next.groups[i]), focus, fieldPath)} />
            {draft.groups.length > 1 && (
              <Remove title="Bỏ nhóm" filled={groupFilled(group)}
                onRemove={() => update(next => { next.groups.splice(i, 1); })} />
            )}
          </details>
        ))}
        <button type="button" className={addButton}
          onClick={() => update(next => { next.groups.push(emptyGroup(nextOrder(next.groups))); },
            `groups[${draft.groups.length}].name`)}>Thêm nhóm</button>
      </section>
      <section>
        <h2>Ngưỡng xếp loại</h2>
        <p>Mỗi mức bắt đầu từ một ngưỡng điểm riêng, bao gồm ngưỡng 0.</p>
        {errors.ratingThresholds && (
          <p className={styles.error} tabIndex={-1} data-invalid="true" role="alert">
            {errors.ratingThresholds}
          </p>
        )}
        {draft.ratingThresholds.map((rating, i) => {
          const field = (key: 'label' | 'minScore') => {
            const fieldPath = `ratingThresholds[${i}].${key}`;
            return {
              path: fieldPath, value: rating[key], errors,
              onChange: (text: string) => update(next => { next.ratingThresholds[i][key] = text; }, '', fieldPath),
            };
          };
          return (
            <div key={rating.key} className={styles.rating}>
              <Field {...field('minScore')} label="Từ điểm" mode="decimal" />
              <Field {...field('label')} label="Xếp loại" />
              {draft.ratingThresholds.length > 1 && (
                <Remove title="Bỏ ngưỡng" filled={!!(rating.minScore || rating.label)}
                  onRemove={() => update(next => { next.ratingThresholds.splice(i, 1); })} />
              )}
            </div>
          );
        })}
        <button type="button" className={addButton}
          onClick={() => update(next => { next.ratingThresholds.push(emptyRating()); },
            `ratingThresholds[${draft.ratingThresholds.length}].minScore`)}>Thêm ngưỡng</button>
      </section>
    </>
  );
}
