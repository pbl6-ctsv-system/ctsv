import { PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import type { RoundItem, RoundPage } from '../api/rounds';
import { formatVnDateTime } from '../shared/roundTime';
import type { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import type { RoundLinkProps } from './RoundListView';
import { semesterLabel } from '../shared/semester';
import styles from './RoundListView.module.css';

function HistoryScope({ totals }: { totals: RoundItem['totals'] }) {
  return totals ? <>
    <strong>{totals.studentCount.toLocaleString('vi-VN')} SV</strong>
    <small>{totals.classCount} lớp · {totals.facultyCount} Khoa</small>
  </> : '—';
}

type Props = Pick<RoundLinkProps, 'buildRoundUrl' | 'follow'> & {
  history: ReturnType<typeof useDrlRead<RoundPage>>;
  change: (key: 'academicYear' | 'semesterHalf' | 'size' | 'page' | 'clear', value?: string) => void;
  academicYear?: number;
  semesterHalf?: number;
  semesterId?: string;
  filtered: boolean;
  page: number;
};

function groupByYear(rows: RoundItem[]) {
  const groups = new Map<string, RoundItem[]>();
  for (const row of rows) {
    const match = /^(\d\d)[12]0$/.exec(row.semesterCode ?? '');
    const year = match && 2000 + Number(match[1]);
    const name = year ? 'Năm học ' + year + '–' + (year + 1) : 'Chưa xác định năm học';
    if (!groups.has(name)) groups.set(name, []);
    groups.get(name)!.push(row);
  }
  return [...groups];
}

export function RoundHistory({ history, buildRoundUrl, follow, change, academicYear, semesterHalf, semesterId, filtered, page }: Props) {
  const { data, error, loading, retry } = history;
  const years = data?.meta.academicYears ?? [];
  const scope = data?.items.some(row => row.scope || row.totals);
  return <section className={styles.block} aria-labelledby="round-history">
    <div className={drl.pageHeader}>
      <h2 id="round-history">Lịch sử đánh giá</h2>
      <div className={styles.filters}>
        {semesterId && <span>Học kỳ từ liên kết</span>}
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
        {filtered && <button type="button" className={kit.btn} onClick={() => change('clear')}>
          <Icon name="refresh" size={14} />Xóa lọc
        </button>}
      </div>
    </div>
    {!data?.items.length ? <StatePanel loading={loading} error={error} onRetry={retry} empty={Boolean(data)}
      emptyTitle={page ? 'Trang này không còn đợt đánh giá' : 'Không có đợt phù hợp'}
      emptyAction={page ? <button type="button" className={kit.btn} onClick={() => change('page')}>Về trang đầu</button> : undefined} /> : <>
      <div className={drl.tableFrame + ' ' + styles.grid}>
        <table aria-label="Lịch sử đánh giá">
          <thead><tr>
            <th scope="col" className={styles.name}>Đợt đánh giá</th><th scope="col">Học kỳ</th>
            <th scope="col">Biểu mẫu</th>{scope && <th scope="col">Phạm vi xét</th>}<th scope="col">Ngày công bố</th>
          </tr></thead>
          {groupByYear(data.items).map(([year, rows]) => <tbody key={year}>
            {!academicYear && <tr className={styles.group}><th scope="rowgroup" colSpan={scope ? 5 : 4}>{year}</th></tr>}
            {rows.map(row => <tr key={row.roundId}>
              <td className={styles.name}><a id={'drl-round-' + row.roundId} href={buildRoundUrl(row.roundId)} onClick={follow}>{row.title}</a></td>
              <td>{/^\d{2}[12]0$/.test(row.semesterCode ?? '') ? (row.semesterCode?.[2] === '1' ? 'I' : 'II') : semesterLabel(row)}</td>
              <td title={row.formTitle}>{row.formCode} v{row.formVersion}</td>
              {scope && <td><HistoryScope totals={row.scope ?? row.totals}/></td>}
              <td>{row.publishedAt ? <time dateTime={row.publishedAt}>{formatVnDateTime(row.publishedAt).slice(0, 10)}</time> : '—'}</td>
            </tr>)}
          </tbody>)}
        </table>
      </div>
      {data.page.totalElements > 10 && <PaginationBar page={data.page} pageSizeOptions={[10, 20, 50]}
        onPageChange={n => change('page', String(n))} onPageSizeChange={n => change('size', String(n))} />}
    </>}
  </section>;
}
