import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { DataTable, NoticeBanner, PaginationBar, SplitWorkspace, StatePanel, StatusTag } from '../../../shared/ui/kit';
import { listRoster, type RosterBallot, type RosterReceipt } from '../api/roster';
import { getRound } from '../api/rounds';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { displayVietnamTime } from '../rounds/roundTime';
import { useDrlRead } from '../useDrlRead';
import { RosterPicker } from './RosterPicker';
import { ReasonCounts } from './RosterSummary';
import styles from './Roster.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
  currentUrl: string;
  back: string;
  onNavigate: (href: string) => void;
}

const status = { DRAFT: 'Đã lập', OPEN: 'Đang mở', PUBLISHED: 'Đã công bố' };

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
            <td data-label="Khoa quản lý">{row.facultyName || 'Chưa có tên Khoa'}</td>
          </tr>
        ))}
      </tbody>
    </DataTable>
  );
}

export function RosterPage({ client, roundId, currentUrl, back, onNavigate }: Props) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const listUrl = `${back}&view=danh-sach-xet`;
  const [refresh, setRefresh] = useState(0);
  const [receipt, setReceipt] = useState<RosterReceipt>();
  const [returning, setReturning] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const pageParam = Number(params.get('rosterPage'));
  // Only pagination stays inside the current selection. A different filter starts a new draft.
  params.delete('candidatePage');
  const page = !returning && Number.isInteger(pageParam) && pageParam > 0 && pageParam <= 2147483647 ? pageParam : 0;
  const detail = useDrlRead(useCallback((signal: AbortSignal) => getRound(client, roundId, signal),
    [client, roundId]), true, refresh);
  const round = detail.data?.data;
  const picking = params.get('chon') === '1' && !returning && round?.status !== 'PUBLISHED';
  const roster = useDrlRead(useCallback((signal: AbortSignal) => listRoster(client, roundId, page, signal),
    [client, roundId, page]), !!round && !picking, refresh);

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
      onNavigate(back);
    }
  }

  function saved(result: RosterReceipt) {
    setReceipt(result);
    setRefresh(value => value + 1);
    setReturning(true);
  }

  const data = roster.data;
  return (
    <SplitWorkspace>
      <div className={styles.page}>
        <header className={styles.header}>
          <div>
            <a className={styles.back} href={back} onClick={follow}>
              <Icon name="chevron-left" size={16} /> Chi tiết đợt
            </a>
            <h1 tabIndex={-1} ref={heading}>{picking ? 'Thêm sinh viên' : 'Danh sách xét'}</h1>
            {round && <div className={styles.line}>
              <span>{round.title}</span>
              <StatusTag tone={round.status === 'OPEN' ? 'info' : 'muted'} label={status[round.status]} />
            </div>}
          </div>
          {!picking && round && round.status !== 'PUBLISHED' && data && (
            <button type="button" className={primary} onClick={() => {
              setReceipt(undefined);
              onNavigate(listUrl + '&chon=1');
            }}><Icon name="plus" size={16} /> Thêm sinh viên</button>
          )}
        </header>
        {!picking && receipt && (
          <NoticeBanner tone={detail.error || roster.error ? 'warn' : 'ok'}
            title={`Đã thêm ${receipt.addedCount} sinh viên · Bỏ qua ${receipt.skippedCount}`}>
            <time dateTime={receipt.committedAt}>{displayVietnamTime(receipt.committedAt)} (giờ Việt Nam)</time>
            <ReasonCounts counts={receipt.skippedByReason} />
            {(detail.error || roster.error) && <p>Đã ghi nhận kết quả. Hãy tải lại danh sách.</p>}
          </NoticeBanner>
        )}
        <StatePanel loading={detail.loading} error={detail.error} onRetry={detail.retry} />
        {round && (picking ? (
          <RosterPicker key={params.toString()} client={client} round={round} currentUrl={currentUrl} listUrl={listUrl}
            onNavigate={onNavigate} onSaved={saved} />
        ) : (
          <>
            {round.status === 'PUBLISHED' && <p>Đợt đã công bố. Bạn chỉ có thể xem danh sách xét.</p>}
            <StatePanel loading={roster.loading} error={roster.error} onRetry={roster.retry}
              empty={data?.items.length === 0} emptyTitle={page ? 'Trang này chưa có sinh viên' : 'Chưa có sinh viên trong danh sách xét'}
              emptyAction={page ? <button type="button" className={secondary} onClick={() => onNavigate(listUrl)}>Về trang đầu</button> : null} />
            {data && data.items.length > 0 && <div>
              <SavedTable items={data.items} />
              <PaginationBar page={data.page} onPageChange={n => onNavigate(n ? listUrl + '&rosterPage=' + n : listUrl)} />
            </div>}
          </>
        ))}
      </div>
    </SplitWorkspace>
  );
}
