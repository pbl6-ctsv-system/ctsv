import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { DataTable, ModalDialog, NoticeBanner, PaginationBar, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import {
  getRosterOverview, type RosterClass, listRosterCandidates, listRosterFilters, type FilterKind, type RosterCandidate,
  type RosterFilter, type RosterOption, type RosterReceipt, type RosterSelection,
} from '../api/roster';
import { isRoundId, type RoundDetail } from '../api/rounds';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { normalizeFacultyName } from '../shared/format';
import { useDrlRead } from '../shared/useDrlRead';
import { RosterReview, type RosterCommand } from './RosterReview';
import { reasonLabels, ReasonCounts } from './RosterSummary';
import { ClassRoster, className, format, initialClassFilters } from './ClassRoster';
import { SavedRoster } from './SavedRoster';
import { rosterRequest, type Intent } from './selection';
import ui from './ClassRoster.module.css';
import styles from './Roster.module.css';

interface Props {
  client: AuthClient;
  round: RoundDetail;
  listUrl: string;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
  onSaved: (receipt: RosterReceipt) => void;
}

const catalogs = [
  ['facultyId', 'FACULTY', 'Khoa quản lý'],
  ['evaluationClassId', 'EVALUATION_CLASS', 'Lớp đánh giá'],
  ['cohortId', 'COHORT', 'Khóa tuyển sinh'],
] as const;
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

function Candidates({ rows, selected, toggle, canAdd }: {
  rows: RosterCandidate[]; selected: Set<string>; toggle: (id: string) => void; canAdd: boolean;
}) {
  return (
    <>
      <DataTable ariaLabel="Ứng viên xét điểm rèn luyện">
        <thead><tr>
          <th scope="col">Sinh viên</th><th scope="col">Lớp đào tạo</th>
          <th scope="col">Lớp đánh giá</th><th scope="col">Khoa quản lý</th>
          <th scope="col">Hệ đào tạo</th><th scope="col">Kết quả xét</th>
        </tr></thead>
        <tbody>
          {rows.map(row => {
            const eligible = row.reason === 'ELIGIBLE';
            const chosen = selected.has(row.studentId);
            const name = row.studentName || `Sinh viên ${row.studentId}`;
            const selectable = canAdd && eligible;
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
                <td data-label="Khoa quản lý">{row.facultyName || row.facultyId ? normalizeFacultyName(row.facultyName, row.facultyId) : '—'}</td>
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

function ClassStudents({ client, roundId, row, selected, canAdd, onForbidden, onClose, toggle }: {
  client: AuthClient; roundId: string; row: RosterClass; selected: Set<string>; canAdd: boolean;
  onForbidden: () => void; onClose: () => void; toggle: (id: string) => void;
}) {
  const [page, setPage] = useState(0);
  const [onlyPicked, setOnlyPicked] = useState(true);
  const { evaluationClassId } = row;
  const { data, loading, error, retry } = useDrlRead(useCallback((signal: AbortSignal) =>
    listRosterCandidates(client, roundId, { evaluationClassId }, page, signal),
    [client, roundId, evaluationClassId, page]));
  useEffect(() => {
    if (error instanceof ApiError && error.status === 403) onForbidden();
  }, [error, onForbidden]);
  const items = data?.items.filter(item => !onlyPicked || selected.has(item.studentId));
  const count = row.eligibleStudentIds.filter(id => selected.has(id)).length;
  return <ModalDialog size="lg" title={className(row) + ' · ' + count + ' SV đang chọn'} onClose={onClose}
    footer={<button type="button" className={primary} onClick={onClose}>Xong</button>}>
    <div className={styles.stack}>
      <div className={ui.tabs}>
        <button type="button" aria-pressed={onlyPicked} onClick={() => setOnlyPicked(true)}>Đang chọn</button>
        <button type="button" aria-pressed={!onlyPicked} onClick={() => setOnlyPicked(false)}>Cả lớp</button>
      </div>
      <StatePanel loading={loading} error={error} onRetry={retry} empty={items?.length === 0}
        emptyTitle="Không có sinh viên phù hợp trên trang này" />
      {data && items && items.length > 0 && <Candidates rows={items} selected={selected} toggle={toggle}
        canAdd={canAdd && data.allowedActions.includes('create')} />}
      {data && data.page.totalPages > 1 && <>
        <p>Phân trang theo toàn bộ sinh viên trong lớp.</p>
        <PaginationBar page={data.page} onPageChange={setPage} />
      </>}
    </div>
  </ModalDialog>;
}

type View = 'browse' | 'picked' | 'saved';
interface Basket {
  ids: Set<string>;
  intent: Intent;
  filter: RosterFilter;
  rows: RosterClass[];
}
const empty: Basket = { ids: new Set(), intent: 'students', filter: {}, rows: [] };

export function RosterPicker({ client, round, listUrl, currentUrl, onNavigate, onSaved }: Props) {
  const { roundId } = round;
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const rawPage = Number(params.get('candidatePage'));
  const page = Number.isInteger(rawPage) && rawPage > 0 && rawPage <= 2147483647 ? rawPage : 0;
  params.delete('candidatePage');
  const search = params.toString();
  const filter = useMemo(() => readFilter(search), [search]);
  const [view, setView] = useState<View>('browse');
  const [inspected, setInspected] = useState<string>();
  const [classFilters, setClassFilters] = useState(initialClassFilters);
  const [pickedFilters, setPickedFilters] = useState(initialClassFilters);
  const [students, setStudents] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState('');
  const [savedPage, setSavedPage] = useState(0);
  const [basket, setBasket] = useState(empty);
  const [undo, setUndo] = useState<{ basket: Basket; people?: Record<string, RosterOption> }>();
  const [dialog, setDialog] = useState<'all' | 'clear'>();
  const [review, setReview] = useState<RosterSelection>();
  const [people, setPeople] = useState<Record<string, RosterOption>>({});
  const lastCommand = useRef<RosterCommand | null>(null);
  const [issue, setIssue] = useState('');
  const [denied, setDenied] = useState(false);
  const forbid = useCallback(() => setDenied(true), []);
  const [target, setTarget] = useState<{ href: string; replace?: boolean }>();
  const selected = basket.ids;
  const dirty = selected.size > 0 || Object.keys(people).length > 0;
  useDirtyGuard(dirty && !denied && !review && !target);
  useLayoutEffect(() => {
    if (target) {
      onNavigate(target.href, target.replace);
      setTarget(undefined);
    }
  }, [target, onNavigate]);
  useLayoutEffect(() => { setReview(undefined); setDialog(undefined); setInspected(undefined); }, [currentUrl]);
  const pending = view === 'picked';
  const individual = students && view === 'browse';
  const enabled = !review && !denied && view !== 'saved';
  const cohortId = pending ? undefined : filter.cohortId;
  const curriculumType = pending ? undefined : filter.curriculumType;
  const summary = useDrlRead(useCallback((signal: AbortSignal) =>
    getRosterOverview(client, roundId, {cohortId, curriculumType}, signal),
    [client, roundId, cohortId, curriculumType]), enabled);
  const preview = useDrlRead(useCallback((signal: AbortSignal) =>
    listRosterCandidates(client, roundId, filter, page, signal, keyword),
    [client, roundId, filter, page, keyword]), enabled && individual);
  const data = preview.data;
  const overview = summary.data;
  const rows = overview?.classes ?? [];
  const canAdd = !!overview?.allowedActions.includes('create') && (!individual || !!data?.allowedActions.includes('create'));
  const error = summary.error ?? preview.error;
  const closed = error instanceof ApiError && ['DRL_ROSTER_WINDOW_CLOSED', 'DRL_PUBLISHED_ROSTER_LOCKED'].includes(error.code);
  const anchor = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    if (!review) anchor.current?.focus();
  }, [page, review, view]);

  function applyFilter(next: RosterFilter) {
    setClassFilters(previous => ({ ...previous, page: 0 }));
    const query = new URLSearchParams();
    for (const [name, value] of Object.entries(next)) {
      if (value) query.set(name, value);
    }
    setTarget({ href: listUrl + '&chon=1' + (query.size ? '&' + query : ''), replace: true });
  }
  function changePage(n: number) {
    const url = new URL(currentUrl, window.location.origin);
    url.searchParams.delete('candidatePage');
    if (n) url.searchParams.set('candidatePage', String(n));
    setTarget({ href: url.pathname + url.search });
  }
  function modify(ids: string[], remove: boolean, all = false) {
    if (!canAdd) return;
    const next = new Set(selected);
    for (const id of ids) {
      if (remove) next.delete(id);
      else next.add(id);
    }
    setIssue('');
    setUndo({ basket, people: !next.size ? people : undefined });
    const intent = (individual || inspected) && !all ? 'students' : all ? 'all' : 'classes';
    const scope = pending ? {} : filter;
    setBasket({ ids: next, intent, filter: scope, rows });
    if (!next.size) setPeople({});
  }
  function check() {
    if (!canAdd) return;
    if (!selected.size) return setIssue('Chọn ít nhất một sinh viên.');
    const selection = rosterRequest(selected, basket.rows, basket.filter, basket.intent) ??
      (!cohortId && !curriculumType && basket.intent !== 'students'
        ? rosterRequest(selected, rows, {}, 'classes') : undefined);
    if (!selection) {
      setIssue(pending ? 'Lựa chọn riêng lẻ vượt 10.000 sinh viên. Hãy chọn trọn lớp hoặc giảm phạm vi.'
        : 'Đã chọn trên 10.000 SV. Mở “Xem đã chọn” để kiểm tra trọn lớp hoặc giảm phạm vi.');
      return;
    }
    setReview(selection);
  }

  if (denied || [summary.error, preview.error].some(e => e instanceof ApiError && e.status === 403)) {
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
  const counts = overview?.countsByReason ?? {};
  const scope = rows.filter(row => (!filter.facultyId || row.facultyId === filter.facultyId) &&
    (!filter.evaluationClassId || row.evaluationClassId === filter.evaluationClassId));
  const matching = scope.flatMap(row => row.eligibleStudentIds);
  const detail = rows.find(row => row.evaluationClassId === inspected);
  const selectedGroups = (pending ? rows : basket.rows).filter(row => row.eligibleStudentIds.some(id => selected.has(id)));
  const visibleCount = selectedGroups.reduce((count, row) =>
    count + row.eligibleStudentIds.filter(id => selected.has(id)).length, 0);
  const selectedSummary = visibleCount === selected.size && selected.size > 0
    ? new Set(selectedGroups.map(row => row.facultyId)).size + ' Khoa · ' + selectedGroups.length + ' lớp · ' : '';
  const cohort = <Catalog key={'COHORT' + search} client={client} roundId={roundId} kind="COHORT"
    label="Khóa tuyển sinh" filter={filter} value={filter.cohortId} onForbidden={forbid}
    onChange={value => applyFilter({ ...filter, cohortId: value })} />;
  const program = <label>Hệ đào tạo
    <select aria-label="Hệ đào tạo" value={filter.curriculumType ?? ''} onChange={event => {
      const type = event.currentTarget.value;
      applyFilter({ ...filter, curriculumType: type === 'CN' || type === 'KS' ? type : undefined });
    }}>
      <option value="">Tất cả hệ</option><option value="CN">Cử nhân</option><option value="KS">Kỹ sư</option>
    </select>
  </label>;
  function dock(outside: number) {
    if (!canAdd) return null;
    return <div className={ui.dock}>
      <div aria-live="polite">
        <div className={styles.line}><strong>Đang chọn {selectedSummary}{format(selected.size)} SV</strong>
          {undo && <button type="button" className={styles.textButton} onClick={() => {
            setBasket(undo.basket);
            if (undo.people) setPeople(undo.people);
            setUndo(undefined);
            setIssue('');
          }}>Hoàn tác</button>}
        </div>
        {outside > 0 && <p className={ui.warn}>{format(outside)} SV đang chọn {individual ? 'ngoài trang này' : 'ngoài bộ lọc'}</p>}
        {issue && <p role="alert" className={styles.error}>{issue}</p>}
      </div>
      <div className={styles.line}>
        {pending && !!selected.size && <button type="button" className={styles.textButton}
          onClick={() => setDialog('clear')}>Bỏ tất cả</button>}
        <button type="button" className={secondary} onClick={() => setView(pending ? 'browse' : 'picked')}>
          {pending ? 'Chọn tiếp' : 'Xem đã chọn'}</button>
        <button type="button" className={primary} onClick={check}>Kiểm tra danh sách</button>
      </div>
    </div>;
  }
  return (
    <div className={styles.stack} ref={anchor} tabIndex={-1}>
      <div className={ui.switches}>
        <div className={ui.tabs}>
          <button type="button" aria-pressed={view === 'browse'} onClick={() => setView('browse')}>Chọn mới</button>
          <button type="button" aria-pressed={pending} onClick={() => setView('picked')}>Đang chọn ({format(selected.size)})</button>
          <button type="button" aria-pressed={view === 'saved'} onClick={() => setView('saved')}>Đã thêm</button>
        </div>
        {view === 'browse' && !closed && <div className={ui.tabs}>
          <label><input type="radio" name="display" checked={!students} onChange={() => setStudents(false)} />Theo lớp</label>
          <label><input type="radio" name="display" checked={students} onChange={() => setStudents(true)} />Từng sinh viên</label>
        </div>}
      </div>
      {view === 'saved' ? <SavedRoster client={client} roundId={roundId} page={savedPage} onPage={setSavedPage}
        onAssignments={() => onNavigate(listUrl.replace('view=danh-sach-xet','view=phan-cong'))} onForbidden={forbid} />
      : closed ? <NoticeBanner tone="warn">Đợt hiện nằm ngoài thời gian cho phép thêm sinh viên.</NoticeBanner> : <>
        {view === 'browse' && (Object.keys(filter).length > 0 || individual && (query || keyword)) &&
          <button type="button" className={styles.textButton} onClick={() => {
            setQuery(''); setKeyword(''); setClassFilters(initialClassFilters); applyFilter({});
          }}>Xóa bộ lọc</button>}
        {individual && <div className={ui.tools}>
          <form className={styles.searchForm} onSubmit={e => { e.preventDefault(); setKeyword(query.trim()); changePage(0); }}>
            <label>Tìm sinh viên<input type="search" placeholder="MSSV hoặc họ tên" maxLength={200}
              value={query} onChange={e => { setQuery(e.target.value); if (!e.target.value) setKeyword(''); }} /></label>
            <button type="submit" className={secondary}>Tìm</button>
          </form>
          {catalogs.slice(0, 2).map(([name, kind, label]) =>
            <Catalog key={kind + search} client={client} roundId={roundId} kind={kind} label={label}
              filter={filter} value={filter[name]} onForbidden={forbid} onChange={value =>
                applyFilter(name === 'facultyId' ? { ...filter, facultyId: value, evaluationClassId: undefined } : { ...filter, [name]: value })} />)}
          {cohort}{program}
        </div>}
        <StatePanel loading={summary.loading || preview.loading} error={error}
          onRetry={() => { summary.retry(); preview.retry(); }} />
        {overview && (!individual || data) && !canAdd && <NoticeBanner tone="warn">Hiện bạn chỉ có thể xem danh sách.</NoticeBanner>}
        {overview && !individual && <>
          {!pending && <details><summary>Thống kê theo lý do · {format(Object.values(counts).reduce((a,b) => a+b,0))} SV toàn trường
            {cohortId || curriculumType ? ' theo khóa và hệ đang lọc' : ''}</summary><ReasonCounts counts={counts} /></details>}
          <ClassRoster key={view} rows={rows} selected={selected} pending={pending} canAdd={canAdd}
            filters={pending ? pickedFilters : classFilters} onFilter={pending ? setPickedFilters : setClassFilters}
            tools={pending ? null : <>{cohort}{program}</>} faculty={filter.facultyId} classId={filter.evaluationClassId}
            onChange={modify} onOutside={dock}
            onFaculty={facultyId => applyFilter({ ...filter, facultyId, evaluationClassId: undefined })}
            onInspect={evaluationClassId => {
              if (pending) {
                setInspected(evaluationClassId);
                return;
              }
              setStudents(true); setView('browse'); setKeyword(''); setQuery('');
              applyFilter({...filter, evaluationClassId});
            }} />
          {pending && detail && <ClassStudents client={client} roundId={roundId} row={detail}
            selected={selected} canAdd={canAdd} onClose={() => setInspected(undefined)} onForbidden={forbid}
            toggle={id => modify([id], selected.has(id))} />}
        </>}
        {data && overview && <>
          <div className={styles.line}>
            <strong>{data.page.totalElements} ứng viên</strong><ReasonCounts counts={data.meta.countsByReason} />
          </div>
          {canAdd && <div className={ui.bulk}>
            <button type="button" className={styles.textButton} onClick={() =>
              modify(data.items.filter(row => row.reason === 'ELIGIBLE').map(row => row.studentId), false)}>
              Chọn trang này</button>
            {!keyword && !!matching.length && <button type="button" className={styles.textButton}
              onClick={() => setDialog('all')}>Chọn toàn bộ kết quả lọc</button>}
          </div>}
          <StatePanel empty={!data.items.length} emptyTitle={page ? 'Trang này trống' : 'Không tìm thấy ứng viên'}
            emptyAction={page ? <button type="button" className={secondary} onClick={() => changePage(0)}>Về trang đầu</button> : null} />
          {data.items.length > 0 && <div>
            <Candidates rows={data.items} selected={selected} toggle={id => modify([id], selected.has(id))} canAdd={canAdd} />
            <PaginationBar page={data.page} onPageChange={changePage} />
          </div>}
          {dock(selected.size - data.items.filter(row => selected.has(row.studentId)).length)}
        </>}
        {dialog && canAdd && <ModalDialog title={dialog === 'clear' ? 'Bỏ toàn bộ lựa chọn?' : 'Chọn toàn bộ kết quả lọc?'}
          onClose={() => setDialog(undefined)} footer={<>
            <button type="button" className={secondary} onClick={() => setDialog(undefined)}>Quay lại</button>
            <button type="button" className={primary} onClick={() => {
              if (dialog === 'clear') modify([...selected], true);
              else modify(matching, false, true);
              setDialog(undefined);
            }}>{dialog === 'clear' ? 'Bỏ chọn' : 'Xác nhận chọn'}</button></>}>
          {dialog === 'clear' ? <p>Bỏ chọn {format(selected.size)} SV trên tất cả các trang. Giữ nguyên danh sách đã thêm.</p>
            : <p>Chọn {format(matching.length)} SV đủ điều kiện trên tất cả các trang.
              Tổng sau khi chọn là {format(new Set([...selected,...matching]).size)} SV.</p>}
        </ModalDialog>}
      </>}
    </div>
  );
}
