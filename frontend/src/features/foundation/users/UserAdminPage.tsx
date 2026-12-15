import { USERS_PATH, legacyAccountId, systemAccountUrl } from '../../../shared/authz/adminPaths.mjs';
import { useEffect, useId, useMemo, useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  EditorialTabs,
  FilterBar,
  kitStyles as k,
  NoticeBanner,
  PaginationBar,
  SearchBox,
  SplitWorkspace,
  StatePanel,
} from '../../../shared/ui/kit';
import { UserAccountDialog, type AuthControls, type AuthCreate } from './UserAccountDialog';
import { AccountTable, ProvisionTable } from './UserDirectoryTables';
import { pendingBatch, UserBatchDialog } from './UserBatchDialog';
import { directory, isSourceError, lookup, sourceError, type Lookup } from './userAdminApi';
import {
  directoryAccountId,
  directoryUrl,
  formatCount,
  idFilters,
  parseDirectory,
  payloadSelection,
  states,
  statuses,
  tabs,
  tabFields,
  tabSelect,
  type Directory,
  type Query,
  type ProfileTab,
  type Row,
  type Selection,
} from './userAdminModel';
import s from './UserAdmin.module.css';

const secondary = k.btn + ' ' + k.btnSecondary;
const primary = k.btn + ' ' + k.btnPrimary;
type Batch = { scope?: string; tab: ProfileTab; selection?: Selection; previous?: ReturnType<typeof pendingBatch> };

function LookupFilter({
  client,
  field,
  value,
  apply,
}: {
  client: AuthClient;
  field: string;
  value?: string;
  apply: (value: string) => void;
}) {
  const id = useId();
  const [term, setTerm] = useState('');
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<Lookup>();
  const [response, setResponse] = useState<{ items: Lookup[]; hasNext: boolean }>();
  const [failed, setFailed] = useState(false);
  const chosen = value && selected?.id === value ? selected : undefined;
  const options = chosen ? [chosen] : response?.items ?? [];
  const hasNext = response?.hasNext ?? false;
  const loading = !chosen && !response && !failed;
  const [tick, retry] = useState(0);
  const label = idFilters[field];
  useEffect(() => {
    if (chosen) {
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    setFailed(false);
    setResponse(undefined);
    const timer = setTimeout(
      () => {
        lookup(client, field, term, page, signal, value)
          .then((data) => {
            if (!signal.aborted) {
              setResponse({ items: data.items, hasNext: data.page.hasNext });
            }
          })
          .catch(() => {
            if (!signal.aborted) {
              setFailed(true);
            }
          });
      },
      term && !value ? 300 : 0,
    );
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [client, field, term, page, value, tick, chosen]);
  return (
    <div className={s.field}>
      {!value && (
        <SearchBox
          label={'Tìm ' + label.toLowerCase()}
          maxLength={512}
          value={term}
          placeholder={'Tìm ' + label.toLowerCase() + '…'}
          onChange={(v) => {
            setPage(0);
            setTerm(v);
          }}
        />
      )}
      <label className={k.srOnly} htmlFor={id}>
        {label}
      </label>
      <select
        id={id}
        value={value ?? ''}
        disabled={loading || failed || (!!value && !options.length)}
        onChange={(e) => {
          setSelected(options.find((item) => item.id === e.target.value));
          apply(e.target.value);
        }}
      >
        <option value="">{loading ? 'Đang tải…' : 'Tất cả ' + label.toLowerCase()}</option>
        {value && !options.length && <option value={value}>{loading ? 'Đang tải…' : 'Chưa xác minh được lựa chọn'}</option>}
        {options.map((o) => (
          <option key={o.id} value={o.id}>
            {[...new Set([o.code, o.name].filter(Boolean))].join(' · ') || label + ' #' + o.id}
          </option>
        ))}
      </select>
      {!loading && !failed && !options.length && (
        <span role="status">Không tìm thấy {label.toLowerCase()}{value ? ' đã chọn.' : ' phù hợp.'}</span>
      )}
      {failed && (
        <button className={secondary} type="button" onClick={() => retry((n) => n + 1)}>
          Thử tải lại {label.toLowerCase()}
        </button>
      )}
      {!value && (page > 0 || hasNext) && (
        <div className={s.line}>
          <button type="button" className={secondary} disabled={!page} onClick={() => setPage(page - 1)}>
            Trước
          </button>
          <span>Trang {page + 1}</span>
          <button
            type="button"
            className={secondary}
            disabled={!hasNext}
            onClick={() => setPage(page + 1)}
          >
            Sau
          </button>
        </div>
      )}
    </div>
  );
}

export function UserAdminPage({
  client,
  actorId,
  authControls,
  authCreate,
  catalog,
  canManageRoles,
  currentUrl,
  onNavigate,
  passwordError,
}: {
  client: AuthClient;
  actorId: string;
  authControls?: AuthControls;
  authCreate?: AuthCreate;
  catalog: ReactNode;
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
  const select = tabSelect[tab];
  const url = USERS_PATH + '?' + directoryUrl(q);
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const legacy = legacyAccountId(params);
  const showCatalog = !!catalog && params.get('tab') === 'login-roles';
  const activeTab = showCatalog ? 'login-roles' : accounts ? 'accounts' : 'provision';
  const accountId = !showCatalog && accounts ? legacy || directoryAccountId(params) : undefined;
  const [keyword, setKeyword] = useState(filters.keyword ?? '');
  const [expandedField, setExpandedField] = useState('');
  const openFields = tabFields[tab].filter((field) => field === expandedField || filters[field]);
  const [selected, setSelected] = useState<string[]>([]);
  const [all, setAll] = useState(false);
  const [tick, reload] = useState(0);
  const [response, setResponse] = useState<{ key: string; data?: Directory; error?: unknown }>();
  const [notice, setNotice] = useState('');
  const [target, setTarget] = useState<{ url: string; row: Row }>();
  const [batch, setBatch] = useState<Batch>();
  const key = (showCatalog ? 'catalog' : url) + '#' + tick;
  const data = response?.key === key ? response.data : undefined;
  const error = response?.key === key ? response.error : undefined;
  const scope = JSON.stringify([tab, filters]);
  const pending = pendingBatch(actorId, client.sessionGeneration());
  const filterPending = keyword.trim() !== (filters.keyword ?? '');
  const validTarget = !showCatalog && target && !accountId && target.url === url && !filterPending;
  const validBatch = !showCatalog && batch && (batch.previous || (scope === batch.scope && !filterPending));
  const visibleFilters = Object.keys(filters).some((field) => accounts || field !== 'status');
  const total = data
    ? filters.status
      ? data.counts[filters.status as keyof Directory['counts']]
      : Object.values(data.counts).reduce((a, b) => a + b, 0)
    : 0;

  function clearSelection() {
    setSelected([]);
    setAll(false);
  }
  function navigate(next: Query, replace = false) {
    onNavigate(USERS_PATH + '?' + directoryUrl(next), replace);
  }
  function filter(field: string, value: string, replace = false) {
    const next = { ...filters };
    if (value) {
      next[field] = value;
    } else {
      delete next[field];
    }
    navigate({ ...q, page: 0, filters: next }, replace);
  }
  function clear() {
    setKeyword('');
    setExpandedField('');
    navigate({ ...q, filters: {}, page: 0 });
  }
  function refresh() {
    clearSelection();
    reload((n) => n + 1);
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
    setResponse({ key, data: next });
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
    setExpandedField('');
  }, [scope]);
  useEffect(() => {
    setKeyword(filters.keyword ?? '');
  }, [filters.keyword, tab]);
  useEffect(() => {
    if (keyword.trim() === (filters.keyword ?? '') || showCatalog) {
      return;
    }
    const timer = setTimeout(() => filter('keyword', keyword.trim(), true), 300);
    return () => clearTimeout(timer);
  }, [keyword, url, showCatalog]);
  useEffect(() => {
    if (showCatalog) {
      return;
    }
    const controller = new AbortController();
    queueMicrotask(() => {
      if (controller.signal.aborted) {
        return;
      }
      directory(client, q, controller.signal)
        .then((result) => {
          if (!controller.signal.aborted) {
            setResponse({ key, data: result });
          }
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            setResponse({ key, error: err });
          }
        });
    });
    return () => controller.abort();
  }, [client, key]);

  const eligible =
    data?.items.filter((row) => row.eligibleForBatch && !row.rootAdmin && row.profileId).map((row) => row.profileId!) ??
    [];
  const wholePage = eligible.length > 0 && eligible.every((p) => selected.includes(p));
  function openDetail(uuid: string) {
    if (filterPending) {
      return;
    }
    if (uuid === accountId) {
      closeAccount();
    } else {
      onNavigate(url + '&accountId=' + encodeURIComponent(uuid), !!accountId);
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
  const allAccounts = data ? data.counts.ACTIVE + data.counts.INCOMPLETE + data.counts.LOCKED : 0;
  const selectionTitle = all ? 'Tất cả ' + formatCount(total) + ' kết quả' : 'Đã chọn ' + formatCount(selected.length);
  return (
    <SplitWorkspace wide="full" inspectorOpen={!!accountId && !legacy} inspector={panel}>
      <header className={s.header}>
        <h1>Quản lý người dùng</h1>
        {!showCatalog &&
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
              disabled={filterPending || !data || (!selected.length && !all) || !!pending}
              onClick={() => setBatch({ scope, tab, selection: payloadSelection(q, selected, all) })}
            >
              <Icon name="users" size={16} /> Xem trước tạo tài khoản
            </button>
          ))}
      </header>
      <EditorialTabs<(typeof tabs)[number]['id']>
        baseId={id}
        ariaLabel="Quản lý người dùng"
        tabs={catalog ? tabs : tabs.filter((t) => t.id !== 'login-roles')}
        activeTab={activeTab}
        onSelect={(next) => {
          if (next === activeTab) {
            return;
          }
          setNotice('');
          setKeyword('');
          if (next === 'login-roles') {
            onNavigate(USERS_PATH + '?tab=login-roles');
          } else {
            navigate({ tab: next === 'accounts' ? 'accounts' : 'student', filters: {}, page: 0, size: q.size });
          }
        }}
      />
      <section
        role="tabpanel"
        id={id + '-panel-' + activeTab}
        aria-labelledby={id + '-tab-' + activeTab}
        className={s.stack + (showCatalog ? '' : ' ' + (accounts ? s.accountList : s.provisionList))}
      >
        {showCatalog ? (
          catalog
        ) : (
          <>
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
              <button type="button" className={s.link} onClick={() => filter('profileType', 'system')}>
                Xem tài khoản độc lập
              </button>
            )}
            {accounts ? (
              <div className={s.counts} aria-label="Lọc theo trạng thái">
                {(['', 'ACTIVE', 'INCOMPLETE', 'LOCKED'] as const).map((status) => (
                  <button
                    type="button"
                    key={status}
                    aria-pressed={(filters.status ?? '') === status}
                    onClick={() => filter('status', status)}
                  >
                    <span>{status ? statuses[status] : 'Tất cả'}</span>
                    <strong>{data ? formatCount(status ? data.counts[status] : allAccounts) : '—'}</strong>
                  </button>
                ))}
              </div>
            ) : (
              <p className={s.hint}>
                Hồ sơ chưa có tài khoản. Chọn từng hồ sơ hoặc lọc theo {isStudent ? 'lớp, khoa, khóa học' : 'đơn vị'} để
                tạo hàng loạt.
              </p>
            )}
            <FilterBar
              end={
                visibleFilters && (
                  <button className={secondary} type="button" onClick={clear}>
                    Xóa bộ lọc
                  </button>
                )
              }
            >
              <SearchBox
                className={s.search}
                label="Tìm người dùng"
                value={keyword}
                autoComplete="off"
                spellCheck={false}
                maxLength={512}
                placeholder={accounts ? 'Tên đăng nhập, họ tên hoặc mã hồ sơ…' : 'Mã hoặc họ tên…'}
                onChange={setKeyword}
              />
              {!accounts && (
                <select
                  className={k.filterSelect}
                  aria-label="Loại hồ sơ"
                  value={tab}
                  onChange={(event) => {
                    setNotice('');
                    navigate({
                      tab: event.target.value === 'staff' ? 'staff' : 'student',
                      filters: {},
                      page: 0,
                      size: q.size,
                    });
                  }}
                >
                  <option value="student">Sinh viên</option>
                  <option value="staff">Cán bộ</option>
                </select>
              )}
              <label className={k.srOnly} htmlFor={id + '-state'}>
                {select.label}
              </label>
              <select
                id={id + '-state'}
                className={k.filterSelect}
                value={filters[select.key] ?? ''}
                onChange={(e) => filter(select.key, e.target.value)}
              >
                <option value="">{select.label}</option>
                {select.values.map((value) => (
                  <option key={value} value={value}>
                    {states[value]}
                  </option>
                ))}
              </select>
              {tabFields[tab].map((field) => (
                <button
                  key={field}
                  className={secondary}
                  type="button"
                  aria-expanded={openFields.includes(field)}
                  onClick={() => {
                    if (filters[field]) {
                      filter(field, '');
                    } else {
                      setExpandedField(expandedField === field ? '' : field);
                    }
                  }}
                >
                  {filters[field] ? 'Bỏ lọc ' + idFilters[field].toLowerCase() : idFilters[field]}
                </button>
              ))}
            </FilterBar>
            {openFields.length > 0 && (
              <div className={s.advanced}>
                {openFields.map((field) => (
                  <LookupFilter
                    key={field}
                    client={client}
                    field={field}
                    value={filters[field]}
                    apply={(value) => filter(field, value)}
                  />
                ))}
              </div>
            )}
            {data && !accounts && total > 0 && (
              <div className={s.selection}>
                <label className={s.check}>
                  <input
                    type="checkbox"
                    checked={all || wholePage}
                    disabled={filterPending || all || !eligible.length}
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
                    disabled={filterPending}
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
            {data?.items.length ? (
              <>
                {accounts ? (
                  <AccountTable rows={data.items} url={url} accountId={accountId} openDetail={openDetail} />
                ) : (
                  <ProvisionTable
                    rows={data.items}
                    tab={tab}
                    all={all}
                    selected={selected}
                    filterPending={filterPending}
                    onToggle={toggleProfile}
                    onCreate={(row) => setTarget({ url, row })}
                  />
                )}
                <PaginationBar
                  page={{ ...data.page, totalElements: total, totalPages: Math.ceil(total / q.size) }}
                  pageSizeOptions={[20, 50, 100]}
                  onPageSizeChange={(size) => navigate({ ...q, size, page: 0 })}
                  onPageChange={(page) => navigate({ ...q, page })}
                />
              </>
            ) : (
              <StatePanel
                loading={!data && !error}
                empty={!!data}
                error={sourceError(error)}
                onRetry={refresh}
                emptyTitle={visibleFilters ? 'Không có người dùng phù hợp' : 'Chưa có người dùng trên trang này'}
                emptyAction={
                  q.page > 0 ? (
                    <button type="button" className={secondary} onClick={() => navigate({ ...q, page: 0 })}>
                      Về trang đầu
                    </button>
                  ) : visibleFilters ? (
                    <button className={secondary} type="button" onClick={clear}>
                      Xóa bộ lọc
                    </button>
                  ) : undefined
                }
              />
            )}
          </>
        )}
      </section>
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
