import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../shared/types/api';
import { Icon } from '../../shared/ui/Icon';
import { EditorialTabs, SplitWorkspace, StatePanel, NoticeBanner, SegmentedControl, kitStyles as kit } from '../../shared/ui/kit';
import { SyncRunHistory } from './SyncRunHistory';
import { SyncInspector, type Panel } from './SyncInspector';
import { SyncCommandDialog } from './SyncCommandDialog';
import { SyncGroupProgress } from './SyncGroupProgress';
import type { Group, Overview, Scope } from './syncAdminTypes';
import { bindPopup, restore, discard, type Ticket } from './syncPendingCommand';
import { clockTime, locationOf, overlap, preview, singleResources, syncUrl, type Intent } from './syncAdminModel';
import { AccessFailure, emptyFilter, groupDetail, overview, pollGroup, pollOverview, useHistory, useRead } from './useSyncAdmin';
import { SyncResourceTable } from './SyncResourceTable';
import css from './SyncAdmin.module.css';

interface Props {
  client: AuthClient;
  accountId: string;
  currentUrl: string;
  onNavigate: (url: string, replace?: boolean) => void;
}
export function SyncAdminPage(props: Props) {
  const [denied, setDenied] = useState<unknown>(null);
  if (denied) return <StatePanel error={denied} />;
  return <AccessFailure.Provider value={setDenied}><Workspace {...props}/></AccessFailure.Provider>;
}

function Workspace({ client, accountId, currentUrl, onNavigate }: Props) {
  const { tab, groupId } = locationOf(currentUrl);
  const [version, setVersion] = useState(0);
  const [completed, setCompleted] = useState(0);
  const [groupFailed, setGroupFailed] = useState(false);
  const refresh = () => setVersion(v => v + 1);
  const load = useCallback((signal: AbortSignal) => overview(client, signal), [client]);
  const pollOverviewForUrl = useCallback((value: Overview) => pollOverview(value, groupId, groupFailed), [groupId, groupFailed]);
  const { data, error, at, version: overviewVersion } = useRead('overview', load, version + completed, pollOverviewForUrl);
  const [filter, setFilter] = useState(emptyFilter);
  const [panel, setPanel] = useState<Panel | null>(null);
  const [historyRevision, setHistoryRevision] = useState(0);
  const previousActive = useRef<string[]>([]);
  const history = useHistory(client, filter, version + completed + historyRevision, tab === 'history');
  const selectedId = panel && 'runId' in panel ? panel.runId : undefined;
  const run = history.data?.items.find(item => item.runId === selectedId);
  useEffect(() => { setPanel(null); }, [tab, groupId]);
  useEffect(() => {
    if (selectedId && history.data && !run) setPanel(null);
  }, [history.data, selectedId, run]);
  const watched = groupId || data?.activeGroups[0]?.groupId || data?.latestGroup?.groupId || '';
  const readGroup = useCallback((signal: AbortSignal) => groupDetail(client, watched, signal), [client, watched]);
  const tracked = useRead(watched, readGroup, version, pollGroup);
  const running = useRef('');
  const syncedCompletion = useRef(-1);
  useEffect(() => {
    setGroupFailed(tracked.error != null);
  }, [tracked.error]);
  useEffect(() => {
    if (!data) return;
    const ids = data.activeGroups.map(group => group.groupId);
    if (previousActive.current.some(id => id !== watched && !ids.includes(id))) {
      setHistoryRevision(n => n + 1);
    }
    previousActive.current = ids;
  }, [data, watched]);
  useEffect(() => {
    if (!tracked.data || tracked.data.groupId !== watched) return;
    if (tracked.data.status === 'RUNNING') running.current = watched;
    else if (running.current === watched ||
      (overviewVersion === version + completed && syncedCompletion.current !== overviewVersion &&
        data?.activeGroups.some(group => group.groupId === watched))) {
      running.current = '';
      syncedCompletion.current = overviewVersion ?? -1;
      setCompleted(n => n + 1);
    }
  }, [tracked.data, watched, overviewVersion, version, completed, data]);
  const close = () => setPanel(null);
  const viewGroup = (id: string) => setPanel({ groupId: id });
  const follow = (id: string) => {
    close();
    onNavigate(syncUrl(tab, id), true);
  };
  function viewHistory(resource: string, id = '') {
    setFilter({ ...emptyFilter, resource, groupId: id });
    close();
    onNavigate(syncUrl('history', groupId));
    requestAnimationFrame(() => document.getElementById('sync-tab-history')?.focus());
  }
  const [mode, setMode] = useState<Scope>('ALL');
  const [selected, setSelected] = useState<string[]>([]);
  const [intent, setIntent] = useState<Intent | null>(null);
  const [ticket, setTicket] = useState<Ticket | null | undefined>();
  useEffect(() => {
    let alive = true;
    restore(accountId).then(value => { if (alive) setTicket(value); });
    return () => { alive = false; };
  }, [accountId]);
  useEffect(() => {
    if (ticket) bindPopup(ticket);
  }, [ticket, currentUrl]);
  useEffect(() => {
    if (!ticket) return;
    const handle = setTimeout(() => {
      discard(ticket);
      setIntent(null);
      setTicket(null);
    }, Math.max(0, ticket.expires - Date.now()));
    return () => clearTimeout(handle);
  }, [ticket]);
  const retry = (parent: Group) => {
    close();
    onNavigate(syncUrl(tab, parent.groupId), true);
    setIntent({ scope: 'RETRY', parent });
  };
  if (!data) return <StatePanel loading={!error} error={error} onRetry={refresh} />;
  const { source, readiness: stats } = data;
  const active = tracked.data?.status === 'RUNNING' ? tracked.data : null;
  const resources = data.resources.map(r => active?.items.some(i => i.resource === r.resource) ?
    { ...r, status: 'RUNNING' as const, activeGroupId: active.groupId, readEligible: false, readIneligibleReason: 'SYNC_IN_PROGRESS' } : r);
  const enabled = source.configured && source.active;
  const choice: Intent = mode === 'ALL' ? { scope: 'ALL' } : { scope: 'CUSTOM', selected };
  const range = preview(resources, choice);
  // A failed first group GET must not reopen a scope using the overview from before dispatch.
  const awaitingScope = overviewVersion !== version + completed;
  const locked = ticket === undefined || (!ticket && (!enabled || !!error || awaitingScope));
  const single = (resource: string) => {
    close();
    setIntent({ scope: 'CUSTOM', selected: singleResources(resource) });
  };
  const conflict = !ticket && overlap(range);
  return <SplitWorkspace inspectorOpen={!!panel} inspector={panel &&
    <SyncInspector panel={panel} run={run} client={client} rows={resources} tracked={tracked.data} version={version}
      close={close} refresh={refresh} locked={locked} replay={!!ticket} single={single} resource={resource => setPanel({ resource })} viewGroup={viewGroup} follow={follow} viewHistory={viewHistory} retry={retry} />}>
    <div className={css.page}>
      <header className={css.header}>
        <div>
          <h1>Đồng bộ dữ liệu</h1>
          <div className={css.source}>
            <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" aria-hidden="true">
              <ellipse cx="8" cy="3.5" rx="5.5" ry="2.2"/><path d="M2.5 3.5v9a5.5 2.2 0 0 0 11 0v-9M2.5 8a5.5 2.2 0 0 0 11 0"/>
            </svg>
            Nguồn Đào tạo <span className={enabled ? css.ok : css.warn}>{enabled ? 'Đang kết nối' : 'Chưa mở'}</span>
            <span className={css.updated}>Cập nhật lúc {at ? clockTime(at) : ''}</span>
            <button aria-label="Làm mới" onClick={refresh}><Icon name="refresh" size={16} /></button>
          </div>
        </div>
        <div className={css.controls}>
          <SegmentedControl<Scope> ariaLabel="Phạm vi đồng bộ" value={mode}
            options={[{ value: 'ALL', label: 'Toàn bộ' }, { value: 'CUSTOM', label: 'Tùy chọn' }]}
            onChange={value => {
              setMode(value);
              if (value === 'CUSTOM' && tab !== 'resources') onNavigate(syncUrl('resources', groupId));
            }} />
          <button className={kit.btn + ' ' + kit.btnPrimary} disabled={locked || conflict || !range.length}
            title={conflict ? 'Có tài nguyên đang đồng bộ' : undefined} onClick={() => setIntent(choice)}>
            <Icon name="refresh" size={16} />{ticket ? 'Gửi lại cùng yêu cầu' : 'Xem lại và chạy'}
          </button>
        </div>
      </header>
      {ticket && <NoticeBanner tone="warn" title="Chưa rõ kết quả yêu cầu trước">
        Kiểm tra nhóm và lịch sử. Muốn gửi lại, hãy chọn đúng phạm vi hoặc chạy lại từ đúng nhóm gốc và nhập cùng lý do.
        <button className={css.link} onClick={() => { discard(ticket); setTicket(null); }}>Bỏ khóa để tạo yêu cầu mới</button>
      </NoticeBanner>}
      {intent && <SyncCommandDialog client={client} accountId={accountId} rows={resources} intent={intent}
        enabled={enabled && !locked} onClose={() => setIntent(null)} ticket={ticket ?? null} pending={setTicket}
        accepted={id => { running.current = id; setIntent(null); follow(id); refresh(); }} />}
      {error != null && <NoticeBanner tone="err">Không thể làm mới. Đang hiển thị dữ liệu lần trước.</NoticeBanner>}
      {!enabled && <NoticeBanner tone="warn">Nguồn chưa cấu hình hoặc đang tắt. Bạn vẫn có thể tra cứu lịch sử.</NoticeBanner>}
      <dl className={css.stats}>
        <div><dt>Sẵn sàng đọc</dt><dd>{stats.readyCount} <small>/ {stats.totalCount}</small></dd></div>
        <div><dt>Ghi dở</dt><dd className={stats.dirtyCount ? css.error : ''}>{stats.dirtyCount}</dd></div>
        <div><dt>Chưa khởi tạo</dt><dd className={stats.missingCount ? css.warn : ''}>{stats.missingCount}</dd></div>
        <div><dt>Phiên bản nguồn</dt><dd className={stats.epochConsistent ? css.ok : css.warn}>
          {stats.epochConsistent ? <><Icon name="check" size={16} /> Đồng nhất</> : 'Chưa đồng nhất'}</dd></div>
        <div><dt>Mã phiên nguồn</dt><dd title={stats.sourceEpoch ?? ''}>{stats.sourceEpoch?.slice(0, 8) ?? '—'}</dd></div>
      </dl>
      {tracked.error != null && <NoticeBanner tone="err" action={<button className={css.link} onClick={refresh}>Đọc lại</button>}>
        Không tải được tiến độ nhóm. {groupId && <button className={css.link} onClick={() => follow('')}>Về nhóm gần nhất</button>}
      </NoticeBanner>}
      {tracked.data && <SyncGroupProgress group={tracked.data} resources={resources} active={data.activeGroups} latest={data.latestGroup}
        follow={follow} view={viewGroup} retry={retry} disabled={locked} />}
      <EditorialTabs baseId="sync" ariaLabel="Quản trị đồng bộ" activeTab={tab}
        tabs={[{ id: 'resources', label: 'Tài nguyên', count: resources.length }, { id: 'history', label: 'Lịch sử đồng bộ' }]}
        onSelect={next => { close(); onNavigate(syncUrl(next, groupId)); }} />
      <div id="sync-panel-resources" role="tabpanel" aria-labelledby="sync-tab-resources" hidden={tab !== 'resources'}>
        <SyncResourceTable rows={resources} disabled={locked} replay={!!ticket}
          selected={mode === 'CUSTOM' ? selected : undefined} change={setSelected} onSelect={r => setPanel({ resource: r.resource })}
          current={panel && 'resource' in panel ? panel.resource : undefined} onRun={r => single(r.resource)} review={() => setIntent(choice)} tracked={tracked.data} />
      </div>
      <div id="sync-panel-history" role="tabpanel" aria-labelledby="sync-tab-history" hidden={tab !== 'history'}>
        {tab === 'history' && <SyncRunHistory rows={resources} tracked={tracked.data} filter={filter} result={history}
          change={next => { close(); setFilter(next); }} current={selectedId}
          onRun={run => setPanel({ runId: run.runId })} onGroup={viewGroup} />}
      </div>
    </div>
  </SplitWorkspace>;
}
