import { useEffect, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  DataTable, FilterBar, FilterChips, PaginationBar, SearchBox, StatePanel, StatusTag, kitStyles,
} from '../../../shared/ui/kit';
import type { AdminLocation } from './adminLocation';
import { listIdentities } from './authzAdminApi';
import { displayIdentityName, moduleLabel, moduleShortLabel } from './authzAdminModel';
import type { IdentitySummaryResponse, SharedAuthzCatalog } from './authzAdminTypes';
import { GrantFilters } from './GrantFilters';
import { useDirectoryFilters, useDirectoryPage } from './useDirectoryPage';
import styles from './AuthzAdminEditorial.module.css';
import directoryStyles from './DirectoryFilters.module.css';

function GrantedRoles({ grants }: { grants: IdentitySummaryResponse['activeGrants'] }) {
  if (!grants) return <span className={styles.cellSub}>Chưa có thông tin</span>;
  if (grants.length === 0) return <span className={styles.cellSub}>Chưa cấp vai trò</span>;
  const roles = new Map<string, { name: string; modules: Set<string> }>();
  for (const grant of grants) {
    const role = roles.get(grant.roleCode) ?? { name: grant.roleName, modules: new Set<string>() };
    role.modules.add(moduleShortLabel(grant.moduleCode));
    roles.set(grant.roleCode, role);
  }
  return (
    <ul className={directoryStyles.grantedRoles}>
      {[...roles].map(([code, role]) => (
        <li key={code}>
          <span>{role.name}</span>
          <span className={styles.cellSub}>{[...role.modules].join(' · ')}</span>
        </li>
      ))}
    </ul>
  );
}

export function PeopleTable({ people, selectedUserId, onSelect, busy = false }: {
  people: IdentitySummaryResponse[];
  selectedUserId: string;
  onSelect: (userId: string) => void;
  busy?: boolean;
}) {
  return (
    <div className={directoryStyles.peopleTable}>
      <DataTable ariaLabel="Danh sách người dùng phân quyền" busy={busy}>
        <thead>
          <tr>
            <th scope="col">Người dùng</th>
            <th scope="col">Hồ sơ liên kết</th>
            <th scope="col">Vai trò đang được cấp</th>
            <th scope="col">Danh tính CTSV</th>
            <th scope="col">Thao tác</th>
          </tr>
        </thead>
        <tbody>
          {people.map((person) => {
            const name = displayIdentityName(person.fullName, person.email, person.userId);
            const profile = person.staffId && person.studentId ? 'Cán bộ · Sinh viên'
              : person.staffId ? 'Cán bộ' : person.studentId ? 'Sinh viên' : 'Chưa liên kết';
            const selected = person.userId === selectedUserId;
            return (
              <tr key={person.userId} className={selected ? kitStyles.tableRowSelected : undefined}>
                <td data-label="Người dùng">
                  <div className={styles.cellStack}>
                    <button type="button" className={kitStyles.rowTriggerBtn} disabled={busy}
                      aria-expanded={selected} onClick={() => onSelect(person.userId)}>{name}</button>
                    {person.email && person.email !== name && (
                      <span className={styles.cellSubMono} translate="no">{person.email}</span>
                    )}
                    {person.fullName && !person.email && (
                      <span className={styles.cellSub}>Danh tính <span translate="no">#{person.userId}</span></span>
                    )}
                  </div>
                </td>
                <td data-label="Hồ sơ liên kết">{profile}</td>
                <td data-label="Vai trò đang được cấp"><GrantedRoles grants={person.activeGrants} /></td>
                <td data-label="Danh tính CTSV">
                  <StatusTag tone={person.active ? 'ok' : 'err'} label={person.active ? 'Đang hoạt động' : 'Đã khóa'} />
                </td>
                <td data-label="Thao tác">
                  <button type="button" className={kitStyles.rowTriggerBtn} disabled={busy} aria-expanded={selected}
                    onClick={() => onSelect(person.userId)}>Xem quyền</button>
                </td>
              </tr>
            );
          })}
        </tbody>
      </DataTable>
    </div>
  );
}

export function PeopleDirectory({ client, location, catalog, onRequestCatalog, version, canManageUsers, isActive, selectedUserId, onSelect, viewControl }: {
  client: AuthClient;
  location: AdminLocation;
  viewControl: ReactNode;
  catalog: SharedAuthzCatalog;
  onRequestCatalog: () => void;
  version: number;
  canManageUsers: boolean;
  isActive: boolean;
  selectedUserId: string;
  onSelect: (userId: string) => void;
}) {
  const { params } = location;
  const filters = useDirectoryFilters(location, isActive);
  const { keyword, page, size, apply } = filters;
  const profile = params.get('profileType');
  const profileType = profile === 'all' ? undefined : profile === 'student' ? 'student' : 'staff';
  const grantRoleCode = params.get('grantRoleCode') || undefined;
  const grantModuleCode = params.get('grantModuleCode') || undefined;
  const query = { keyword: keyword || undefined, profileType, grantRoleCode, grantModuleCode, page, size };
  const { data, error, loading, retry } = useDirectoryPage(client, isActive && !filters.pending,
    [query, version], (signal) => listIdentities(client, query, signal), canManageUsers);
  const busy = loading || filters.pending;
  useEffect(() => {
    if (isActive && (params.has('active') || params.has('hasActiveGrant'))) {
      location.update({ active: null, hasActiveGrant: null });
    }
  }, [isActive, location, params]);
  const role = catalog.roles.find((item) => item.roleCode === grantRoleCode);
  useEffect(() => {
    if (isActive && !busy && !error && data && page > 0 && page >= data.page.totalPages) {
      location.update({ page: Math.max(0, data.page.totalPages - 1) });
    }
  }, [busy, data, error, isActive, location, page]);

  const chips = [];
  if (keyword) chips.push({ key: 'keyword', label: keyword, onRemove: () => apply({ keyword: null }) });
  if (profileType) chips.push({ key: 'profile', label: profileType === 'staff' ? 'Cán bộ' : 'Sinh viên',
    onRemove: () => apply({ profileType: 'all' }) });
  if (grantRoleCode) chips.push({ key: 'role', label: role?.name ?? 'Vai trò đã chọn',
    onRemove: () => apply({ grantRoleCode: null }) });
  if (grantModuleCode) chips.push({ key: 'module', label: moduleLabel(grantModuleCode),
    onRemove: () => apply({ grantModuleCode: null }) });
  const clear = () => apply({ keyword: null, profileType: 'all', active: null, grantRoleCode: null,
    grantModuleCode: null, hasActiveGrant: null });
  return (
    <>
      <div className={directoryStyles.filters}>
        <FilterBar end={viewControl}>
          <SearchBox label="Tìm người dùng" value={filters.draft} placeholder="Tìm theo họ tên…"
            onChange={filters.setDraft} maxLength={256} className={directoryStyles.search} />
          <GrantFilters catalog={catalog} byPerson role={grantRoleCode ?? ''} module={grantModuleCode ?? ''}
            onRequestCatalog={onRequestCatalog}
            onChange={(role, module) => apply({ grantRoleCode: role, grantModuleCode: module })} />
          <select className={kitStyles.filterSelect} aria-label="Loại hồ sơ" value={profileType ?? 'all'}
              onChange={(event) => apply({ profileType: event.currentTarget.value })}>
              <option value="all">Tất cả hồ sơ</option>
              <option value="staff">Cán bộ</option>
              <option value="student">Sinh viên</option>
          </select>
        </FilterBar>
      </div>
      <FilterChips chips={chips} onClear={clear} />
      <StatePanel loading={busy && !data?.items.length} error={error} onRetry={retry}
        empty={!busy && !error && data?.items.length === 0}
        emptyTitle={chips.length ? 'Không tìm thấy người dùng phù hợp' : 'Chưa có danh tính CTSV'}
        emptyMessage={chips.length ? 'Đổi từ khóa hoặc bỏ bớt điều kiện lọc để tìm lại.' : undefined} />
      {data && data.items.length > 0 && (
        <>
          <PeopleTable people={data.items} busy={busy || !!error} selectedUserId={selectedUserId} onSelect={onSelect} />
          <PaginationBar page={data.page} disabled={busy || !!error} pageSizeOptions={[20, 50, 100]}
            onPageSizeChange={filters.onPageSizeChange} onPageChange={filters.onPageChange} />
        </>
      )}
    </>
  );
}
