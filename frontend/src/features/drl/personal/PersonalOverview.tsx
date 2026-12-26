import { SemesterFilters } from '../shared/SemesterFilters';
import { useRefreshOnReturn } from '../shared/useRefreshOnReturn';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent, type RefObject } from 'react';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import type { AuthClient } from '../../../shared/types/api';
import { listPersonal, type Lifecycle, type PersonalItem } from '../api/personal';
import { Paging } from '../shared/Paging';
import { scoreText } from '../shared/display';
import { mainSemester, semesterLabel } from '../shared/semester';
import { collectPages } from '../shared/collectPages';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import { formatShortVnDateTime as date } from '../shared/format';
import { BallotStatus, PersonalResult } from './PersonalResult';
import drl from '../shared/DrlChrome.module.css';
import styles from '../scoring/Ballot.module.css';

type Props = {
  client: AuthClient; historyOnly: boolean; lifecycle: Lifecycle; page: number; size: number;
  onNavigate: (href: string) => void; scroll: RefObject<number>;
  year: string; half: string; setYear: (year: string) => void; setHalf: (half: string) => void;
};

export function pageUrl(lifecycle: Lifecycle, page: number, size: number, id?: string) {
  const params = new URLSearchParams({roundLifecycle:lifecycle});
  if (page) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  if (id) params.set('ballotId', id);
  return '/ca-nhan/drl?' + params;
}

function useCatalog(client: AuthClient, life: Lifecycle, enabled: boolean, refresh: number) {
  const load = useCallback((signal: AbortSignal) =>
    collectPages(page => listPersonal(client, life, page, 100, signal), { signal, key: row => row.ballotId }), [client, life]);
  return useDrlRead(load, enabled, refresh);
}

const yearOf = (row: PersonalItem) => mainSemester(row.semesterCode)?.years;
const actionable = (row: PersonalItem) => row.allowedActions.some(a => a === 'submit' || a === 'update');

function CurrentBallot({item, href, open}: {item: PersonalItem; href: string; open: (e: MouseEvent<HTMLAnchorElement>) => void}) {
  const draft = item.draftState === 'SAVED' && actionable(item);
  const label = !actionable(item) ? 'Xem phiếu' : draft ? 'Tiếp tục đánh giá' : 'Tự đánh giá';
  return <article className={styles.card}>
    <div className={styles.stack}>
      <div className={styles.line}><h3>{item.roundName}</h3><BallotStatus item={item}/></div>
      <span className={styles.context}>{semesterLabel({...item, semesterCode:item.semesterCode ?? null})}</span>
      {!item.selfConfirmed && !item.classLockedAt && <div className={styles.line}>
        {item.draftState === 'HIDDEN' && <span>Bắt đầu {date(item.selfStartAt)}</span>}
        <span>{item.extendedDeadline ? 'Hạn bổ sung' : 'Hạn xác nhận'} {date(item.effectiveSelfDeadline)}</span>
      </div>}
      <PersonalResult item={item} compact/>
      {item.selfConfirmedAt && <span className={styles.context}>Đã xác nhận lúc {date(item.selfConfirmedAt)}</span>}
      {draft && <span>Bạn đã lưu nháp và chưa xác nhận tự đánh giá.</span>}
    </div>
    <a className={kit.btn+' '+kit.btnPrimary} href={href} onClick={open}>{label} <Icon name="arrow" size={16}/></a>
  </article>;
}

export function PersonalOverview({client,historyOnly,lifecycle,page,size,onNavigate,scroll,year,half,setYear,setHalf}: Props) {
  const root = useRef<HTMLElement>(null);
  const [refresh, setRefresh] = useState(0);
  const current = useCatalog(client,'ACTIVE',!historyOnly,refresh);
  const history = useCatalog(client,'HISTORY',true,refresh);
  useDocumentTitle('Điểm rèn luyện');
  useEffect(() => {
    if (document.activeElement === document.body) root.current?.querySelector('h1')?.focus();
  }, []);
  useRefreshOnReturn(() => {
    scroll.current = root.current?.scrollTop ?? 0;
    setRefresh(value => value + 1);
  });
  const loading = current.loading || history.loading;
  useLayoutEffect(() => {
    if (!loading && root.current && scroll.current) {
      root.current.scrollTop = scroll.current;
      scroll.current = 0;
    }
  }, [loading,scroll]);
  const active = [...(current.data ?? [])].sort((a,b) => Number(actionable(b))-Number(actionable(a)));
  const past = history.data ?? [];
  const years = [...new Set(past.map(yearOf).filter(Boolean))].sort().reverse();
  const filtered = past.filter(row => (!year || yearOf(row) === year) && (!half || mainSemester(row.semesterCode)?.half === half))
    .sort((a,b) => (yearOf(b) ?? '').localeCompare(yearOf(a) ?? ''));
  const index = (life: Lifecycle) => lifecycle === life ? page : 0;
  const visible = (rows: PersonalItem[], life: Lifecycle) => rows.slice(index(life)*size,(index(life)+1)*size);
  const rows = visible(filtered,'HISTORY');
  function open(event: MouseEvent<HTMLAnchorElement>) {
    if (!isPlainClick(event)) return;
    event.preventDefault();
    scroll.current = root.current?.scrollTop ?? 0;
    onNavigate(event.currentTarget.getAttribute('href')!);
  }
  function paging(life: Lifecycle, total: number) {
    const pages = Math.ceil(total / size);
    return <>
      {index(life)>0 && index(life)>=pages && <h3>Trang này không còn phiếu</h3>}
      <Paging page={index(life)} size={size} total={total} pages={pages}
        change={(next,count) => onNavigate(pageUrl(life,next,count))}/>
    </>;
  }
  function feedback(read: typeof history, label: string) {
    if (read.loading) return <StatePanel loading/>;
    if (read.error) return <div role="alert" className={styles.message}>Không tải được {label}. <button
      className={kit.btn} onClick={read.retry}>Thử đọc lại</button></div>;
  }
  return <section className={styles.page} ref={root}>
    <h1 className={drl.pageTitle} tabIndex={-1}>Điểm rèn luyện</h1>
    {historyOnly && <p className={styles.context}>Chỉ xem lịch sử</p>}
    {feedback(current,'đợt hiện hành')}
    {!!active.length && <section className={styles.stack} aria-label="Đợt hiện hành">
      <h2 className={styles.formTitle}>Đợt hiện hành</h2>
      {visible(active,'ACTIVE').map(item => <CurrentBallot item={item} key={item.ballotId}
        href={pageUrl('ACTIVE',index('ACTIVE'),size,item.ballotId)} open={open}/>)}
    </section>}
    {current.data && paging('ACTIVE',active.length)}
    {current.data && !active.length && !!past.length && <p className={styles.context}>Hiện chưa có đợt đánh giá đang mở.</p>}
    {feedback(history,'lịch sử đánh giá')}
    {!!past.length && <section className={styles.stack}>
      <div className={styles.bar}>
        <h2 className={styles.formTitle}>Lịch sử đánh giá</h2>
        <div className={styles.line}>
          <SemesterFilters years={years} year={year} half={half} setYear={setYear} setHalf={setHalf}
          resetPage={() => onNavigate(pageUrl('HISTORY', 0, size))}/>
        </div>
      </div>
      {!filtered.length && <p>Không có đợt phù hợp với bộ lọc.</p>}
      {!!rows.length && <div className={drl.tableFrame}><table className={styles.list} aria-label="Lịch sử đánh giá">
        <thead><tr>{['Đợt đánh giá','Cá nhân','Lớp','Điểm cuối','Xếp loại'].map(label=><th scope="col" key={label}>{label}</th>)}</tr></thead>
        {[...new Set(rows.map(yearOf))].map(y => <tbody key={y ?? 'other'}>
          <tr><th colSpan={5} scope="rowgroup">{y ? 'Năm học '+y : 'Học kỳ khác'}</th></tr>
          {rows.filter(item=>yearOf(item)===y).map(item=><tr key={item.ballotId}>
            <td><a className={drl.tableLink} href={pageUrl('HISTORY',index('HISTORY'),size,item.ballotId)} onClick={open}>{item.roundName}</a></td>
            <td data-label="Cá nhân">{scoreText(item.selfTotal)}</td><td data-label="Lớp">{scoreText(item.classTotal)}</td>
            <td data-label="Điểm cuối"><strong>{scoreText(item.finalScore)}</strong>{item.officeTotal !== null && <small>Đã điều chỉnh</small>}</td>
            <td data-label="Xếp loại">{item.finalRating ?? '—'}</td>
          </tr>)}
        </tbody>)}
      </table></div>}
    </section>}
    {history.data && paging('HISTORY',filtered.length)}
    {(historyOnly || current.data) && history.data && !past.length && !active.length && !page &&
      <StatePanel empty emptyTitle="Chưa có phiếu đánh giá" emptyMessage="Bạn chưa có phiếu đánh giá rèn luyện."/>}
  </section>;
}
