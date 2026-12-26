import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, SegmentedControl, SideInspector, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  getAssignmentClass, getAssignmentFaculty, listAssignmentOptions, saveClassAssignment, saveFacultyAssignment,
  type AssignmentClassroom, type AssignmentFaculty, type AssignmentPerson, type TaggedAssignmentClassroom,
  type TaggedAssignmentFaculty,
} from '../api/assignments';
import type { AdvisorScope, AssignmentRole, RosterOption } from '../api/roster';
import type { RoundStatus } from '../api/rounds';
import { AssignmentOptionsPager } from '../shared/AssignmentPicker';
import { assignmentErrorMessage, parseAssignmentWriteError } from '../shared/assignmentErrors';
import { useDebouncedPageSearch } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import { canAssign } from './assignmentView';
import styles from './Assignments.module.css';

export const roleNames = { LEADER: 'Lớp trưởng', ADVISOR: 'GVCN', REPRESENTATIVE: 'Đại diện Khoa' };

export interface EditTarget {
  key: string;
  role: AssignmentRole;
  scopeId: string;
  scopeName: string;
  department: string;
  advisorConfirmed?: boolean;
  before: AssignmentPerson | null;
  status: RoundStatus;
}

interface Props {
  client: AuthClient;
  roundId: string;
  target: EditTarget;
  active: boolean;
  onDirtyChange: (dirty: boolean) => void;
  onBusyChange: (busy: boolean) => void;
  canAdvance?: boolean;
  facultyClasses?: number;
  previousScope?: string;
  onUpdated: (saved: AssignmentClassroom | AssignmentFaculty, advance: boolean) => void;
  onForbidden: (error: Error) => void;
  onClose: () => void;
  onReload: () => void;
}

function nameOf(person: AssignmentPerson) {
  return person.name || person.code || 'Chưa có tên';
}

export function AssignmentEditor({
  client, roundId, target, active, onDirtyChange, onBusyChange, onUpdated, onForbidden, onClose, onReload, canAdvance, previousScope, facultyClasses,
}: Props) {
  const uid = useId();
  const { role, scopeId, scopeName, department, before, status } = target;
  const open = status === 'OPEN';
  const title = open ? 'Thay ' + ({ LEADER: 'lớp trưởng', ADVISOR: 'giáo viên chủ nhiệm',
    REPRESENTATIVE: 'đại diện Khoa' })[role] : (before ? 'Thay đổi ' : 'Phân công ') + roleNames[role];
  const placeholder = role === 'LEADER' ? 'Tìm theo MSSV, họ tên' : 'Tìm theo mã cán bộ, họ tên';
  const [advisorScope, setAdvisorScope] = useState<AdvisorScope>('MANAGING_FACULTY');
  // undefined keeps the incumbent, null explicitly clears a draft assignment.
  const [pick, setPick] = useState<RosterOption | null>();
  const canClear = status === 'DRAFT' && !!before;
  const [discard, setDiscard] = useState(false);
  const [reason, setReason] = useState('');
  const [failure, setFailure] = useState<{ message: string; reload: boolean; reason?: boolean }>();
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  const mounted = useRef(true);
  const input = useRef<HTMLInputElement>(null);
  const reasonInput = useRef<HTMLTextAreaElement>(null);
  const search = useDebouncedPageSearch();
  const { debouncedKeyword: keyword, page, setPage } = search;
  const loadingSearch = keyword !== search.keyword.trim();

  const load = useCallback((signal: AbortSignal) => role === 'REPRESENTATIVE'
    ? getAssignmentFaculty(client, roundId, scopeId, signal)
    : getAssignmentClass(client, roundId, scopeId, signal), [client, role, roundId, scopeId]);
  const query = useDrlRead<TaggedAssignmentClassroom | TaggedAssignmentFaculty>(load, active);
  const row = query.data?.detail;
  const etag = query.data?.etag;
  const position = row && ('representative' in row ? row.representative : role === 'LEADER' ? row.leader : row.advisor);
  const stale = !!row && (!position || !etag || row.status !== status || !canAssign(row.status, position)
    || position.assigned?.id !== before?.id);
  const loadOptions = useCallback((signal: AbortSignal) => {
    const options = { page, size: 20, keyword };
    return listAssignmentOptions(client, roundId, role === 'REPRESENTATIVE'
      ? { ...options, role, facultyRoundId: scopeId }
      : role === 'ADVISOR' ? { ...options, role, classRoundId: scopeId, advisorScope }
      : { ...options, role, classRoundId: scopeId }, signal);
  }, [client, roundId, role, scopeId, keyword, advisorScope, page]);
  const choices = useDrlRead(loadOptions, active && !!row && !stale && !query.error && !loadingSearch);
  const denied = [query.error, choices.error].find(error => error instanceof ApiError && error.status === 403);

  useLayoutEffect(() => {
    if (denied) onForbidden(denied);
  }, [denied, onForbidden]);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  useEffect(() => {
    if (active && row) input.current?.focus({ preventScroll: true });
  }, [active, row]);
  useLayoutEffect(() => {
    if (failure?.reason && !busy) reasonInput.current?.focus();
  }, [failure, busy]);

  function select(person?: RosterOption | null) {
    setPick(person);
    onDirtyChange(person !== undefined || !!reason.trim());
    if (!failure?.reload) setFailure(undefined);
  }

  async function save(advance = false) {
    if (!row || !etag || pick === undefined || (pick === null && !canClear)
      || pick?.id === before?.id || stale || sending.current || failure?.reload) return;
    const assignedId = pick?.id ?? null;
    if (open && reason.trim().length < 5) {
      setFailure({ message: 'Nhập lý do thay đổi từ 5 đến 500 ký tự.', reload: false, reason: true });
      return;
    }
    sending.current = true;
    setBusy(true);
    onBusyChange(true);
    setFailure(undefined);
    try {
      // The peer role must come from the same version as If-Match, even when it is no longer eligible.
      const saved = 'representative' in row
        ? await saveFacultyAssignment(client, roundId, row.facultyRoundId, etag, {
          representativeStaffId: assignedId, reason,
        })
        : await saveClassAssignment(client, roundId, row.classRoundId, etag, {
          leaderStudentId: role === 'LEADER' ? assignedId : row.leader.assigned?.id ?? null,
          advisorStaffId: role === 'ADVISOR' ? assignedId : row.advisor.assigned?.id ?? null,
          reason,
        });
      if (mounted.current) onUpdated(saved.detail, advance);
    } catch (error) {
      if (mounted.current) {
        if (error instanceof ApiError && error.status === 403) {
          onForbidden(error);
          return;
        }
        const parsed = parseAssignmentWriteError(error);
        const reasonError = open && parsed.fields.reason;
        setFailure({ message: reasonError || parsed.message, reason: !!reasonError,
          reload: parsed.reloadSuggested || !parsed.code });
      }
    } finally {
      sending.current = false;
      if (mounted.current) {
        setBusy(false);
        onBusyChange(false);
      }
    }
  }

  if (!active || denied) return null;
  function requestClose() {
    if (sending.current) return;
    if ((pick !== undefined || !!reason.trim()) && !stale && !failure?.reload) setDiscard(true);
    else onClose();
  }
  const needsReload = stale || failure?.reload;
  const disabled = pick === undefined || !row || busy || !!needsReload || (open && !reason.trim());
  return <>
    <SideInspector ariaLabel={title} title={title} focusKey={target.key} loading={query.loading}
      error={query.error} onRetry={query.retry} onClose={requestClose}
      className={styles.editor}
      footer={row && <>
        {pick !== undefined && <div className={styles.picked} role="status">
          {pick ? 'Đã chọn · ' + nameOf(pick) + (open && pick.name && pick.code ? ' · ' + pick.code : '') : 'Vị trí sẽ để trống sau khi lưu.'}
        </div>}
        {open && (pick || reason) && !stale && <label className={styles.reason}>
          Lý do thay đổi *
          <textarea ref={reasonInput} value={reason} rows={2} placeholder="Nhập lý do" required maxLength={500}
            aria-invalid={failure?.reason} aria-describedby={failure?.reason ? uid + '-error' : undefined}
            disabled={busy || needsReload} onChange={event => {
              const value = event.target.value;
              setReason(value);
              onDirtyChange(!!pick || !!value.trim());
              setFailure(undefined);
            }} />
        </label>}
        {open && pick && !needsReload && <small className={styles.impact}>{role === 'REPRESENTATIVE'
          ? 'Thay đổi áp dụng cho toàn bộ ' + facultyClasses + ' lớp của Khoa trong đợt này.'
          : 'Người cũ sẽ mất quyền phụ trách tại vị trí này sau khi lưu.'}</small>}
        {failure && <p id={uid + '-error'} className={styles.error} role="alert">{failure.message}</p>}
        <div className={styles.actions}>
          <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} disabled={busy} onClick={open ? requestClose : onClose}>Hủy</button>
          {needsReload ? (
            <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} onClick={onReload}>Tải lại phân công</button>
          ) : (
            <>
              <button type="button" className={`${kit.btn} ${pick === null ? kit.btnDanger : canAdvance ? kit.btnSecondary : kit.btnPrimary}`}
                disabled={disabled} onClick={() => void save()}>
                {busy ? 'Đang lưu…' : pick === null ? 'Gỡ phân công' : canAdvance ? 'Lưu' : before ? 'Lưu thay đổi' : 'Lưu phân công'}
              </button>
              {canAdvance && pick !== null && <button type="button" className={`${kit.btn} ${kit.btnPrimary}`}
                disabled={disabled} onClick={() => void save(true)}>Lưu và tiếp tục <Icon name="arrow" size={15} /></button>}
            </>
          )}
        </div>
      </>}>
      <div className={styles.context}>
        <div><strong>{scopeName}</strong>{department && ' · ' + department}</div>
        {previousScope && <div role="status" className={styles.complete}>Đã lưu phân công · {previousScope}</div>}
        {before && <div className={styles.incumbent}>
          <span>Đang phụ trách · <strong>{nameOf(before)}</strong>{before.name && before.code && ' · ' + before.code}</span>
          {canClear && !stale && <button type="button" className={styles.remove} disabled={busy || needsReload}
            onClick={() => select(pick === null ? undefined : null)}>{pick === null ? 'Hủy gỡ' : 'Gỡ phân công'}</button>}
        </div>}
        {pick === null && <div className={styles.error}>Cần phân công lại trước khi mở đợt.</div>}
        {stale ? <p role="alert" className={styles.error}>Vị trí đã thay đổi hoặc bị khóa. Hãy tải lại phân công.</p> : <>
          {role === 'ADVISOR' && (
            <SegmentedControl ariaLabel="Phạm vi tìm GVCN" value={advisorScope}
              options={[{ value: 'MANAGING_FACULTY', label: 'Khoa quản lý' },
                { value: 'ALL_FACULTIES', label: 'Tất cả Khoa' }]}
              onChange={value => {
                if (busy || needsReload || value === advisorScope) return;
                setPage(0);
                select();
                setAdvisorScope(value === 'ALL_FACULTIES' ? 'ALL_FACULTIES' : 'MANAGING_FACULTY');
              }} />
          )}
          <div className={styles.search}>
            <Icon name="search" size={16} />
            <input type="search" autoComplete="off" aria-label={placeholder} placeholder={placeholder} ref={input}
              disabled={busy || needsReload} maxLength={200} value={search.keyword}
              onChange={event => search.setKeyword(event.target.value)} />
          </div>
        </>}
      </div>
      {!stale && (choices.loading || loadingSearch ? <div role="status">Đang tải danh sách…</div>
        : choices.error ? <StatePanel error={new Error(assignmentErrorMessage(choices.error))} onRetry={choices.retry} />
        : !choices.data?.items.length ? <p role="status">{keyword ? 'Không tìm thấy người phù hợp.' : 'Không có người đủ điều kiện phân công trong phạm vi này.'}</p> : (
          <div role="radiogroup" aria-label={`Danh sách ${roleNames[role]}`} className={styles.options}>
            {choices.data.items.map(option => {
              const incumbent = before?.id === option.id;
              const selected = (pick === undefined ? before?.id : pick?.id) === option.id;
              return (
                <label className={styles.choice} key={option.id}>
                  <input type="radio" name={uid} value={option.id} checked={selected}
                    disabled={busy || incumbent || needsReload} onChange={() => select(option)} />
                  <span>
                    <strong>{option.name || 'Chưa có tên'}</strong>
                    {incumbent && <small className={styles.current}>Đang phụ trách</small>}
                    <small>{[option.code, option.description, option.sourceAssigned && 'Theo phân công Đào tạo'].filter(Boolean).join(' · ')}</small>
                  </span>
                </label>
              );
            })}
          </div>
        ))}
      {!stale && choices.data && <AssignmentOptionsPager page={choices.data.page} onPage={next => {
        input.current?.focus({ preventScroll: true });
        setPage(next);
      }} />}
    </SideInspector>
    {discard && <ModalDialog title="Bỏ thay đổi chưa lưu?" onClose={() => setDiscard(false)} footer={<>
      <button type="button" className={kit.btn} onClick={() => setDiscard(false)}>Tiếp tục chỉnh sửa</button>
      <button type="button" className={`${kit.btn} ${kit.btnDanger}`} onClick={onClose}>Bỏ thay đổi</button>
    </>}>Thay đổi tại {scopeName} chưa được lưu.</ModalDialog>}
  </>;
}
