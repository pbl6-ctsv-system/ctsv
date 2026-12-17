import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  listPeople, type AssignmentPosition, type ClassScope, type FacultyScope, type Person,
} from '../api/assignments';
import type { AssignmentRole } from '../api/roster';
import type { Tagged } from '../api/rounds';
import { AssignmentChooser, personLabel } from '../roster/AssignmentFields';
import { primary, secondary } from '../rounds/RoundEditorFields';
import controls from '../rounds/RoundEditors.module.css';
import { positionNote } from './assignmentLabels';
import styles from './AssignmentEditor.module.css';

type Snapshot = Tagged<ClassScope | FacultyScope>;

export interface Draft {
  original: Snapshot;
  leaderStudentId: Person | null;
  advisorStaffId: Person | null;
  representativeStaffId: Person | null;
  reason: string;
}

interface Props {
  client: AuthClient;
  draft: Draft;
  dirty: boolean;
  busy: boolean;
  locked: boolean;
  fields: Record<string, string>;
  formId?: string;
  hideActions?: boolean;
  onChange: (next: Draft) => void;
  onSave: (next: Draft) => void;
  onDiscard: () => void;
  onForbidden: () => void;
  onConflict: (error: Error) => void;
}

interface PositionField {
  field: 'leaderStudentId' | 'advisorStaffId' | 'representativeStaffId';
  label: string;
  role: AssignmentRole;
  position: AssignmentPosition;
}

function positions(row: ClassScope | FacultyScope): PositionField[] {
  if ('classRoundId' in row) {
    return [
      { field: 'leaderStudentId', role: 'LEADER', label: 'lớp trưởng', position: row.leader },
      { field: 'advisorStaffId', role: 'ADVISOR', label: 'giáo viên chủ nhiệm', position: row.advisor },
    ];
  }
  return [{ field: 'representativeStaffId', role: 'REPRESENTATIVE', label: 'đại diện Khoa', position: row.representative }];
}

function canChoose({ data, etag }: Snapshot, position: AssignmentPosition) {
  const action = data.status === 'DRAFT' ? 'update' : 'reassign';
  return !!etag && data.status !== 'PUBLISHED' && data.allowedActions.includes(action) &&
    position.allowedActions.includes(action);
}

export function initialDraft(original: Snapshot): Draft {
  const draft: Draft = { original, leaderStudentId: null, advisorStaffId: null, representativeStaffId: null, reason: '' };
  for (const { field, position } of positions(original.data)) {
    const prefill = original.data.status === 'DRAFT' && canChoose(original, position);
    draft[field] = position.assigned ?? (prefill ? position.suggested : null);
  }
  return draft;
}

export function isDraftWritable(draft: Draft, locked: boolean): boolean {
  return !locked && positions(draft.original.data).some(({ position }) => canChoose(draft.original, position));
}

export function AssignmentEditor({ client, draft, dirty, busy, locked, fields, formId, hideActions = false,
  onChange, onSave, onDiscard, onForbidden, onConflict }: Props) {
  const { original, reason } = draft;
  const row = original.data;
  const scopeId = 'classRoundId' in row ? row.classRoundId : row.facultyRoundId;
  const open = row.status === 'OPEN';
  const entries = positions(row);
  const writable = isDraftWritable(draft, locked);
  const [target, setTarget] = useState<PositionField>();
  const [issues, setIssues] = useState<Record<string, string>>({});
  const form = useRef<HTMLFormElement>(null);
  const id = useId();
  const reasonError = issues.reason || fields.reason;

  useEffect(() => {
    if (!busy && (Object.keys(fields).length || Object.keys(issues).length)) {
      form.current?.querySelector<HTMLElement>(
        '[aria-invalid="true"]:not(:disabled), [data-invalid="true"]:not(:disabled), [role="alert"]',
      )?.focus();
    }
  }, [fields, issues, busy]);

  function change(next: Draft) {
    setIssues({});
    onChange(next);
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!writable || busy) return;
    const errors: Record<string, string> = {};
    if (!entries.some(({ field, position }) => draft[field]?.id !== position.assigned?.id)) {
      errors.form = open ? 'Chọn người mới trước khi lưu.' : 'Phân công chưa thay đổi.';
    }
    if (open) {
      for (const { field, label } of entries) {
        if (!draft[field]) errors[field] = `Cần chọn ${label} khi đợt đang mở.`;
      }
      if (reason.trim().length < 5 || reason.trim().length > 500) {
        errors.reason = 'Nhập lý do từ 5 đến 500 ký tự, không tính khoảng trắng ở hai đầu.';
      }
    }
    setIssues(errors);
    if (!Object.keys(errors).length) onSave({ ...draft, reason: reason.trim() });
  }

  return (
    <>
      <form id={formId} className={styles.editor} ref={form} noValidate onSubmit={submit}>
        {entries.map(entry => {
          const { field, label, position } = entry;
          const selected = draft[field];
          const changed = selected?.id !== position.assigned?.id;
          const suggestion = !!selected && selected.id === position.suggested?.id;
          const note = !changed && positionNote(position);
          const error = issues[field] || fields[field];
          const valueId = `${id}-${field}`;
          return (
            <div className={styles.field} key={field}>
              <h3>{label.charAt(0).toUpperCase() + label.slice(1)}</h3>
              <div id={valueId} className={styles.field}>
                {changed && position.assigned &&
                  <span className={styles.hint}>Đã lưu · <span translate="no">{personLabel(position.assigned)}</span></span>}
                {selected && <span translate="no">{personLabel(selected)}</span>}
                {changed && <span className={styles.note}>{suggestion ? 'Gợi ý · Chưa lưu' :
                  selected ? 'Đã chọn · Chưa lưu' : 'Để trống · Chưa lưu'}</span>}
                {note && <span className={styles.note}>{note}</span>}
                {!selected && !note && !changed && <span>Chưa phân công</span>}
                {error && <span className={controls.error} role="alert">{error}</span>}
              </div>
              {writable && canChoose(original, position) && (
                <div className={styles.actions}>
                  <button type="button" name={field} className={secondary} disabled={busy}
                    aria-haspopup="dialog" aria-describedby={valueId} data-invalid={error ? 'true' : undefined}
                    onClick={() => setTarget(entry)}>Chọn {label}</button>
                  {!open && selected && <button type="button" className={secondary} disabled={busy}
                    aria-label={`Bỏ chọn ${label}`} onClick={() => change({ ...draft, [field]: null })}>Bỏ chọn</button>}
                </div>
              )}
            </div>
          );
        })}
        {open && (writable || reason) && (
          <div className={styles.field}>
            <label htmlFor={id}>Lý do thay người</label>
            <textarea id={id} rows={3} name="reason" className={controls.input} value={reason}
              required disabled={busy} readOnly={!writable} aria-invalid={!!reasonError} aria-describedby={id + '-hint'}
              onChange={event => change({ ...draft, reason: event.currentTarget.value })}
              onKeyDown={event => {
                if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
                  event.preventDefault();
                  form.current?.requestSubmit();
                }
              }} />
            <span id={id + '-hint'} className={reasonError ? controls.error : styles.hint}>
              {reasonError || 'Từ 5 đến 500 ký tự. Lịch sử và chữ ký cũ được giữ nguyên.'}
            </span>
          </div>
        )}
        {issues.form && <span className={controls.error} role="alert" tabIndex={-1}>{issues.form}</span>}
        {!hideActions && (dirty || writable) && <div className={styles.actions}>
          {writable && <button type="submit" className={primary} disabled={busy}>
            {busy ? 'Đang lưu…' : open ? 'Lưu thay đổi' : 'Lưu phân công'}
          </button>}
          {dirty && <button type="button" className={secondary} disabled={busy} onClick={onDiscard}>Bỏ thay đổi</button>}
        </div>}
      </form>
      {target && writable && !busy && canChoose(original, target.position) && (
        <AssignmentChooser client={client} roundId={row.roundId} loadChoices={listPeople}
          onConflict={error => { setTarget(undefined); onConflict(error); }}
          target={{ ...target, title: `Chọn ${target.label}`, scopeId }} onForbidden={onForbidden}
          onClose={() => setTarget(undefined)} onSelect={person => {
            change({ ...draft, [target.field]: person });
            setTarget(undefined);
          }} />
      )}
    </>
  );
}
