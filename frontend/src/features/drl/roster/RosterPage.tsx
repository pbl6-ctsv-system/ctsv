import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SplitWorkspace, StatePanel } from '../../../shared/ui/kit';
import { type RosterReceipt } from '../api/roster';
import { getRound } from '../api/rounds';
import { primary } from '../rounds/RoundEditorFields';
import { RoundNav } from '../rounds/RoundNav';
import { RoundStatusTag } from '../shared/roundStatus';
import { displayVietnamTime } from '../shared/roundTime';
import { useDrlRead } from '../shared/useDrlRead';
import { RosterPicker } from './RosterPicker';
import { ReasonCounts } from './RosterSummary';
import { SavedRoster } from './SavedRoster';
import styles from './Roster.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
  currentUrl: string;
  back: string;
  listHref?: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

export function RosterPage({ client, roundId, currentUrl, back, listHref, onNavigate }: Props) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const listUrl = `${back}&view=danh-sach-xet`;
  const roundsListUrl = listHref ?? back;
  const [refresh, setRefresh] = useState(0);
  const [receipt, setReceipt] = useState<RosterReceipt>();
  const [returning, setReturning] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const pageParam = Number(params.get('rosterPage'));
  const [denied, setDenied] = useState(false);
  const page = !returning && Number.isInteger(pageParam) && pageParam > 0 && pageParam <= 2147483647 ? pageParam : 0;
  const detail = useDrlRead(useCallback((signal: AbortSignal) => getRound(client, roundId, signal),
    [client, roundId]), true, refresh);
  const round = detail.data?.data;
  const picking = params.get('chon') === '1' && !returning && round?.status !== 'PUBLISHED';
  const assignments = () => onNavigate(back + '&view=phan-cong');

  useEffect(() => {
    const prior = document.title;
    document.title = 'Danh sách xét · Điểm rèn luyện';
    return () => { document.title = prior; };
  }, []);
  useLayoutEffect(() => { heading.current?.focus(); }, [picking, page]);
  useEffect(() => {
    if (returning) {
      onNavigate(listUrl);
      setReturning(false);
    }
  }, [returning, listUrl, onNavigate]);

  function follow(event: MouseEvent<HTMLAnchorElement>) {
    if (event.button === 0 && !event.ctrlKey && !event.shiftKey && !event.altKey && !event.metaKey) {
      event.preventDefault();
      onNavigate(roundsListUrl);
    }
  }

  function saved(result: RosterReceipt) {
    setReceipt(result);
    setRefresh(value => value + 1);
    setReturning(true);
  }

  if (denied) return <SplitWorkspace><NoticeBanner tone="warn" title="Không đủ quyền truy cập">
    Bạn không còn quyền quản lý danh sách xét.
  </NoticeBanner></SplitWorkspace>;
  return (
    <SplitWorkspace wide="full">
      <div className={styles.page}>
        <header className={styles.header}>
          <div>
            <a className={styles.back} href={roundsListUrl} onClick={follow}>
              <Icon name="chevron-left" size={16} /> Danh sách đợt
            </a>
            <h1 tabIndex={-1} ref={heading}>{picking ? 'Thêm sinh viên' : 'Danh sách xét'}</h1>
            {round && <div className={styles.line}>
              <span translate="no">{round.roundCode}</span>
              <span>{round.title}</span>
              <RoundStatusTag status={round.status} />
            </div>}
          </div>
          {!picking && round && round.status !== 'PUBLISHED' && (
            <button type="button" className={primary} onClick={() => {
              setReceipt(undefined);
              onNavigate(listUrl + '&chon=1');
            }}><Icon name="plus" size={16} /> Thêm sinh viên</button>
          )}
        </header>
        {round && <RoundNav back={back} active="roster" onNavigate={onNavigate} />}
        {detail.error && receipt && (
          <NoticeBanner tone="warn"
            title={`Đã thêm ${receipt.addedCount} sinh viên · Bỏ qua ${receipt.skippedCount}`}>
            <time dateTime={receipt.committedAt}>{displayVietnamTime(receipt.committedAt)} · Giờ Việt Nam</time>
            <ReasonCounts counts={receipt.skippedByReason} />
            <p>Đã ghi nhận kết quả. Hãy tải lại danh sách.</p>
          </NoticeBanner>
        )}
        <StatePanel loading={detail.loading} error={detail.error} onRetry={detail.retry} />
        {round && (picking ? (
          <RosterPicker client={client} round={round} currentUrl={currentUrl} listUrl={listUrl}
            onNavigate={onNavigate} onSaved={saved} />
        ) : (
          <>
            {round.status === 'PUBLISHED' && <p>Đợt đã công bố. Bạn chỉ có thể xem danh sách xét.</p>}
            <SavedRoster client={client} roundId={roundId} page={page} receipt={receipt}
              onPage={n => onNavigate(n ? listUrl + '&rosterPage=' + n : listUrl)}
              onAssignments={assignments} onForbidden={() => setDenied(true)} />
          </>
        ))}
      </div>
    </SplitWorkspace>
  );
}
