import { useCallback, useEffect, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { DataTable, NoticeBanner, PaginationBar, SearchBox, StatePanel } from '../../../shared/ui/kit';
import { getAssignments } from '../api/assignments';
import { listRoster, type RosterBallot, type RosterReceipt } from '../api/roster';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { formatCount, normalizeFacultyName } from '../shared/format';
import { displayVietnamTime } from '../shared/roundTime';
import { useDrlRead } from '../shared/useDrlRead';
import { ReasonCounts } from './RosterSummary';
import common from './Roster.module.css';
import styles from './SavedRoster.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
  page: number;
  onPage: (page: number) => void;
  receipt?: RosterReceipt;
  onAssignments: () => void;
  onForbidden: () => void;
}

interface Filters {
  keyword?: string;
  facultyId?: string;
  evaluationClassId?: string;
}

function SavedTable({ items }: { items: RosterBallot[] }) {
  return (
    <DataTable ariaLabel="Sinh viên trong danh sách xét">
      <thead><tr>
        <th scope="col">Sinh viên</th><th scope="col">Mã sinh viên</th>
        <th scope="col">Lớp đánh giá</th><th scope="col">Khoa quản lý</th>
      </tr></thead>
      <tbody>
        {items.map(row => (
          <tr key={row.ballotId}>
            <td data-label="Sinh viên"><strong>{row.studentName || `Sinh viên ${row.studentId}`}</strong></td>
            <td data-label="Mã sinh viên"><span translate="no">{row.studentCode || '—'}</span></td>
            <td data-label="Lớp đánh giá">{row.evaluationClassName || 'Chưa có tên lớp'}</td>
            <td data-label="Khoa quản lý">{row.facultyName || row.facultyId ? normalizeFacultyName(row.facultyName, row.facultyId) : 'Chưa có tên Khoa'}</td>
          </tr>
        ))}
      </tbody>
    </DataTable>
  );
}

export function SavedRoster({ client, roundId, page, onPage, receipt, onAssignments, onForbidden }: Props) {
  const [filter, setFilter] = useState<Filters>({});
  const [search, setSearch] = useState('');
  const [expanded, setExpanded] = useState(false);
  const { facultyId, evaluationClassId, keyword } = filter;
  const filtered = !!(facultyId || evaluationClassId || keyword);
  const roster = useDrlRead(useCallback((signal: AbortSignal) =>
    listRoster(client, roundId, page, signal, filter), [client, roundId, page, filter]));
  const scopes = useDrlRead(useCallback((signal: AbortSignal) =>
    getAssignments(client, roundId, signal), [client, roundId]), expanded || !!facultyId || !!evaluationClassId);
  const forbidden = [roster.error, scopes.error].some(error => error instanceof ApiError && error.status === 403);
  useEffect(() => {
    if (forbidden) onForbidden();
  }, [forbidden, onForbidden]);
  if (forbidden) return null;

  const data = roster.data;
  const faculties = scopes.data?.data.facultyScopes ?? [];
  const faculty = faculties.find(row => row.facultyId === facultyId);
  const classes = (scopes.data?.data.classScopes ?? []).filter(row =>
    !facultyId || row.facultyRoundId === faculty?.facultyRoundId);
  const group = classes.find(row => row.evaluationClassId === evaluationClassId);

  function apply(next: Filters) {
    setFilter(next);
    if (page !== 0) onPage(0);
  }

  function clear() {
    setSearch('');
    apply({});
  }

  return (
    <section className={styles.saved} aria-label="Danh sách đã thêm vào đợt">
      {receipt && (
        <NoticeBanner tone={roster.error ? 'warn' : 'ok'}
          title={`Đã thêm ${receipt.addedCount} sinh viên · Bỏ qua ${receipt.skippedCount}`}
          action={<button type="button" className={primary} onClick={onAssignments}>
            Tiếp tục phân công <Icon name="arrow" size={16} />
          </button>}>
          <time dateTime={receipt.committedAt}>{displayVietnamTime(receipt.committedAt)} · Giờ Việt Nam</time>
          <ReasonCounts counts={receipt.skippedByReason} />
          {roster.error && <p>Đã ghi nhận kết quả. Hãy tải lại danh sách.</p>}
        </NoticeBanner>
      )}
      <form className={styles.tools} role="search" onSubmit={event => {
        event.preventDefault();
        apply({ ...filter, keyword: search.trim() || undefined });
      }}>
        <SearchBox className={styles.search} label="Tìm sinh viên đã thêm" value={search}
          placeholder="Mã sinh viên, họ tên hoặc lớp" maxLength={200} autoComplete="off"
          onChange={value => {
            setSearch(value);
            if (!value && keyword) apply({ ...filter, keyword: undefined });
          }} />
        <button type="submit" className={secondary}>Tìm</button>
        <button type="button" className={secondary} aria-expanded={expanded}
          onClick={() => setExpanded(!expanded)}>Bộ lọc <Icon name="chevron-down" size={15} /></button>
        {filtered && <button type="button" className={common.textButton} onClick={clear}>Xóa bộ lọc</button>}
      </form>
      {expanded && <>
        <StatePanel loading={scopes.loading} error={scopes.error} onRetry={scopes.retry} />
        {scopes.data && <div className={styles.scopes}>
          <label>Khoa quản lý
            <select value={facultyId ?? ''} onChange={event =>
              apply({ keyword, facultyId: event.currentTarget.value || undefined })}>
              <option value="">Tất cả Khoa</option>
              {faculties.map(row => <option value={row.facultyId} key={row.facultyRoundId}>
                {normalizeFacultyName(row.name, row.facultyId)}
              </option>)}
            </select>
          </label>
          <label>Lớp đánh giá
            <select value={evaluationClassId ?? ''} onChange={event =>
              apply({ ...filter, evaluationClassId: event.currentTarget.value || undefined })}>
              <option value="">Tất cả lớp</option>
              {classes.map(row => <option value={row.evaluationClassId} key={row.classRoundId}>
                {row.name || `Lớp ${row.evaluationClassId}`} · {row.ballotCount} SV
              </option>)}
            </select>
          </label>
        </div>}
      </>}
      {data && <div className={styles.count} role="status">
        <strong>{formatCount(data.page.totalElements)} sinh viên</strong>
        {filtered ? ' khớp bộ lọc' : ' trong đợt'}
        {keyword && <> · “{keyword}”</>}
        {!expanded && faculty && <> · {normalizeFacultyName(faculty.name, faculty.facultyId)}</>}
        {!expanded && group && <> · {group.name || `Lớp ${group.evaluationClassId}`}</>}
      </div>}
      <StatePanel loading={roster.loading} error={roster.error} onRetry={roster.retry}
        empty={data?.items.length === 0}
        emptyTitle={page ? 'Trang này chưa có sinh viên' : filtered
          ? 'Không có sinh viên khớp bộ lọc' : 'Chưa có sinh viên trong danh sách xét'}
        emptyAction={page
          ? <button type="button" className={secondary} onClick={() => onPage(0)}>Về trang đầu</button>
          : filtered
            ? <button type="button" className={secondary} onClick={clear}>Xóa bộ lọc</button>
            : null} />
      {data && data.items.length > 0 && <div>
        <SavedTable items={data.items} />
        <PaginationBar page={data.page} onPageChange={onPage} />
      </div>}
    </section>
  );
}
