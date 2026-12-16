import { USERS_PATH, legacyAccountId, systemAccountUrl } from '../../../shared/authz/adminPaths.mjs';
import { useEffect, useId, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  EditorialTabs,
  SegmentedControl,
  kitStyles as k,
  NoticeBanner,
  PaginationBar,
  SplitWorkspace,
  StatePanel,
} from '../../../shared/ui/kit';
import { UserAccountDialog, type AuthControls, type AuthCreate } from './UserAccountDialog';
import { AccountTable, ProvisionTable } from './UserDirectoryTables';
import { pendingBatch, UserBatchDialog } from './UserBatchDialog';
import { directory, isSourceError, sourceError } from './userAdminApi';
import { UserDirectoryFilters } from './UserDirectoryFilters';
import { useUserDirectory } from './useUserDirectory';
import {
  directoryAccountId,
  directoryUrl,
  formatCount,
  parseDirectory,
  legacyAuthCatalogUrl,
  payloadSelection,
  tabs,
  type Query,
  type Status,
  type ProfileTab,
  type Row,
  type Selection,
} from './userAdminModel';
import s from './UserAdmin.module.css';

const secondary = k.btn + ' ' + k.btnSecondary;
const primary = k.btn + ' ' + k.btnPrimary;
type Batch = { scope?: string; tab: ProfileTab; selection?: Selection; previous?: ReturnType<typeof pendingBatch> };

export function UserAdminPage({
  client,
  actorId,
  authControls,
  authCreate,
  canReadAuthCatalog,
  canManageRoles,
  currentUrl,
  onNavigate,
  passwordError,
}: {
  client: AuthClient;
  actorId: string;
  authControls?: AuthControls;
  authCreate?: AuthCreate;
  canReadAuthCatalog: boolean;
  canManageRoles: boolean;
  currentUrl: string;
  onNavigate: (url: string, replace?: boolean) => void;
  passwordError: (password: string) => string;
}) {
  const id = useId();
  const q = useMemo(() => parseDirectory(currentUrl), [currentUrl]);
  const { tab, filters } = q;
  const isStudent = tab === 'student';
  const accounts = tab === 'accounts';
  const url = USERS_PATH + '?' + directoryUrl(q);
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const legacy = legacyAccountId(params);
  const catalogRedirect = legacyAuthCatalogUrl(currentUrl, canReadAuthCatalog);
  const redirecting = Boolean(catalogRedirect);
  useEffect(() => { if (catalogRedirect) onNavigate(catalogRedirect, true); }, [catalogRedirect, onNavigate]);
  const activeTab = accounts ? 'accounts' : 'provision';
  const accountId = !redirecting && accounts ? legacy || directoryAccountId(params) : undefined;
  const [keyword, setKeyword] = useState(filters.keyword ?? '');
  const [selected, setSelected] = useState<string[]>([]);
  const [all, setAll] = useState(false);
  const [notice, setNotice] = useState('');
  const [target, setTarget] = useState<{ url: string; row: Row }>();
  const [batch, setBatch] = useState<Batch>();
  const scope = JSON.stringify([tab, filters]);
  const pending = pendingBatch(actorId, client.sessionGeneration());
  const filterPending = keyword.trim() !== (filters.keyword ?? '');
  const { data, error, busy, remembered, reload, save } =
    useUserDirectory(client, q, redirecting, filterPending);
  const blocked = busy || !!error;
  const validTarget = !redirecting && target && !accountId && target.url === url && !filterPending;
  const validBatch = !redirecting && batch && (batch.previous || (scope === batch.scope && !filterPending));
  const visibleFilters = Object.keys(filters).some((field) => accounts || field !== 'status');
  const total = data
    ? filters.status
      ? data.counts[filters.status as Status]
      : Object.values(data.counts).reduce((a, b) => a + b, 0)
    : 0;

  function clearSelection() {
    setSelected([]);
    setAll(false);
  }
  function navigate(next: Query, replace = true) {
    onNavigate(USERS_PATH + '?' + directoryUrl(next), replace);
  }
  function selectDirectory(next: 'accounts' | 'provision' | ProfileTab) {
    setNotice('');
    navigate(remembered(next), false);
  }
  function filter(changes: Record<string, string>) {
    const next = { ...filters };
    for (const [field, value] of Object.entries({ keyword: keyword.trim(), ...changes })) {
      if (value) next[field] = value;
      else delete next[field];
    }
    navigate({ ...q, page: 0, filters: next });
  }
  function clear() {
    setKeyword('');
    navigate({ ...q, filters: {}, page: 0 });
  }
  function refresh() {
    clearSelection();
    reload();
  }
  function closeAccount() {
    setTarget(undefined);
    if (accountId) {
      onNavigate(url, true);
    }
  }
  function written(message: string) {
    setTarget(undefined);
    setNotice(message);
    refresh();
  }
  async function reloadTarget(signal: AbortSignal) {
    const next = await directory(client, q, signal);
    if (signal.aborted || !target) {
      return;
    }
    save(next);
    clearSelection();
    if (accounts) {
      return;
    }
    const row = next.items.find((item) => item.profileId === target.row.profileId);
    if (!row?.allowedActions.includes('create') || row.rootAdmin) {
      setTarget(undefined);
      setNotice('Danh sách đã thay đổi. Hãy kiểm tra lại hồ sơ trước khi tiếp tục.');
    } else {
      setTarget({ url, row });
    }
  }
  useEffect(() => {
    const old = document.title;
    document.title = 'Quản lý người dùng · CTSV';
    return () => {
      document.title = old;
    };
  }, []);
  useEffect(() => {
    if (legacy) {
      onNavigate(systemAccountUrl(legacy), true);
    }
  }, [legacy, onNavigate]);
  useEffect(() => {
    if (batch && !validBatch) {
      setBatch(undefined);
    }
  }, [batch, validBatch]);
  useEffect(() => {
    if (target && !validTarget) {
      setTarget(undefined);
    }
  }, [target, validTarget]);
  useEffect(() => {
    clearSelection();
  }, [scope]);
  useEffect(() => {
    setKeyword(filters.keyword ?? '');
  }, [filters.keyword, tab]);
  useEffect(() => {
    if (keyword.trim() === (filters.keyword ?? '') || redirecting) {
      return;
    }
    const timer = setTimeout(() => filter({ keyword: keyword.trim() }), 300);
    return () => clearTimeout(timer);
  }, [keyword, url, redirecting]);
  useEffect(() => {
    if (!redirecting && !blocked && data && q.page > 0 && data.items.length === 0 && total > 0) {
      const lastPage = Math.max(0, Math.ceil(total / q.size) - 1);
      if (lastPage < q.page) navigate({ ...q, page: lastPage });
    }
  }, [redirecting, blocked, data, q, total]);

  const eligible =
    data?.items.filter((row) => row.eligibleForBatch && !row.rootAdmin && row.profileId).map((row) => row.profileId!) ??
    [];
  const wholePage = eligible.length > 0 && eligible.every((p) => selected.includes(p));
  function openDetail(uuid: string) {
    if (blocked) {
      return;
    }
    if (uuid === accountId) {
      closeAccount();
    } else {
      onNavigate(url + '&accountId=' + encodeURIComponent(uuid));
    }
  }
  function toggleProfile(id: string) {
    setSelected((old) => (old.includes(id) ? old.filter((v) => v !== id) : [...old, id]));
  }
  const panel =
    !legacy && (validTarget || accountId) ? (
      <UserAccountDialog
        client={client}
        key={accountId ?? 'new'}
        reloadTarget={reloadTarget}
        target={accountId ? { id: accountId } : target!}
        onClose={closeAccount}
        onWritten={written}
        onNavigate={onNavigate}
        returnTo={accountId ? url + '&accountId=' + encodeURIComponent(accountId) : undefined}
        refresh={refresh}
        passwordError={passwordError}
        authControls={authControls}
        authCreate={authCreate}
        canManageRoles={canManageRoles}
      />
    ) : null;
  const selectionTitle = all ? 'Tất cả ' + formatCount(total) + ' kết quả' : 'Đã chọn ' + formatCount(selected.length);
  return (
    <SplitWorkspace wide="full" inspectorOpen={!!accountId && !legacy} inspector={panel}>
      <header className={s.header}>
        <h1>Quản lý người dùng</h1>
        {!redirecting &&
          (accounts ? (
            <button
              className={primary}
              type="button"
              disabled={filterPending}
              onClick={() => {
                closeAccount();
                setTarget({ url, row: { tab: 'system', status: 'NO_ACCOUNT', allowedActions: ['create'] } });
              }}
            >
              <Icon name="plus" size={16} /> Tạo tài khoản hệ thống
            </button>
          ) : (
            <button
              type="button"
              className={primary}
              disabled={blocked || !data || (!selected.length && !all) || !!pending}
              onClick={() => setBatch({ scope, tab, selection: payloadSelection(q, selected, all) })}
            >
              <Icon name="users" size={16} /> Xem trước tạo tài khoản
            </button>
          ))}
      </header>
      <EditorialTabs<(typeof tabs)[number]['id']>
        baseId={id}
        ariaLabel="Quản lý người dùng"
        tabs={tabs}
        activeTab={activeTab}
        onSelect={(next) => {
          if (next === activeTab) {
            return;
          }
          setNotice('');
          selectDirectory(next);
        }}
      />
      {!redirecting && (
        <section role="tabpanel" id={id + '-panel-' + activeTab}
          aria-labelledby={id + '-tab-' + activeTab}
          className={s.stack + ' ' + (accounts ? s.accountList : s.provisionList)}>
          {pending && !batch && (
            <NoticeBanner
              tone="warn"
              title="Lô trước có kết quả chưa rõ."
              action={
                <button
                  type="button"
                  className={secondary}
                  onClick={() => setBatch({ tab: pending.tab, previous: pending })}
                >
                  Đối chiếu lô trước
                </button>
              }
            />
          )}
          {notice && (
            <NoticeBanner
              tone={error ? 'warn' : 'ok'}
              title={error ? notice + ' Chưa tải lại được danh sách.' : notice}
            />
          )}
          {accounts && filters.profileType !== 'system' && isSourceError(error) && (
            <button type="button" className={s.link} onClick={() => filter({ profileType: 'system' })}>
              Xem tài khoản độc lập
            </button>
          )}
          <UserDirectoryFilters client={client} query={q} keyword={keyword}
            firstRow={blocked ? undefined : data?.items[0]} counts={data?.counts}
            end={!accounts && (
              <>
                <span className={s.hint}>
                  {isStudent ? 'Sinh viên' : 'Cán bộ'} chưa có tài khoản
                </span>
                <SegmentedControl<ProfileTab> ariaLabel="Loại hồ sơ" value={tab}
                  options={[{ value: 'student', label: 'Sinh viên' }, { value: 'staff', label: 'Cán bộ' }]}
                  onChange={(next) => { if (next !== tab) selectDirectory(next); }} />
              </>
            )}
            onKeywordChange={setKeyword} onApply={filter} onClear={clear} />
          {data && !accounts && total > 0 && (
            <div className={s.selection}>
              <label className={s.check}>
                <input
                  type="checkbox"
                  checked={all || wholePage}
                  disabled={blocked || all || !eligible.length}
                  onChange={() =>
                    setSelected((old) =>
                      wholePage ? old.filter((i) => !eligible.includes(i)) : [...new Set([...old, ...eligible])],
                    )
                  }
                />
                Chọn hồ sơ đủ điều kiện trên trang
              </label>
              <span className={s.hint}>{selectionTitle}</span>
              {!all && (
                <button
                  type="button"
                  className={s.link}
                  disabled={blocked}
                  onClick={() => {
                    setAll(true);
                    setSelected([]);
                  }}
                >
                  Chọn mọi kết quả phù hợp ({formatCount(total)})
                </button>
              )}
              {(selected.length > 0 || all) && (
                <button type="button" className={s.link} onClick={clearSelection}>
                  Bỏ chọn
                </button>
              )}
            </div>
          )}
          {data?.items.length && error != null ? <StatePanel error={sourceError(error)} onRetry={refresh} /> : null}
          {data?.items.length ? (
            <>
              {accounts ? (
                <AccountTable busy={blocked} rows={data.items} url={url} accountId={accountId} openDetail={openDetail} />
              ) : (
                <ProvisionTable
                  rows={data.items}
                  tab={tab}
                  all={all}
                  selected={selected}
                  filterPending={blocked}
                  onToggle={toggleProfile}
                  onCreate={(row) => setTarget({ url, row })}
                />
              )}
              <PaginationBar disabled={blocked}
                page={{ ...data.page, totalElements: total, totalPages: Math.ceil(total / q.size) }}
                pageSizeOptions={[20, 50, 100]}
                onPageSizeChange={(size) => navigate({ ...q, size, page: 0 })}
                onPageChange={(page) => navigate({ ...q, page })}
              />
            </>
          ) : (
            <StatePanel
              loading={busy}
              empty={!busy && !!data && !error}
              error={sourceError(error)}
              onRetry={refresh}
              emptyTitle={visibleFilters ? 'Không có người dùng phù hợp' : 'Chưa có người dùng trên trang này'}
              emptyAction={
                q.page > 0 ? (
                  <button type="button" className={secondary} onClick={() => navigate({ ...q, page: 0 })}>
                    Về trang đầu
                  </button>
                ) : undefined
              }
            />
          )}
        </section>
      )}
      {!accountId && panel}
      {batch && validBatch && (
        <UserBatchDialog
          {...batch}
          actorId={actorId}
          client={client}
          passwordError={passwordError}
          onWritten={refresh}
          onClose={() => setBatch(undefined)}
        />
      )}
    </SplitWorkspace>
  );
}
