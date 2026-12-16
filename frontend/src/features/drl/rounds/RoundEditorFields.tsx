import { useEffect, useId, useState, type InputHTMLAttributes, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { listForms } from '../api/forms';
import { listSemesters, type Schedule } from '../api/rounds';
import { needsSubMinuteStep } from '../shared/roundTime';
import styles from './RoundEditors.module.css';

export const primary = `${kit.btn} ${kit.btnPrimary}`;
export const secondary = `${kit.btn} ${kit.btnSecondary}`;
export const scheduleFields = {
  selfStartAt: 'Bắt đầu tự đánh giá',
  commonSelfDeadline: 'Hạn tự đánh giá chung',
  classStartAt: 'Bắt đầu chấm cấp lớp',
  classDeadline: 'Hạn chấm cấp lớp',
} satisfies Record<keyof Schedule, string>;
export const scheduleKeys = Object.keys(scheduleFields) as (keyof Schedule)[];
export type FieldIssues = Record<string, string>;

interface FieldProps {
  label: string;
  issue?: string;
  children: (id: string, describedBy: string | undefined) => ReactNode;
}

function Field({ label, issue, children }: FieldProps) {
  const id = useId();
  const issueId = issue ? `${id}-error` : undefined;
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      {children(id, issueId)}
      {issue && <span className={styles.error} id={issueId}>{issue}</span>}
    </div>
  );
}

export function InputField({ label, issue, ...input }: InputHTMLAttributes<HTMLInputElement>
  & Omit<FieldProps, 'children'>) {
  return (
    <Field label={label} issue={issue}>
      {(id, errorId) => <input {...input} id={id} className={styles.input}
        aria-invalid={Boolean(issue)} aria-describedby={errorId} />}
    </Field>
  );
}

export function ReasonField({ value, issue, onChange }: {
  value: string;
  issue?: string;
  onChange: (value: string) => void;
}) {
  return (
    <Field label="Lý do" issue={issue}>
      {(id, errorId) => <textarea id={id} name="reason" className={styles.input} rows={3} maxLength={500}
        value={value} onChange={event => onChange(event.target.value)} required
        aria-invalid={Boolean(issue)} aria-describedby={errorId} />}
    </Field>
  );
}

export function ScheduleFields({ draft, issues, onChange }: {
  draft: Schedule;
  issues: FieldIssues;
  onChange: (field: keyof Schedule, value: string) => void;
}) {
  return (
    <fieldset className={styles.schedule}>
      <legend>Lịch đánh giá <span className={styles.hint}>(giờ Việt Nam)</span></legend>
      {scheduleKeys.map(field => (
        <InputField key={field} label={scheduleFields[field]} type="datetime-local"
          step={needsSubMinuteStep(draft[field]) ? '0.001' : undefined}
          name={`schedule.${field}`} value={draft[field]} issue={issues[`schedule.${field}`]}
          onChange={event => onChange(field, event.target.value)} required />
      ))}
    </fieldset>
  );
}

export interface Choice { id: string; label: string }
type ChoiceKind = 'semester' | 'form';

const chooser = {
  semester: { label: 'Học kỳ', search: 'Tìm học kỳ', field: 'semesterId' },
  form: { label: 'Biểu mẫu tiêu chí', search: 'Tìm mã biểu mẫu', field: 'formVersionId' },
} as const;

async function loadOptions(client: AuthClient, kind: ChoiceKind, query: string, page: number, signal: AbortSignal) {
  if (kind === 'semester') {
    const result = await listSemesters(client, query, page, signal);
    return {
      items: result.items.map(row => ({
        id: row.semesterId,
        label: row.semesterName ? `${row.semesterCode} · ${row.semesterName}` : row.semesterCode,
      })),
      pages: result.page.totalPages,
    };
  }
  const result = await listForms(client, query, page, signal);
  return {
    items: result.items.map(row => ({
      id: row.formVersionId,
      label: `${row.formCode} · Phiên bản ${row.formVersion} · ${row.title}`,
    })),
    pages: result.page.totalPages,
  };
}

export function RoundChoice({ client, kind, selected, issue, onSelect }: {
  client: AuthClient;
  kind: ChoiceKind;
  selected: Choice | null;
  issue?: string;
  onSelect: (value: Choice | null) => void;
}) {
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(0);
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{
    request: string; items?: Choice[]; pages?: number; error?: unknown;
  }>();
  const request = JSON.stringify([query, page, attempt]);
  useEffect(() => {
    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      try {
        const options = await loadOptions(client, kind, query.trim(), page, controller.signal);
        if (!controller.signal.aborted) {
          setResult({ request, ...options });
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          setResult({ request, error });
        }
      }
    }, query ? 200 : 0);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [client, kind, query, page, request]);

  const current = result?.request === request ? result : undefined;
  const items = current?.items ?? [];
  const options = selected && !items.some(row => row.id === selected.id) ? [selected, ...items] : items;
  const labels = chooser[kind];
  const lower = labels.label.toLocaleLowerCase('vi-VN');
  return (
    <div className={styles.choice}>
      <InputField label={labels.search} type="search" maxLength={kind === 'semester' ? 200 : 64}
        value={query} onChange={event => {
          setPage(0);
          setQuery(event.target.value);
        }} />
      <Field label={labels.label} issue={issue}>
        {(id, errorId) => (
          <select id={id} name={labels.field} className={styles.input} value={selected?.id ?? ''}
            aria-invalid={Boolean(issue)} aria-describedby={errorId} required
            onChange={event => onSelect(options.find(row => row.id === event.target.value) ?? null)}>
            <option value="">Chọn {lower}</option>
            {options.map(row => <option key={row.id} value={row.id}>{row.label}</option>)}
          </select>
        )}
      </Field>
      {!current && <span className={styles.hint} role="status">Đang tải {lower}…</span>}
      {current?.error != null && <StatePanel error={current.error} onRetry={() => setAttempt(value => value + 1)} />}
      {current?.items && !items.length && <p className={styles.hint}>Không có mục phù hợp.</p>}
      {Boolean(page > 0 || (current?.pages ?? 0) > 1) && (
        <nav className={styles.choicePages} aria-label={`Phân trang ${lower}`}>
          <button type="button" className={secondary} disabled={!page} onClick={() => setPage(value => value - 1)}>
            Trang trước
          </button>
          <span className={styles.hint}>Trang {page + 1}</span>
          <button type="button" className={secondary} disabled={page + 1 >= (current?.pages ?? 0)}
            onClick={() => setPage(value => value + 1)}>
            Trang sau
          </button>
        </nav>
      )}
    </div>
  );
}
