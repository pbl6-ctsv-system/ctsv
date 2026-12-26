import { collectPages } from '../shared/collectPages';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { isId } from '../api/codec';
import { listRounds, type RoundItem } from '../api/rounds';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import { CurrentRound } from './CurrentRound';
import { RoundHistory } from './RoundHistory';
import type { WorkspaceTab } from './RoundsPage';
import drl from '../shared/DrlChrome.module.css';
import styles from './RoundListView.module.css';

interface Props {
  client: AuthClient;
  params: URLSearchParams;
  canManage: boolean;
  canApprove: boolean;
  canReadRound: boolean;
  createPath: string;
  buildRoundUrl: (roundId: string, tab?: WorkspaceTab) => string;
  onNavigate: (path: string, replace?: boolean) => void;
  scrollPosition: { current: number };
}

export type RoundLinkProps = Pick<Props, 'client' | 'canApprove' | 'canManage' | 'canReadRound' | 'buildRoundUrl'> & {
  row: RoundItem;
  follow: (event: MouseEvent<HTMLAnchorElement>) => void;
};

async function currentRounds(client: AuthClient, signal: AbortSignal) {
  const groups = await Promise.all((['OPEN', 'DRAFT'] as const).map(async status => {
    let create = false;
    const rows = await collectPages(async page => {
      const result = await listRounds(client, { status, page, size: 100 }, signal);
      if (page === 0) create = result.allowedActions.includes('create');
      return result;
    }, { signal, key: row => row.roundId });
    return { rows, create };
  }));
  return { items: groups.flatMap(group => group.rows), create: groups.every(group => group.create) };
}

export function RoundListView({ client, params, canManage, canApprove, canReadRound, createPath, buildRoundUrl, onNavigate, scrollPosition }: Props) {
  useDocumentTitle('Đợt đánh giá · Điểm rèn luyện');
  const section = useRef<HTMLElement>(null);
  const [now, setNow] = useState(Date.now);
  const year = params.get('academicYear') ?? '';
  const academicYear = /^20\d{2}$/.test(year) ? Number(year) : undefined;
  const half = Number(params.get('semesterHalf'));
  const semesterHalf = half === 1 || half === 2 ? half : undefined;
  const legacyId = params.get('semesterId');
  const semesterId = !academicYear && !semesterHalf && isId(legacyId) ? legacyId : undefined;
  const requested = Number(params.get('page'));
  const page = Number.isInteger(requested) && requested > 0 && requested <= 2147483647 ? requested : 0;
  const size = [10, 20, 50].find(n => n === Number(params.get('size'))) ?? 10;
  const loadCurrent = useCallback((signal: AbortSignal) => currentRounds(client, signal), [client]);
  const loadHistory = useCallback((signal: AbortSignal) =>
    listRounds(client, { page, size, status: 'PUBLISHED', academicYear, semesterHalf, semesterId }, signal),
  [client, page, size, academicYear, semesterHalf, semesterId]);
  const current = useDrlRead(loadCurrent);
  const history = useDrlRead(loadHistory);
  function reloadList() {
    current.retry();
    history.retry();
  }
  const filtered = Boolean(semesterId || academicYear || semesterHalf);
  const noHistory = history.data?.page.totalElements === 0 && !filtered && !page;
  const empty = current.data?.items.length === 0 && noHistory;

  useEffect(() => {
    const times = current.data?.items.flatMap(row => Object.values(row.schedule ?? {}).map(Date.parse)) ?? [];
    const next = Math.min(...times.filter(time => time > now));
    if (!Number.isFinite(next)) return;
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(2147483647, Math.max(1, next - Date.now())));
    return () => window.clearTimeout(timer);
  }, [current.data, now]);

  useLayoutEffect(() => {
    const scroller = section.current?.parentElement;
    if (scroller && !current.loading && !history.loading) scroller.scrollTop = scrollPosition.current;
  }, [current.loading, history.loading, scrollPosition]);

  function change(key: 'academicYear' | 'semesterHalf' | 'size' | 'page' | 'clear', value = '') {
    const next = new URLSearchParams(params);
    next.delete('status');
    if (key !== 'page') next.delete('page');
    if (key === 'clear') {
      for (const name of ['academicYear', 'semesterHalf', 'semesterId']) next.delete(name);
    } else {
      if (key === 'academicYear' || key === 'semesterHalf') next.delete('semesterId');
      if (!value || (key === 'size' && value === '10') || (key === 'page' && value === '0')) next.delete(key);
      else next.set(key, value);
    }
    const scroller = section.current?.parentElement;
    const heading = section.current?.querySelector('#round-history');
    if (scroller && heading) {
      scrollPosition.current = scroller.scrollTop + Math.min(0, heading.getBoundingClientRect().top - scroller.getBoundingClientRect().top - 16);
    }
    onNavigate('/quan-ly/drl/dot' + (next.size ? '?' + next : ''));
  }

  function follow(event: MouseEvent<HTMLAnchorElement>) {
    if (isPlainClick(event)) {
      event.preventDefault();
      scrollPosition.current = section.current?.parentElement?.scrollTop ?? 0;
      onNavigate(event.currentTarget.pathname + event.currentTarget.search);
    }
  }

  const create = canManage && current.data?.create && (
    <button type="button" className={kit.btn + ' ' + kit.btnPrimary} onClick={() => onNavigate(createPath)}>
      <Icon name="plus" size={18} />Tạo đợt
    </button>
  );
  return <section className={styles.list} ref={section}>
    <header className={drl.pageHeader}>
      <h1 className={drl.pageTitle}>Đợt đánh giá</h1>
      {!empty && create}
    </header>
    {empty ? <StatePanel empty emptyTitle="Chưa có đợt đánh giá nào" emptyAction={create || undefined} /> : <>
      {!current.data ? <StatePanel loading={current.loading} error={current.error} onRetry={current.retry} />
        : current.data.items.length ? <section className={styles.block}>
          <h2>Đợt hiện hành</h2>
          {current.data.items.map(row => <CurrentRound key={row.roundId} {...{ client, row, canManage, canApprove, canReadRound, buildRoundUrl, follow, now, reloadList }} />)}
        </section> : <p className={styles.muted}>Hiện không có đợt đánh giá đang thực hiện.</p>}
      {!noHistory && <RoundHistory {...{ history, buildRoundUrl, follow, change, academicYear, semesterHalf, semesterId, filtered, page }} />}
    </>}
  </section>;
}
