import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { apiJson } from '../../../shared/api/http';
import { AUTH_CATALOG_PATH } from '../../../shared/authz/adminPaths.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable, EditorialTabs, FilterBar, FilterChips, FilterExtras, PaginationBar, SearchBox,
  SplitWorkspace, StatePanel, StatusTag, kitStyles, type FilterChip,
} from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { isValidNumericRoleId, normalizeRbacCatalog, type AuthRbacCatalog, type AuthRoleItem } from './authAdminModel';
import styles from './AuthRbacCatalogView.module.css';

type View = 'roles' | 'functions';
type Result = { client: AuthClient; session: number; tick: number; data?: AuthRbacCatalog; error?: unknown };
const catalogCache = new WeakMap<AuthClient, Result>();

function useCatalog(client: AuthClient, visible: boolean) {
  const session = client.sessionGeneration();
  const saved = catalogCache.get(client);
  const initial = saved?.session === session ? saved : undefined;
  const [tick, setTick] = useState(initial?.tick ?? 0);
  const [result, setResult] = useState<Result | undefined>(initial);
  const previous = result?.client === client && result.session === session ? result : undefined;
  const current = previous?.tick === tick ? previous : undefined;
  useEffect(() => {
    if (!visible || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    function complete(next: Result) {
      catalogCache.set(client, next);
      setResult(next);
    }
    queueMicrotask(() => {
      if (signal.aborted) return;
      void apiJson<Record<string, unknown>>(client, AUTH_API + '/phan-quyen', { signal })
        .then(({ data }) => {
          if (!signal.aborted) complete({ client, session, tick, data: normalizeRbacCatalog(data) });
        })
        .catch((error: unknown) => {
          if (signal.aborted) return;
          const status = (error as { status?: number } | null)?.status;
          const data = status === 401 || status === 403 ? undefined : previous?.data;
          complete({ client, session, tick, data, error });
        });
    });
    return () => controller.abort();
  }, [client, current, previous, session, tick, visible]);
  return { data: previous?.data, loading: !current, error: current?.error, reload: () => setTick((n) => n + 1) };
}

function catalogRows(catalog: AuthRbacCatalog | undefined, roles: boolean) {
  if (!catalog) return [];
  const related = new Map((roles ? catalog.functions : catalog.roles).map((item) => [item.id, item]));
  const links = new Map<string, AuthRoleItem[]>();
  for (const { roleId, functionId } of catalog.roleFunctions) {
    const item = related.get(roles ? functionId : roleId);
    if (!item) continue;
    const key = roles ? roleId : functionId;
    const list = links.get(key) ?? [];
    list.push(item);
    links.set(key, list);
  }
  return (roles ? catalog.roles : catalog.functions).map((item) => ({ ...item, links: links.get(item.id) ?? [] }));
}

function nameOf(item: AuthRoleItem, role: boolean) {
  if (item.name && item.name !== item.code) return item.name;
  if (role && item.code === 'AUTH_ADMIN') return 'Quản trị tài khoản';
  if (role && item.code === 'CTSV_USER') return 'Người dùng CTSV';
  return role ? 'Vai trò chưa đặt tên' : 'Chức năng chưa đặt tên';
}

function booleanFilter(value: string | null) {
  return value === 'true' || value === 'false' ? value : '';
}

export function AuthRbacCatalogView({ client, isActive = true, currentUrl, onNavigate, onViewAccounts }: {
  client: AuthClient;
  isActive?: boolean;
  currentUrl: string;
  onViewAccounts?: (roleId: string) => void;
  onNavigate: (url: string, replace?: boolean) => void;
}) {
  const id = useId();
  const params = useMemo(() => new URL(currentUrl, window.location.origin).searchParams, [currentUrl]);
  const visible = isActive;
  const { data, loading, error, reload } = useCatalog(client, visible);
  const view: View = params.get('catalogView') === 'functions' ? 'functions' : 'roles';
  const roles = view === 'roles';
  const remembered = useRef<Partial<Record<View, URLSearchParams>>>({});
  useLayoutEffect(() => {
    if (visible) remembered.current[view] = params;
  }, [visible, view, params]);

  function navigate(next: URLSearchParams, replace: boolean) {
    const path = AUTH_CATALOG_PATH;
    onNavigate(path + (next.size ? '?' + next.toString() : ''), replace);
  }
  function switchView(next: View) {
    if (view === next) return;
    const query = new URLSearchParams(remembered.current[next]);
    query.set('catalogView', next);
    navigate(query, false);
  }
  function apply(changes: Record<string, string>) {
    const query = new URLSearchParams(params);
    query.delete('page');
    for (const [key, value] of Object.entries(changes)) {
      if (value) query.set(key, value);
      else query.delete(key);
    }
    navigate(query, true);
  }

  const keyword = (params.get('keyword') ?? '').slice(0, 128);
  const needle = keyword.trim().toLocaleLowerCase('vi-VN');
  const active = booleanFilter(params.get('active'));
  const linked = booleanFilter(params.get('linked'));
  const relation = roles ? 'functionId' : 'roleId';
  const options = roles ? data?.functions : data?.roles;
  const relationId = params.get(relation) ?? '';
  const selected = options?.find((item) => item.id === relationId);
  const rows = useMemo(() => catalogRows(data, roles), [data, roles]);
  const filtered = rows.filter((item) =>
    (!active || item.active === (active === 'true')) &&
    (!linked || (item.links.length > 0) === (linked === 'true')) &&
    (!relationId || item.links.some((entry) => entry.id === relationId)) &&
    (!needle || [item, ...item.links].some((entry) =>
      entry.name.toLocaleLowerCase('vi-VN').includes(needle) || entry.code.toLocaleLowerCase('vi-VN').includes(needle))));
  const requestedSize = Number(params.get('size'));
  const size = requestedSize === 50 || requestedSize === 100 ? requestedSize : 20;
  const totalPages = Math.ceil(filtered.length / size);
  const page = Number(params.get('page'));
  const number = Number.isSafeInteger(page) && page > 0 ? Math.min(page, Math.max(0, totalPages - 1)) : 0;
  const items = filtered.slice(number * size, (number + 1) * size);
  const chips: FilterChip[] = [];
  if (needle) chips.push({ key: 'keyword', label: keyword.trim(), onRemove: () => apply({ keyword: '' }) });
  if (active) chips.push({ key: 'active', label: active === 'true' ? 'Đang hoạt động' : 'Ngừng sử dụng',
    onRemove: () => apply({ active: '' }) });
  if (relationId) chips.push({ key: relation, label: selected ? nameOf(selected, !roles)
    : data ? 'Liên kết không còn trong danh mục' : 'Liên kết đã chọn',
    onRemove: () => apply({ [relation]: '' }) });
  const assignedLabel = roles ? 'Đã gắn chức năng' : 'Đã gán vai trò';
  const unassignedLabel = roles ? 'Chưa gắn chức năng' : 'Chưa gán vai trò';
  if (linked) chips.push({ key: 'linked', label: linked === 'true' ? assignedLabel : unassignedLabel,
    onRemove: () => apply({ linked: '' }) });
  const name = roles ? 'Vai trò' : 'Chức năng';
  const linkedTitle = roles ? 'Chức năng gắn kèm' : 'Thuộc vai trò';
  const countTitle = roles ? 'Số chức năng' : 'Số vai trò';
  const entity = name.toLocaleLowerCase('vi-VN');
  const content = (
    <section className={styles.catalog} aria-label="Tra cứu quyền đăng nhập">
      <header className={styles.header}>
        <h1>Danh mục quyền Auth</h1>
        <button type="button" className={kitStyles.btn + ' ' + kitStyles.btnSecondary} disabled={loading} onClick={reload}>
          <Icon name="refresh" size={15} /> Tải lại
        </button>
      </header>
      <EditorialTabs<View> baseId={id} ariaLabel="Danh mục vai trò và chức năng Auth" activeTab={view}
        onSelect={switchView} tabs={[
          { id: 'roles', label: 'Vai trò hệ thống', count: data?.roles.length },
          { id: 'functions', label: 'Chức năng Auth', count: data?.functions.length },
        ]} />
      <div role="tabpanel" id={id + '-panel-' + view} aria-labelledby={id + '-tab-' + view} className={styles.results}>
        <FilterBar>
          <SearchBox label="Tìm vai trò hoặc mã chức năng" value={keyword} maxLength={128}
            placeholder="Tên hoặc mã…" className={styles.search} onChange={(value) => apply({ keyword: value })} />
          <select className={kitStyles.filterSelect} aria-label="Trạng thái sử dụng" value={active}
            onChange={(event) => apply({ active: event.currentTarget.value })}>
            <option value="">Tất cả trạng thái</option>
            <option value="true">Đang hoạt động</option>
            <option value="false">Ngừng sử dụng</option>
          </select>
          <select className={kitStyles.filterSelect + ' ' + styles.relation}
            aria-label={roles ? 'Chức năng gắn kèm' : 'Vai trò sử dụng'} value={relationId}
            onChange={(event) => apply({ [relation]: event.currentTarget.value, linked: '' })}>
            <option value="">{roles ? 'Tất cả chức năng' : 'Tất cả vai trò'}</option>
            {options?.map((item) => (
              <option value={item.id} key={item.id}>{nameOf(item, !roles)}</option>
            ))}
          </select>
          <FilterExtras count={linked ? 1 : 0}>
            <select className={kitStyles.filterSelect} aria-label="Liên kết trong danh mục" value={linked}
              onChange={(event) => apply({ linked: event.currentTarget.value, [relation]: '' })}>
              <option value="">Tất cả liên kết</option>
              <option value="true">{assignedLabel}</option>
              <option value="false">{unassignedLabel}</option>
            </select>
          </FilterExtras>
        </FilterBar>
        <FilterChips chips={chips} onClear={() => apply({ keyword: '', active: '', linked: '', [relation]: '' })} />
        <StatePanel loading={loading && !data} error={error} onRetry={reload}
          empty={!loading && !error && !items.length}
          emptyTitle={chips.length ? 'Không tìm thấy ' + entity + ' phù hợp' : 'Chưa có ' + entity + ' nào'}
          emptyMessage={chips.length ? 'Đổi từ khóa hoặc bỏ bớt điều kiện lọc để tìm lại.' : undefined} />
        {items.length > 0 && (
          <>
            <DataTable ariaLabel={roles ? 'Danh sách vai trò đăng nhập' : 'Danh sách chức năng Auth'} busy={loading}>
              <thead>
                <tr>
                  <th scope="col">{name}</th>
                  <th scope="col">{countTitle}</th>
                  <th scope="col">{linkedTitle}</th>
                  <th scope="col">Trạng thái</th>
                  {roles && onViewAccounts && <th scope="col">Tài khoản</th>}
                </tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr key={item.id || item.code}>
                    <td data-label={name}>
                      <strong>{nameOf(item, roles)}</strong>
                      {!roles && <code translate="no" className={styles.code}>{item.code}</code>}
                    </td>
                    <td data-label={countTitle}>{item.links.length.toLocaleString('vi-VN')}</td>
                    <td data-label={linkedTitle} className={styles.relationships}>
                      {item.links.length ? (
                        <ul className={styles.links}>
                          {item.links.map((link) => (
                            <li key={link.id || link.code}>
                              {nameOf(link, !roles)}
                              {roles && <code translate="no" className={styles.code}>{link.code}</code>}
                              {!link.active && <span className={styles.muted}> · Ngừng sử dụng</span>}
                            </li>
                          ))}
                        </ul>
                      ) : <span className={styles.muted}>{unassignedLabel}</span>}
                    </td>
                    <td data-label="Trạng thái">
                      <StatusTag tone={item.active ? 'ok' : 'muted'} label={item.active ? 'Đang hoạt động' : 'Ngừng sử dụng'} />
                    </td>
                    {roles && onViewAccounts && (
                      <td data-label="Tài khoản">
                        {isValidNumericRoleId(item.id) ? (
                          <button type="button" className={kitStyles.rowTriggerBtn + ' ' + styles.viewAccounts}
                            aria-label={'Xem tài khoản có vai trò ' + nameOf(item, true)}
                            onClick={() => onViewAccounts(item.id)}>Xem tài khoản</button>
                        ) : 'Chưa xác định'}
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </DataTable>
            <PaginationBar page={{ number, size, totalElements: filtered.length, totalPages }}
              pageSizeOptions={[20, 50, 100]} onPageSizeChange={(next) => apply({ size: String(next) })}
              onPageChange={(next) => apply({ page: next ? String(next) : '' })} />
          </>
        )}
      </div>
    </section>
  );
  return <SplitWorkspace>{content}</SplitWorkspace>;
}
