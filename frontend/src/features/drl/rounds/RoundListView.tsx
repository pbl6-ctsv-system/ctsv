import { useCallback, useLayoutEffect, useRef, type MouseEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { isId } from '../api/codec';
import { isRoundStatus, listRounds } from '../api/rounds';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { RoundStatusBadge, roundStatusLabel } from '../shared/roundStatus';
import { formatVnDateTime } from '../shared/roundTime';
import { useDrlRead } from '../shared/useDrlRead';
import { roundShortcut, semesterLabel } from './roundPresentation';
import type { WorkspaceTab } from './RoundsPage';
import drl from '../shared/DrlChrome.module.css';
import styles from './RoundListView.module.css';

const SIZES = [10, 20, 50];
const STATUSES = ['DRAFT', 'OPEN', 'PUBLISHED'] as const;
const COUNT = new Intl.NumberFormat('vi-VN');

export interface RoundListViewProps {
  client: AuthClient;
  params: URLSearchParams;
  canManage: boolean;
  createPath: string;
  buildRoundUrl: (roundId: string, tab?: WorkspaceTab) => string;
  onNavigate: (path: string, replace?: boolean) => void;
  scrollPosition?: { current: number };
  refreshTick?: number;
}

function Period({ start, end }: { start?: string; end?: string }) {
  return <>
    <time dateTime={start}>{formatVnDateTime(start)}</time>
    <time dateTime={end}>{formatVnDateTime(end)}</time>
  </>;
}

export function RoundListView({
  client, params, canManage, createPath, buildRoundUrl, onNavigate, scrollPosition, refreshTick,
}: RoundListViewProps) {
  useDocumentTitle('Đợt đánh giá · Điểm rèn luyện');
  const tableRef = useRef<HTMLDivElement>(null);
  const rawStatus = params.get('status');
  const status = isRoundStatus(rawStatus) ? rawStatus : '';
  const year = params.get('academicYear') ?? '';
  const academicYear = /^20\d{2}$/.test(year) ? Number(year) : undefined;
  const half = Number(params.get('semesterHalf'));
  const semesterHalf = half === 1 || half === 2 ? half : undefined;
  // Keep old links to a specific semester usable until a new filter is applied.
  const legacyId = params.get('semesterId');
  const semesterId = !academicYear && !semesterHalf && isId(legacyId) ? legacyId : undefined;
  const requested = Number(params.get('page'));
  const page = Number.isInteger(requested) && requested > 0 && requested <= 2147483647 ? requested : 0;
  const size = SIZES.find(n => n === Number(params.get('size'))) ?? 10;
  const load = useCallback((signal: AbortSignal) =>
    listRounds(client, { page, size, status, academicYear, semesterHalf, semesterId }, signal),
  [client, page, size, status, academicYear, semesterHalf, semesterId]);
  const { data, loading, error, retry } = useDrlRead(load, true, refreshTick);
  const years = data?.meta.academicYears ?? [];
  const filtered = Boolean(status || semesterId || academicYear || semesterHalf);
  const showDates = data?.items.some(item => item.schedule);
  const showScope = canManage && data?.items.some(item => item.scope);

  useLayoutEffect(() => {
    if (data && tableRef.current && scrollPosition) tableRef.current.scrollTop = scrollPosition.current;
  }, [data, scrollPosition]);

  function change(key: 'academicYear' | 'semesterHalf' | 'status' | 'size' | 'page' | 'clear', value = '') {
    const next = new URLSearchParams(params);
    if (key !== 'page') next.delete('page');
    if (key === 'clear') {
      for (const name of ['status', 'academicYear', 'semesterHalf', 'semesterId']) next.delete(name);
    } else {
      if (key === 'academicYear' || key === 'semesterHalf') next.delete('semesterId');
      if (!value || (key === 'size' && value === '10') || (key === 'page' && value === '0')) next.delete(key);
      else next.set(key, value);
    }
    if (scrollPosition) scrollPosition.current = 0;
    onNavigate('/quan-ly/drl/dot' + (next.size ? '?' + next : ''));
  }

  function follow(event: MouseEvent<HTMLAnchorElement>) {
    if (isPlainClick(event)) {
      event.preventDefault();
      onNavigate(event.currentTarget.pathname + event.currentTarget.search);
    }
  }

  return (
    <section className={styles.list}>
      <header className={drl.pageHeader}>
        <h1 className={drl.pageTitle}>Đợt đánh giá</h1>
        {canManage && data?.allowedActions.includes('create') && (
          <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} onClick={() => onNavigate(createPath)}>
            <Icon name="plus" size={18} />Tạo đợt
          </button>
        )}
      </header>
      <div className={styles.filters}>
        <select name="academicYear" aria-label="Năm học" value={academicYear ?? ''}
          className={academicYear ? drl.selectActive : undefined} onChange={e => change('academicYear', e.target.value)}>
          <option value="">Năm học</option>
          {academicYear && !years.includes(academicYear) && <option value={academicYear}>{academicYear}–{academicYear + 1}</option>}
          {years.map(y => <option key={y} value={y}>{y}–{y + 1}</option>)}
        </select>
        <select name="semesterHalf" aria-label="Học kỳ" value={semesterHalf ?? ''}
          className={semesterHalf ? drl.selectActive : undefined} onChange={e => change('semesterHalf', e.target.value)}>
          <option value="">Học kỳ</option>
          <option value="1">Học kỳ I</option><option value="2">Học kỳ II</option>
        </select>
        <select name="status" aria-label="Trạng thái" value={status}
          className={status ? drl.selectActive : undefined} onChange={e => change('status', e.target.value)}>
          <option value="">Trạng thái</option>
          {STATUSES.map(s => <option key={s} value={s}>{roundStatusLabel(s)}</option>)}
        </select>
        {filtered && <button type="button" className={`${kit.btn} ${styles.reset}`} onClick={() => change('clear')}>
          <Icon name="refresh" size={14} />Xóa lọc
        </button>}
        {data && <span className={styles.total} role="status">{COUNT.format(data.page.totalElements)} đợt</span>}
      </div>
      {!data || !data.items.length ? (
        <StatePanel loading={loading} error={error} onRetry={retry} empty={Boolean(data)}
          emptyTitle={page ? 'Trang này không còn đợt đánh giá' : filtered ? 'Không có đợt phù hợp' : 'Chưa có đợt đánh giá'}
          emptyAction={page ? (
            <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => change('page')}>Về trang đầu</button>
          ) : undefined} />
      ) : <>
        <div className={`${drl.tableFrame} ${styles.grid}`} ref={tableRef}
          onScroll={e => { if (scrollPosition) scrollPosition.current = e.currentTarget.scrollTop; }}>
          <table aria-label="Các đợt đánh giá">
            <thead><tr>
              <th scope="col">Đợt đánh giá</th><th scope="col">Biểu mẫu</th><th scope="col">Trạng thái</th>
              {showScope && <th scope="col">Phạm vi xét</th>}
              {showDates && <><th scope="col">Khung SV</th><th scope="col">Khung lớp</th></>}
              <th scope="col">Thao tác</th>
            </tr></thead>
            <tbody>
              {data.items.map((row, i) => {
                const { schedule, scope } = row;
                const shortcut = roundShortcut(row, canManage);
                const link = buildRoundUrl(row.roundId, shortcut.tab) + (shortcut.check ? '&check=1' : '');
                const divider = i > 0 && row.status === 'PUBLISHED' && data.items[i - 1].status !== 'PUBLISHED';
                return (
                  <tr key={row.roundId} className={divider ? styles.divider : undefined}>
                    <td className={styles.name}>
                      <a id={'drl-round-' + row.roundId} href={buildRoundUrl(row.roundId, 'lich')} onClick={follow}>{row.title}</a>
                      <span>{semesterLabel(row)}</span>
                    </td>
                    <td className={styles.form} title={row.formTitle}>{row.formCode} <span>v{row.formVersion}</span></td>
                    <td className={styles.status}><RoundStatusBadge status={row.status} /></td>
                    {showScope && <td className={styles.scope}>
                      {scope?.studentCount ? <>
                        <strong>{COUNT.format(scope.studentCount)} SV</strong>
                        <span>{scope.classCount} lớp · {scope.facultyCount} Khoa</span>
                      </> : <span>{scope ? 'Chưa chọn' : '—'}</span>}
                    </td>}
                    {showDates && <>
                      <td data-label="Khung SV"><Period start={schedule?.selfStartAt} end={schedule?.commonSelfDeadline} /></td>
                      <td data-label="Khung lớp"><Period start={schedule?.classStartAt} end={schedule?.classDeadline} /></td>
                    </>}
                    <td className={styles.action}>
                      <a href={link} data-ready={shortcut.check} onClick={follow}>{shortcut.label}<Icon name="arrow" size={14} /></a>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {data.page.totalElements > 10 && <PaginationBar page={data.page} pageSizeOptions={SIZES}
          onPageChange={n => change('page', String(n))} onPageSizeChange={n => change('size', String(n))} />}
      </>}
    </section>
  );
}
