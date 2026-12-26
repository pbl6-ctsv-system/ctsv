import { useState, type ReactNode } from 'react';
import { groupBalance } from './formChanges';
import { levels } from '../api/results';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { formatScore } from '../shared/format';
import { emptyGroup, emptyRating, emptyRow, formCounts, formScoreError, nextOrder, normalizeFormScore, type FormDraft } from './formModel';
import styles from './FormEditor.module.css';

type Group = FormDraft['groups'][number];
type Criterion = Group['criteria'][number];
type Errors = Record<string, string>;
const addButton = `${kit.btn} ${kit.btnSecondary}`;

interface FieldProps {
  path: string;
  label: string;
  value: string;
  onChange: (text: string) => void;
  errors: Errors;
  mode?: 'decimal' | 'multi';
  optional?: boolean;
  hideLabel?: boolean;
}

function Field({ path, label, value, onChange, errors, mode, optional, hideLabel }: FieldProps) {
  const id = 'drl-' + path;
  const [checkScore, setCheckScore] = useState(false);
  const score = mode === 'decimal' ? normalizeFormScore(value) : undefined;
  const error = errors[path] ?? (checkScore && score === '' ? formScoreError : undefined);

  function formatOnBlur() {
    if (!score) {
      setCheckScore(true);
      return;
    }
    const formatted = formatScore(score);
    if (formatted !== value) {
      onChange(formatted);
    }
  }

  const control = {
    name: path, id, value, required: !optional,
    'aria-invalid': error ? true : undefined,
    'aria-describedby': error ? id + '-error' : undefined,
  };
  let input: ReactNode;
  if (mode === 'multi') {
    input = <textarea {...control} rows={2} onChange={e => onChange(e.target.value)} />;
  } else {
    input = <input {...control} type="text"
      inputMode={mode} onChange={e => onChange(e.target.value)}
      onBlur={mode === 'decimal' ? formatOnBlur : undefined} />;
  }
  return (
    <div className={styles.field}>
      <label htmlFor={id} className={hideLabel ? kit.srOnly : undefined}>{label}{optional && <span> (tùy chọn)</span>}</label>
      {input}
      {error && <span className={styles.error} id={id + '-error'}>{error}</span>}
    </div>
  );
}

function Remove({ title, filled, onRemove, compact, message }: {
  title: string; filled: boolean; onRemove: () => void; compact?: boolean; message?: string;
}) {
  return (
    <button type="button" className={styles.remove} title={title} aria-label={title} onClick={() => {
      if (!filled || window.confirm(message ?? `${title} và nội dung đã nhập?`)) {
        onRemove();
      }
    }}>{compact ? <Icon name="close" size={16} /> : title}</button>
  );
}

function rowFilled(row: Criterion): boolean {
  return !!(row.content.trim() || row.maxScore);
}

function groupFilled(group: Group): boolean {
  return !!(group.name.trim() || group.maxScore.trim() || group.criteria.length > 1 || group.criteria.some(rowFilled));
}

function GroupFields({ group, index, firstNumber, errors, change, onRemove }: {
  onRemove?: () => void;
  group: Group; index: number; firstNumber: number; errors: Errors;
  change: (mutate: (group: Group) => void, focus?: string, fieldPath?: string) => void;
}) {
  const path = `groups[${index}]`;
  // Keep payload indices for field errors, even when a note follows a different criterion in the source.
  const criteria: number[] = [];
  const notes = new Map<string, number[]>();
  group.criteria.forEach((row, i) => {
    if (row.kind === 'SCORING') {
      criteria.push(i);
    } else {
      const children = notes.get(row.parentCriterionCode) ?? [];
      children.push(i);
      notes.set(row.parentCriterionCode, children);
    }
  });

  function addRow(parent?: Criterion) {
    change(next => {
      const row = emptyRow(nextOrder(next.criteria), next.criteria);
      if (parent) {
        row.kind = 'GUIDANCE';
        row.parentCriterionCode = parent.criterionCode;
      }
      next.criteria.push(row);
    }, `${path}.criteria[${group.criteria.length}].content`);
  }

  function rowField(i: number, key: 'content' | 'maxScore') {
    const fieldPath = `${path}.criteria[${i}].${key}`;
    return {
      path: fieldPath, value: group.criteria[i][key], errors,
      onChange: (text: string) => change(next => { next.criteria[i][key] = text; }, '', fieldPath),
    };
  }

  const groupField = (key: 'name' | 'maxScore') => {
    const fieldPath = path + '.' + key;
    return {
      path: fieldPath, value: group[key], errors,
      onChange: (text: string) => change(next => { next[key] = text; }, '', fieldPath),
    };
  };
  return (
    <>
      <div className={styles.groupInfo}>
        <Field {...groupField('name')} label="Tên nhóm" />
        <Field {...groupField('maxScore')} label="Điểm tối đa của nhóm" mode="decimal" />
      </div>
      {errors[path + '.criteria'] && (
        <p className={styles.error} tabIndex={-1} data-invalid="true" id={'drl-' + path + '.criteria'} role="alert">
          {errors[path + '.criteria']}
        </p>
      )}
      {criteria.map((i, position) => {
        const row = group.criteria[i];
        const children = notes.get(row.criterionCode) ?? [];
        const label = `Tiêu chí ${firstNumber + position}`;
        return (
          <fieldset className={styles.criterion} key={row.key}>
            <legend className={kit.srOnly}>{label}</legend>
            <div className={styles.scoring}>
              <Field {...rowField(i, 'content')} label={label} mode="multi" />
              <Field {...rowField(i, 'maxScore')} label="Điểm tối đa" mode="decimal" />
              <button type="button" className={addButton} onClick={() => addRow(row)}>
                <Icon name="plus" size={16} />Hướng dẫn
              </button>
              {criteria.length > 1 && (
                <Remove title="Bỏ tiêu chí" compact filled={rowFilled(row) || children.length > 0}
                  message={children.length ? `Bỏ tiêu chí này và ${children.length} hướng dẫn đi kèm?` : undefined}
                  onRemove={() => change(next => {
                    next.criteria = next.criteria.filter(item => item.criterionCode !== row.criterionCode
                      && item.parentCriterionCode !== row.criterionCode);
                  })} />
              )}
            </div>
            {!!children.length && <details className={styles.guidance}>
              <summary>{children.length} hướng dẫn</summary>
              {children.map((child, n) => (
                <div className={styles.note} key={group.criteria[child].key}>
                  <Field {...rowField(child, 'content')} label={`Hướng dẫn ${n + 1}`} mode="multi" />
                  <Remove title="Bỏ hướng dẫn" compact filled={rowFilled(group.criteria[child])}
                    onRemove={() => change(next => { next.criteria.splice(child, 1); })} />
                </div>
              ))}
            </details>}
          </fieldset>
        );
      })}
      <div className={styles.groupActions}>
        <button type="button" className={addButton} onClick={() => addRow()}>
          <Icon name="plus" size={16} />Thêm tiêu chí
        </button>
        {onRemove && <Remove title="Bỏ nhóm" filled={groupFilled(group)} onRemove={onRemove}
          message={`Bỏ nhóm này cùng ${criteria.length} tiêu chí và ${group.criteria.length - criteria.length} hướng dẫn?`} />}
      </div>
    </>
  );
}

export function FormFields({ draft, errors, update, groups, derived, uid }: {
  groups: boolean; derived: boolean; uid: string;
  draft: FormDraft; errors: Errors;
  update: (mutate: (next: FormDraft) => void, focus?: string, fieldPath?: string) => void;
}) {
  const general = (key: 'title' | 'maxScore' | 'generalInstructions') => ({
    path: key, value: draft[key], errors,
    onChange: (value: string) => update(next => { next[key] = value; }, '', key),
  });
  const { sum, difference } = groupBalance(draft);
  const points = (value: number) => (value / 10).toLocaleString('vi-VN', { minimumFractionDigits: 1 });
  const unusual = draft.ratingThresholds.some(t => t.label.trim() && !levels.includes(t.label.trim()));
  let nextNumber = 1;
  return (
    <>
      <div role="tabpanel" id={uid + '-panel-general'} aria-labelledby={uid + '-tab-general'} hidden={groups} className={styles.generalTab}>
        <section className={styles.panel}>
          <h2 className={kit.srOnly}>Thông tin chung</h2>
          <div className={styles.general}>
            <Field {...general('title')} label="Tên biểu mẫu" />
            <Field {...general('maxScore')} label="Điểm tối đa" mode="decimal" />
          </div>
          <Field {...general('generalInstructions')} label="Hướng dẫn chung" mode="multi" optional />
        </section>
        <section className={styles.panel}>
          <div className={styles.sectionTitle}>
            <div>
              <h2>Ngưỡng xếp loại</h2>
              <p>Mỗi mức có một điểm bắt đầu riêng. Cần có một mức từ 0 điểm.</p>
            </div>
            <button type="button" className={addButton}
              onClick={() => update(next => { next.ratingThresholds.push(emptyRating()); },
                `ratingThresholds[${draft.ratingThresholds.length}].minScore`)}><Icon name="plus" size={16} />Thêm ngưỡng</button>
          </div>
          {unusual && <p className={styles.warning}>Có nhãn xếp loại chưa tương thích với thống kê học kỳ. Hãy đối chiếu sáu mức chuẩn trước khi sử dụng.</p>}
          {errors.ratingThresholds && (
            <p className={styles.error} tabIndex={-1} data-invalid="true" id="drl-ratingThresholds" role="alert">
              {errors.ratingThresholds}
            </p>
          )}
          <div className={styles.ratings}>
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
                  <Field {...field('minScore')} label="Từ điểm" hideLabel={i > 0} mode="decimal" />
                  <Field {...field('label')} label="Xếp loại" hideLabel={i > 0} />
                  {draft.ratingThresholds.length > 1 && (
                    <Remove title="Bỏ ngưỡng" compact filled={!!(rating.minScore || rating.label)}
                      onRemove={() => update(next => { next.ratingThresholds.splice(i, 1); })} />
                  )}
                </div>
              );
            })}
          </div>
        </section>
      </div>
      <section role="tabpanel" id={uid + '-panel-groups'} aria-labelledby={uid + '-tab-groups'} hidden={!groups}>
        <div className={styles.sectionTitle}>
          <div>
            <h2 className={kit.srOnly}>Nhóm tiêu chí</h2>
            <p>{formCounts(draft)}</p>
          </div>
          <button type="button" className={addButton}
            onClick={() => update(next => { next.groups.push(emptyGroup(nextOrder(next.groups))); },
              `groups[${draft.groups.length}].name`)}><Icon name="plus" size={16} />Thêm nhóm</button>
        </div>
        <div className={styles.balance} role="status">
          <span>Tổng điểm tối đa các nhóm</span>{' '}
          {difference === undefined || sum === undefined ? 'Chưa đủ dữ liệu' : <strong>
            {points(sum)} / {points(sum - difference)} {difference === 0 ? '✓' :
              <span className={styles.warning}> · {difference > 0 ? 'Vượt' : 'Thiếu'} {points(Math.abs(difference))} điểm</span>}
          </strong>}
        </div>
        {errors.groups && <p className={styles.error} tabIndex={-1} data-invalid="true" id="drl-groups" role="alert">{errors.groups}</p>}
        {draft.groups.map((group, i) => {
          const count = group.criteria.filter(row => row.kind === 'SCORING').length;
          const firstNumber = nextNumber;
          nextNumber += count;
          return (
            <details className={styles.group} key={group.key} open={!derived && i === 0}>
              <summary>
                <Icon name="chevron-down" size={16} />
                <span>Nhóm {i + 1}{group.name && ' · ' + group.name}</span>
                <span>{count} tiêu chí · {group.maxScore || '—'} điểm</span>
              </summary>
              <GroupFields group={group} index={i} firstNumber={firstNumber} errors={errors}
                onRemove={draft.groups.length > 1 ? () => update(next => { next.groups.splice(i, 1); }) : undefined}
                change={(change, focus, fieldPath) => update(next => change(next.groups[i]), focus, fieldPath)} />
            </details>
          );
        })}
      </section>
    </>
  );
}
