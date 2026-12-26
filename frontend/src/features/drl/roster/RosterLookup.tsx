import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import type { DeadlineItem, RoundDetail } from '../api/rounds';
import { StudentDeadline } from './StudentDeadline';
import { kitStyles as kit, PaginationBar, SearchBox, StatePanel } from '../../../shared/ui/kit';
import { useDrlRead } from '../shared/useDrlRead';
import { loadDraftMatches } from './draftMatches';
import { CURRICULA, type ClassRow, type Roster } from './selection';
import styles from './RosterLookup.module.css';

export function useRosterLookup({ client, roundId, roster, choosing, active, initialSearch }: {
  initialSearch?: string;
  client: AuthClient;
  roundId: string;
  roster: Roster;
  choosing: boolean;
  active: boolean;
}) {
  const [query, setQuery] = useState(initialSearch ?? '');
  const [keyword, setKeyword] = useState(initialSearch ?? '');
  const [page, setPage] = useState(0);
  const term = query.trim();
  const search = useCallback((text: string, immediate = false) => {
    setQuery(text);
    setKeyword(immediate ? text.trim() : '');
    setPage(0);
  }, []);
  useEffect(() => {
    if (!active || keyword || term.length < 2) return;
    const timer = window.setTimeout(() => setKeyword(term), 400);
    return () => window.clearTimeout(timer);
  }, [active, term, keyword]);
  const load = useCallback((signal: AbortSignal) =>
    loadDraftMatches(client, roundId, roster, choosing, keyword, page, signal),
  [client, roundId, roster, choosing, keyword, page]);
  const read = useDrlRead(load, active && !!keyword);
  return { ...read, query, search, setPage, total: read.data?.page.totalElements,
    short: !keyword && term.length < 2 };
}

type Lookup = ReturnType<typeof useRosterLookup>;

export function RosterSearchBox({ lookup }: { lookup: Lookup }) {
  const { query, search } = lookup;
  return <form role="search" className={styles.search} onSubmit={event => {
    event.preventDefault();
    search(query, true);
  }} onKeyDown={event => {
    if (event.key === 'Escape' && query && !event.nativeEvent.isComposing) {
      event.preventDefault();
      event.stopPropagation();
      search('');
    }
  }} onPaste={event => {
    const input = event.target;
    const text = event.clipboardData.getData('text').trim();
    if (!(input instanceof HTMLInputElement) || !/^\d+$/.test(text)) return;
    event.preventDefault();
    const next = query.slice(0, input.selectionStart ?? 0) + text + query.slice(input.selectionEnd ?? query.length);
    search(next.slice(0, input.maxLength), true);
  }}>
    <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." maxLength={200}
      autoComplete="off" value={query} onChange={search} />
  </form>;
}

export function RosterResults({ readOnly, client, round, mode, onFindCandidate, lookup, roster, rows, picked, onChoose }: {
  readOnly?: boolean;
  client: AuthClient;
  round: RoundDetail;
  mode: 'view' | 'draft' | 'extend' | 'add';
  onFindCandidate?: () => void;
  lookup: Lookup;
  roster: Roster;
  rows: readonly ClassRow[];
  picked?: ReadonlySet<string>;
  onChoose: (ids: Iterable<string>, select: boolean) => void;
}) {
  const { data, error, retry, setPage } = lookup;
  const [lastSaved, setLastSaved] = useState<DeadlineItem>();
  const list = useRef<HTMLDivElement>(null);
  const matching = useMemo(() => new Set(rows.flatMap(row => row.ids)), [rows]);
  if (lookup.short) return <p className={styles.hint} role="status">Nhập thêm ký tự hoặc nhấn Enter để tìm.</p>;
  if (!data) return <StatePanel loading={!error} error={error} onRetry={retry} />;
  if (!data.items.length) return <><StatePanel empty emptyTitle="Không tìm thấy sinh viên"
    emptyMessage="Kiểm tra lại MSSV hoặc họ tên, hoặc xóa từ khóa để về danh sách." />
    {onFindCandidate && <button type="button" className={kit.btn} onClick={onFindCandidate}>Tìm trong danh sách có thể bổ sung</button>}</>;

  return <div className={styles.list} ref={list} onKeyDown={event => {
    if (event.key === 'Escape') {
      event.stopPropagation();
      lookup.search('');
    }
  }}>
    {data.items.map(item => {
      const id = item.studentId;
      const group = roster.students.get(id)!;
      const selected = picked?.has(id);
      const saved = roster.saved.has(id);
      const locked = mode === 'add' && saved;
      const Row = picked && !locked ? 'label' : 'div';
      const change = mode === 'draft' && picked && roster.saved.size && selected !== saved
        ? (saved ? 'Sẽ gỡ' : 'Thêm mới') : undefined;
      const identity = [item.studentName || 'Chưa có họ tên', item.studentCode].filter(Boolean).join(' · ');
      const combined = group.classType === 'COMBINED';
      const meta = [
        group.evaluationClassName, combined && 'Lớp ghép',
        combined && item.trainingClassName !== group.evaluationClassName && item.trainingClassName,
        group.facultyName, group.cohortCode && 'Khóa ' + group.cohortCode, CURRICULA[group.curriculumType],
      ].filter(Boolean);
      return <Row key={id} className={styles.student}>
        {picked && !locked && <input type="checkbox" checked={selected} aria-label={'Chọn ' + identity}
          onChange={event => onChoose([id], event.target.checked)} />}
        <span className={styles.details}><strong>{identity}</strong><small>{meta.join(' · ')}</small></span>
        {locked && <span>Đã có trong đợt</span>}
        {round.status === 'OPEN' && 'ballotId' in item && !locked && (item.confirmed
          ? <span className={styles.added}>Đã xác nhận</span>
          : !readOnly && !picked && <span className={styles.limit}><StudentDeadline client={client} classStartAt={round.schedule?.classStartAt} student={item} roundId={round.roundId}
              single={data.page.totalElements === 1} initial={lastSaved?.ballotId === item.ballotId ? lastSaved : undefined}
              onSaved={setLastSaved} /></span>)}
        {!locked && !matching.has(id) && <span className={styles.outside}>Ngoài bộ lọc</span>}
        {change && <span className={saved ? styles.removed : styles.added}>{change}</span>}
      </Row>;
    })}
    {data.page.totalPages > 1 && <PaginationBar page={data.page} onPageChange={page => {
      list.current?.scrollIntoView({ block: 'start' });
      setPage(page);
    }} />}
  </div>;
}
