import { useCallback, useEffect, useId, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, PaginationBar, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { listAssignmentChoices, type AssignmentRole, type RosterCheck, type RosterOption } from '../api/roster';
import { normalizeFacultyName } from '../shared/format';
import { useDrlRead } from '../shared/useDrlRead';
import styles from './AssignmentFields.module.css';

interface AssignmentProps {
  client: AuthClient;
  roundId: string;
  check: RosterCheck;
  people: Record<string, RosterOption>;
  onChange: (field: string, person: RosterOption | undefined) => void;
  errors: Record<string, string>;
  required: boolean;
  disabled: boolean;
  onForbidden: () => void;
}

interface Target {
  field: string;
  role: AssignmentRole;
  scopeId: string;
  title: string;
}

const secondary = `${kit.btn} ${kit.btnSecondary}`;
const roles = {
  LEADER: 'Lớp trưởng',
  ADVISOR: 'Giáo viên chủ nhiệm',
  REPRESENTATIVE: 'Đại diện',
};

export function personLabel(person: RosterOption) {
  if (person.name && person.code) {
    return `${person.name} (${person.code})`;
  }
  return person.name || person.code || `Mã số ${person.id}`;
}

export function AssignmentChooser({ client, roundId, target, onForbidden, onSelect, onClose,
  loadChoices = listAssignmentChoices, onConflict }:
  Pick<AssignmentProps, 'client' | 'roundId' | 'onForbidden'> & {
    target: Target;
    loadChoices?: typeof listAssignmentChoices;
    onConflict?: (error: Error) => void;
    onSelect: (person: RosterOption) => void;
    onClose: () => void;
  }) {
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  const [page, setPage] = useState(0);
  const waiting = search.trim() !== keyword;
  useEffect(() => {
    if (!waiting) {
      return;
    }
    const timer = window.setTimeout(() => {
      setKeyword(search.trim());
      setPage(0);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [search, waiting]);

  const load = useCallback((signal: AbortSignal) =>
    loadChoices(client, roundId, target.role, target.scopeId, keyword, page, signal),
    [loadChoices, client, roundId, target.role, target.scopeId, keyword, page]);
  const { data, loading, error, retry } = useDrlRead(load, !waiting);
  useEffect(() => {
    if (error instanceof ApiError && error.status === 403) {
      onForbidden();
    } else if (error instanceof ApiError && (error.status === 409 || error.code.startsWith('SYNC_'))) {
      onConflict?.(error);
    }
  }, [error, onForbidden, onConflict]);

  return (
    <ModalDialog title={target.title} onClose={onClose}>
      <SearchBox label="Tìm theo tên hoặc mã" placeholder="Tìm theo tên hoặc mã" className={styles.search}
        value={search} onChange={setSearch} maxLength={200} autoComplete="off" spellCheck={false} />
      <StatePanel loading={waiting || loading} error={error} onRetry={retry}
        empty={data?.items.length === 0}
        emptyTitle={keyword ? 'Không tìm thấy người phù hợp' : 'Chưa có người đủ điều kiện'}
        emptyAction={keyword && <button type="button" className={secondary}
          onClick={() => setSearch('')}>Xóa bộ lọc</button>} />
      {!waiting && !loading && !error && data && <>
        <ul className={styles.options}>
          {data.items.map(person => (
            <li key={person.id}>
              <button type="button" className={styles.option} onClick={() => onSelect(person)}>
                <span className={kit.srOnly}>Chọn </span>
                <span translate="no">{personLabel(person)}</span>
              </button>
            </li>
          ))}
        </ul>
        {(data.page.totalPages > 1 || page > 0) &&
          <PaginationBar page={data.page} onPageChange={setPage} />}
      </>}
    </ModalDialog>
  );
}

export function AssignmentFields({ client, roundId, check, people, onChange, errors, required, disabled,
  onForbidden }: AssignmentProps) {
  const [target, setTarget] = useState<Target | null>(null);
  const id = useId();
  if (!check.facultyScopes.length && !check.classScopes.length) {
    return null;
  }

  function field(role: AssignmentRole, scopeId: string, scopeName: string, path: string,
    savedScopeId: string | null, savedPersonId: string | null) {
    const label = roles[role];
    if (savedScopeId) {
      return (
        <div className={styles.field}>
          <span className={styles.label}>{label}</span>
          <span>{savedPersonId ? 'Đã phân công' : 'Chưa phân công'}</span>
        </div>
      );
    }
    const selected = people[path];
    const error = errors[path];
    const title = `Chọn ${label.toLowerCase()} ${scopeName}`;
    const valueId = `${id}-${path}`;
    const errorId = `${valueId}-error`;
    const description = [selected && valueId, error && errorId].filter(Boolean).join(' ');
    return (
      <div className={styles.field}>
        <div className={styles.actions}>
          <button type="button" className={`${secondary} ${styles.choose}`} disabled={disabled}
            name={path} aria-label={title} aria-haspopup="dialog" data-invalid={error ? 'true' : undefined}
            aria-describedby={description || undefined}
            onClick={() => setTarget({ role, scopeId, field: path, title })}>
            Chọn {label.toLowerCase()}
          </button>
          {selected && <button type="button" className={`${kit.btn} ${styles.clear}`} disabled={disabled}
            aria-label={`Bỏ chọn ${label.toLowerCase()} ${scopeName}`}
            onClick={() => onChange(path, undefined)}>Bỏ chọn</button>}
        </div>
        {selected && <span id={valueId} translate="no">{personLabel(selected)}</span>}
        {error && <span id={errorId} className={styles.error} role="alert">{error}</span>}
      </div>
    );
  }

  const hasNewScopes = check.facultyScopes.some(row => !row.facultyRoundId) ||
    check.classScopes.some(row => !row.classRoundId);
  return (
    <section className={styles.assignments} aria-labelledby={id}>
      <h3 id={id}>Phân công</h3>
      {hasNewScopes && <p>{required
        ? 'Cần phân công đủ người cho từng lớp và khoa mới.'
        : 'Có thể bổ sung phân công trước khi mở đợt.'}</p>}
      {check.facultyScopes.map(faculty => {
        const facultyLabel = normalizeFacultyName(faculty.name, faculty.facultyId);
        const childClasses = check.classScopes.filter(row => row.facultyId === faculty.facultyId);
        return (
          <div key={faculty.facultyId} className={styles.facultyGroup}>
            <div className={`${styles.row} ${styles.facultyRow}`}>
              <strong>{facultyLabel}</strong>
              {field('REPRESENTATIVE', faculty.facultyId, facultyLabel,
                `facultyAssignments.${faculty.facultyId}.representativeStaffId`,
                faculty.facultyRoundId, faculty.representativeStaffId)}
            </div>
            {childClasses.map(row => {
              const name = row.name || `Lớp ${row.evaluationClassId}`;
              const prefix = `classAssignments.${row.evaluationClassId}`;
              return (
                <div key={row.evaluationClassId} className={`${styles.row} ${styles.classRow}`}>
                  <strong>{name}</strong>
                  {field('LEADER', row.evaluationClassId, name, `${prefix}.leaderStudentId`,
                    row.classRoundId, row.leaderStudentId)}
                  {field('ADVISOR', row.evaluationClassId, name, `${prefix}.advisorStaffId`,
                    row.classRoundId, row.advisorStaffId)}
                </div>
              );
            })}
          </div>
        );
      })}
      {target && !disabled && <AssignmentChooser key={target.field} target={target} client={client}
        roundId={roundId} onForbidden={onForbidden} onClose={() => setTarget(null)}
        onSelect={person => {
          onChange(target.field, person);
          setTarget(null);
        }} />}
    </section>
  );
}
