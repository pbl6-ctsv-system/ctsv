import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { DataTable, NoticeBanner, PaginationBar, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import {
  listRosterCandidates, listRosterFilters, type FilterKind, type RosterCandidate,
  type RosterFilter, type RosterOption, type RosterReceipt, type RosterSelection,
} from '../api/roster';
import { isRoundId, type RoundDetail } from '../api/rounds';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { useDrlRead } from '../useDrlRead';
import { RosterReview, type RosterCommand } from './RosterReview';
import { reasonLabels, ReasonCounts } from './RosterSummary';
import styles from './Roster.module.css';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  listUrl: string;
  currentUrl: string;
  onNavigate: (href: string) => void;
  onSaved: (receipt: RosterReceipt) => void;
}

const catalogs = [
  ['facultyId', 'FACULTY', 'Khoa quản lý'],
  ['evaluationClassId', 'EVALUATION_CLASS', 'Lớp đánh giá'],
  ['cohortId', 'COHORT', 'Khóa tuyển sinh'],
] as const;
const modes = {
  STUDENTS: 'Từng sinh viên', CLASSES_IN_FILTER: 'Theo lớp', ALL_FILTERED: 'Toàn bộ kết quả lọc',
};
type Mode = keyof typeof modes;

function readFilter(search: string) {
  const params = new URLSearchParams(search);
  const filter: RosterFilter = {};
  for (const [field] of catalogs) {
    const id = params.get(field);
    if (isRoundId(id)) filter[field] = id;
  }
  const curriculum = params.get('curriculumType');
  if (curriculum === 'CN' || curriculum === 'KS') filter.curriculumType = curriculum;
  return filter;
}

function Catalog({ client, roundId, kind, label, filter, value, onChange, onForbidden }: {
  client: AuthClient; roundId: string; kind: FilterKind; label: string; filter: RosterFilter; value?: string;
  onChange: (value: string) => void; onForbidden: () => void;
}) {
  const [page, setPage] = useState(0);
  const [previous, setPrevious] = useState<RosterOption[]>([]);
  const { data, error, loading, retry } = useDrlRead(useCallback((signal: AbortSignal) =>
    listRosterFilters(client, roundId, kind, filter, page, signal), [client, roundId, kind, filter, page]));
  useEffect(() => {
    if (error instanceof ApiError && error.status === 403) onForbidden();
  }, [error, onForbidden]);
  const options = [...previous, ...(data?.items ?? [])];
  const more = data && page + 1 < data.page.totalPages;
  return (
    <div className={styles.filter}>
      <label htmlFor={kind}>{label}</label>
      <select id={kind} value={value ?? ''} disabled={loading && !previous.length}
        onChange={event => onChange(event.currentTarget.value)}>
        <option value="">{loading && !previous.length ? 'Đang tải…' : 'Tất cả'}</option>
        {value && !options.some(item => item.id === value) &&
          <option value={value}>{loading ? 'Đang tải…' : `Mã ${value}`}</option>}
        {options.map(item => <option key={item.id} value={item.id}>{item.name || item.code || item.id}</option>)}
      </select>
      {more && <button type="button" className={styles.textButton} onClick={() => {
        setPrevious(options);
        setPage(page + 1);
      }}>Tải thêm {label.toLowerCase()}</button>}
      {error && <button type="button" className={styles.textButton} onClick={retry}>Thử tải lại {label.toLowerCase()}</button>}
    </div>
  );
}

function Candidates({ rows, selected, mode, toggle, canAdd }: {
  rows: RosterCandidate[]; selected: Set<string>; mode: Mode; toggle: (id: string) => void; canAdd: boolean;
}) {
  const selectableClasses = new Map<string, string>();
  if (mode === 'CLASSES_IN_FILTER') {
    for (const row of rows) {
      if (row.evaluationClassId) {
        selectableClasses.set(row.evaluationClassId, row.evaluationClassName || row.evaluationClassId);
      }
    }
  }
  return (
    <>
      {selectableClasses.size > 0 && canAdd && (
        <fieldset className={styles.classes}>
          <legend>Lớp trên trang này</legend>
          {Array.from(selectableClasses, ([id, name]) => (
            <label key={id}><input type="checkbox" checked={selected.has(id)} onChange={() => toggle(id)}
              aria-label={`Chọn lớp ${name}`} />{name}</label>
          ))}
        </fieldset>
      )}
      <DataTable ariaLabel="Ứng viên xét điểm rèn luyện">
        <thead><tr>
          <th scope="col">Sinh viên</th><th scope="col">Lớp đào tạo</th>
          <th scope="col">Lớp đánh giá</th><th scope="col">Khoa quản lý</th>
          <th scope="col">Hệ đào tạo</th><th scope="col">Kết quả xét</th>
        </tr></thead>
        <tbody>
          {rows.map(row => {
            const eligible = row.reason === 'ELIGIBLE';
            const chosen = mode === 'ALL_FILTERED' || (mode === 'STUDENTS'
              ? selected.has(row.studentId) : !!row.evaluationClassId && selected.has(row.evaluationClassId));
            const name = row.studentName || `Sinh viên ${row.studentId}`;
            const selectable = canAdd && mode === 'STUDENTS' && eligible;
            const Identity = selectable ? 'label' : 'div';
            return (
              <tr key={row.studentId} className={canAdd && chosen && eligible ? kitStyles.tableRowSelected : undefined}>
                <td data-label="Sinh viên">
                  <Identity className={styles.identity}>
                    {selectable && (
                      <input type="checkbox" aria-label={`Chọn ${name}`} checked={chosen} onChange={() => toggle(row.studentId)} />
                    )}
                    <span><strong>{name}</strong><span translate="no">{row.studentCode}</span></span>
                  </Identity>
                </td>
                <td data-label="Lớp đào tạo">{row.trainingClassName || '—'}</td>
                <td data-label="Lớp đánh giá">{row.evaluationClassName || '—'}</td>
                <td data-label="Khoa quản lý">{row.facultyName || '—'}</td>
                <td data-label="Hệ đào tạo">{row.curriculumType === 'CN' ? 'Cử nhân' : row.curriculumType === 'KS' ? 'Kỹ sư' : '—'}</td>
                <td data-label="Kết quả xét"><StatusTag label={reasonLabels[row.reason]}
                  tone={eligible ? 'ok' : row.reason === 'ALREADY_IN_ROUND' ? 'muted' : 'warn'} /></td>
              </tr>
            );
          })}
        </tbody>
      </DataTable>
    </>
  );
}

export function RosterPicker({ client, round, listUrl, currentUrl, onNavigate, onSaved }: Props) {
  const { roundId } = round;
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const rawPage = Number(params.get('candidatePage'));
  const page = Number.isInteger(rawPage) && rawPage > 0 && rawPage <= 2147483647 ? rawPage : 0;
  params.delete('candidatePage');
  const search = params.toString();
  const filter = useMemo(() => readFilter(search), [search]);
  const [mode, setMode] = useState<Mode>('STUDENTS');
  const [selected, setSelected] = useState(new Set<string>());
  const [review, setReview] = useState<RosterSelection>();
  const [people, setPeople] = useState<Record<string, RosterOption>>({});
  const lastCommand = useRef<RosterCommand | null>(null);
  const [issue, setIssue] = useState('');
  const [denied, setDenied] = useState(false);
  const forbid = useCallback(() => setDenied(true), []);
  const [pageTarget, setPageTarget] = useState<string>();
  const dirty = selected.size > 0 || mode === 'ALL_FILTERED' || Object.keys(people).length > 0;
  useDirtyGuard(dirty && !denied && !review && !pageTarget);
  useLayoutEffect(() => {
    if (pageTarget) {
      onNavigate(pageTarget);
      setPageTarget(undefined);
    }
  }, [pageTarget, onNavigate]);
  useLayoutEffect(() => { setReview(undefined); }, [currentUrl]);
  const anchor = useRef<HTMLDivElement>(null);
  const preview = useDrlRead(useCallback((signal: AbortSignal) =>
    listRosterCandidates(client, roundId, filter, page, signal), [client, roundId, filter, page]), !review && !denied);
  const data = preview.data;
  const canAdd = !!data?.allowedActions.includes('create');
  const error = preview.error;
  const closed = error instanceof ApiError && ['DRL_ROSTER_WINDOW_CLOSED', 'DRL_PUBLISHED_ROSTER_LOCKED'].includes(error.code);
  useLayoutEffect(() => {
    if (!review) anchor.current?.focus();
  }, [page, review]);
  function applyFilter(next: RosterFilter) {
    const query = new URLSearchParams();
    for (const [name, value] of Object.entries(next)) {
      if (value) query.set(name, value);
    }
    onNavigate(listUrl + '&chon=1' + (query.size ? '&' + query : ''));
  }
  function changePage(nextPage: number) {
    setIssue('');
    const query = new URL(currentUrl, window.location.origin);
    query.searchParams.delete('candidatePage');
    if (nextPage) query.searchParams.set('candidatePage', String(nextPage));
    setPageTarget(query.pathname + query.search);
  }
  function toggle(id: string) {
    setIssue('');
    const next = new Set(selected);
    if (next.has(id)) next.delete(id);
    else if (next.size < 10000) next.add(id);
    else setIssue('Mỗi lượt có thể chọn tối đa 10.000 mục.');
    setSelected(next);
  }
  function check() {
    if (!canAdd) return;
    if (mode === 'ALL_FILTERED') setReview({ mode, filter });
    else if (!selected.size) setIssue(mode === 'STUDENTS' ? 'Chọn ít nhất một sinh viên.' : 'Chọn ít nhất một lớp.');
    else if (mode === 'STUDENTS') setReview({ mode, studentIds: [...selected] });
    else setReview({ mode, filter, evaluationClassIds: [...selected] });
  }

  if (denied || (error instanceof ApiError && error.status === 403)) {
    return <NoticeBanner tone="warn" title="Không đủ quyền truy cập">Bạn không còn quyền thêm sinh viên vào đợt này.</NoticeBanner>;
  }
  if (review) {
    return <RosterReview client={client} round={round} selection={review} onSaved={onSaved} lastCommand={lastCommand}
      onBack={() => setReview(undefined)} onForbidden={forbid} people={people}
      onChange={(field, person) => setPeople(previous => {
        const next = { ...previous };
        if (person) next[field] = person;
        else delete next[field];
        return next;
      })} />;
  }
  const eligible = data?.meta.countsByReason.ELIGIBLE ?? 0;
  const context = mode === 'ALL_FILTERED' ? `${eligible} sinh viên đủ điều kiện trong toàn bộ kết quả lọc`
    : mode === 'STUDENTS' ? `Đã chọn ${selected.size} sinh viên trên các trang`
      : `Đã chọn ${selected.size} lớp · Chỉ xét sinh viên thỏa bộ lọc`;
  return (
    <div className={styles.stack} ref={anchor} tabIndex={-1}>
      <div className={styles.line}>
        <button type="button" className={secondary} onClick={() => onNavigate(listUrl)}>Về danh sách xét</button>
        {Object.keys(filter).length > 0 &&
          <button type="button" className={styles.textButton} onClick={() => applyFilter({})}>Xóa bộ lọc</button>}
      </div>
      {!closed && <div className={styles.filters}>
        {catalogs.map(([name, kind, label]) => (
          <Catalog key={kind + search} client={client} roundId={roundId} kind={kind} label={label}
            filter={filter} value={filter[name]} onForbidden={forbid} onChange={value => applyFilter({ ...filter, [name]: value })} />
        ))}
        <div className={styles.filter}>
          <label htmlFor="drl-curriculum">Hệ đào tạo</label>
          <select id="drl-curriculum" value={filter.curriculumType ?? ''} onChange={event => {
            const type = event.currentTarget.value;
            applyFilter({ ...filter, curriculumType: type === 'CN' || type === 'KS' ? type : undefined });
          }}>
            <option value="">Tất cả</option><option value="CN">Cử nhân</option><option value="KS">Kỹ sư</option>
          </select>
        </div>
      </div>}
      {closed ? <NoticeBanner tone="warn">Đợt hiện nằm ngoài thời gian cho phép thêm sinh viên.</NoticeBanner>
        : <StatePanel loading={preview.loading} error={error} onRetry={preview.retry} />}
      {data && <>
        {canAdd ? (
          <fieldset className={styles.modes}>
            <legend>Cách chọn</legend>
            {(Object.keys(modes) as Mode[]).map(item => (
              <label key={item}>
                <input type="radio" name="selection" checked={mode === item} onChange={() => {
                  setMode(item);
                  setSelected(new Set());
                  setIssue('');
                }} />{modes[item]}
              </label>
            ))}
          </fieldset>
        ) : <NoticeBanner tone="warn">Hiện bạn chỉ có thể xem danh sách.</NoticeBanner>}
        <div className={styles.line}>
          <strong>{data.page.totalElements} ứng viên</strong>
          <ReasonCounts counts={data.meta.countsByReason} />
        </div>
        {canAdd && <div className={styles.actions}>
          <div aria-live="polite">{context}
            {selected.size > 0 && <button type="button" className={styles.textButton}
              onClick={() => setSelected(new Set())}>Bỏ chọn tất cả</button>}
            {issue && <p role="alert" className={styles.error}>{issue}</p>}
          </div>
          <button type="button" className={primary} onClick={check}>Kiểm tra danh sách</button>
        </div>}
        <StatePanel empty={!data.items.length} emptyTitle={page ? 'Trang này trống' : 'Không tìm thấy ứng viên'}
          emptyAction={page ? <button type="button" className={secondary} onClick={() => changePage(0)}>Về trang đầu</button> : null} />
        {data.items.length > 0 && <div>
          <Candidates rows={data.items} mode={mode} selected={selected} toggle={toggle} canAdd={canAdd} />
          <PaginationBar page={data.page} onPageChange={changePage} />
        </div>}
      </>}
    </div>
  );
}
