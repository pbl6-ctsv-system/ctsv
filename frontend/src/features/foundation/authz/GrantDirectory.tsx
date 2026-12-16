import { useEffect, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  DataTable, FilterBar, FilterChips, FilterExtras, PaginationBar, SearchBox, StatePanel, StatusTag, kitStyles,
} from '../../../shared/ui/kit';
import { UserPicker } from './AuthzAdminComponents';
import type { AdminLocation } from './adminLocation';
import { listGrants } from './authzAdminApi';
import { displayIdentityName, formatViDateTime, GRANT_STATUS_LABELS, moduleLabel } from './authzAdminModel';
import type { GrantSummaryResponse, IdentitySummaryResponse, SharedAuthzCatalog } from './authzAdminTypes';
import { GrantFilters } from './GrantFilters';
import { useDirectoryFilters, useDirectoryPage } from './useDirectoryPage';
import styles from './AuthzAdminEditorial.module.css';
import directoryStyles from './DirectoryFilters.module.css';

export function GrantDirectory({
  client, location, catalog, onRequestCatalog, version, isActive, selectedGrantId, selectedUserId,
  onGrant, onPerson, onOpenUsers, linked, filterUserId, filterUser, onPick, viewControl,
}: {
  client: AuthClient;
  location: AdminLocation;
  viewControl: ReactNode;
  catalog: SharedAuthzCatalog;
  onRequestCatalog: () => void;
  version: number;
  isActive: boolean;
  selectedGrantId: string;
  selectedUserId: string;
  onGrant: (grant: GrantSummaryResponse) => void;
  onPerson: (id: string) => void;
  onOpenUsers?: () => void;
  linked: boolean;
  filterUserId?: string;
  filterUser: IdentitySummaryResponse | null;
  onPick: (user: IdentitySummaryResponse | null) => void;
}) {
  const { params } = location;
  const filters = useDirectoryFilters(location, isActive);
  const { keyword, page, size, apply } = filters;
  const roleCode = params.get('roleCode') || undefined;
  const moduleCode = params.get('moduleCode') || undefined;
  const requestedProfile = params.get('profileType');
  const profileType = requestedProfile === 'staff' || requestedProfile === 'student' ? requestedProfile : undefined;
  const raw = params.get('status');
  const status = raw === 'all' ? undefined : raw === 'SCHEDULED' || raw === 'ENDED' ? raw : 'ACTIVE';
  const query = { userId: filterUserId, roleCode, moduleCode, status, profileType, keyword: keyword || undefined, page, size };
  const { data, error, loading, retry } = useDirectoryPage(client, isActive && !filters.pending,
    [query, version], (signal) => listGrants(client, query, signal), !!onOpenUsers);
  const busy = loading || filters.pending || !!error;

  useEffect(() => {
    if (isActive && !busy && data && page > 0 && page >= data.page.totalPages) {
      location.update({ page: Math.max(0, data.page.totalPages - 1) });
    }
  }, [busy, data, isActive, location, page]);

  const chips = [];
  if (keyword) chips.push({ key: 'keyword', label: keyword, onRemove: () => apply({ keyword: null }) });
  if (profileType) chips.push({ key: 'profile', label: profileType === 'staff' ? 'Cán bộ' : 'Sinh viên',
    onRemove: () => apply({ profileType: null }) });
  if (status) chips.push({ key: 'status', label: GRANT_STATUS_LABELS[status], onRemove: () => apply({ status: 'all' }) });
  if (roleCode) chips.push({ key: 'role', label: catalog.roles.find((r) => r.roleCode === roleCode)?.name ?? 'Vai trò đã chọn',
    onRemove: () => apply({ roleCode: null }) });
  if (moduleCode) chips.push({ key: 'module', label: moduleLabel(moduleCode), onRemove: () => apply({ moduleCode: null }) });
  if (filterUserId) chips.push({ key: 'person', label: displayIdentityName(filterUser?.fullName, filterUser?.email, filterUserId),
    onRemove: () => apply({ userId: null, filterUser: null }) });
  return (
    <>
      <div className={directoryStyles.filters}>
        <FilterBar end={viewControl}>
          <SearchBox label="Tìm nhanh cán bộ" value={filters.draft} placeholder="Tìm theo họ tên…"
            className={directoryStyles.search} onChange={filters.setDraft} maxLength={256} />
          <select className={kitStyles.filterSelect} aria-label="Trạng thái lượt cấp" value={status ?? 'all'}
            onChange={(event) => apply({ status: event.currentTarget.value })}>
            <option value="all">Tất cả</option>
            <option value="ACTIVE">Đang hiệu lực</option>
            <option value="SCHEDULED">Hẹn giờ</option>
            <option value="ENDED">Đã kết thúc</option>
          </select>
          <GrantFilters fields="role" role={roleCode ?? ''} module={moduleCode ?? ''} catalog={catalog}
            onRequestCatalog={onRequestCatalog}
            onChange={(roleCode, moduleCode) => apply({ roleCode, moduleCode })} />
          <select aria-label="Loại hồ sơ" className={kitStyles.filterSelect} value={profileType ?? 'all'}
            onChange={(event) => apply({ profileType: event.currentTarget.value })}>
            <option value="all">Tất cả hồ sơ</option>
            <option value="staff">Cán bộ</option>
            <option value="student">Sinh viên</option>
          </select>
          <div className={directoryStyles.options} title="Lọc chi tiết">
          <FilterExtras label="Lọc chi tiết" count={[moduleCode, filterUserId].filter(Boolean).length}>
            <GrantFilters fields="module" role={roleCode ?? ''} module={moduleCode ?? ''} catalog={catalog}
              onRequestCatalog={onRequestCatalog}
              onChange={(roleCode, moduleCode) => apply({ roleCode, moduleCode })} />
            {!linked && (
              <div className={styles.personFilter}>
                <UserPicker client={client} label="Lọc theo người dùng" compact selected={filterUser}
                  onSelect={(person) => {
                    onPick(person);
                    apply({ filterUser: person?.userId });
                  }}
                  onOpenIdentityDirectory={onOpenUsers} />
              </div>
            )}
          </FilterExtras>
          </div>
        </FilterBar>
      </div>
      <FilterChips chips={chips} onClear={() => apply({ status: 'all', keyword: null, roleCode: null,
        moduleCode: null, profileType: null, filterUser: null, userId: null })} />
      {filterUser && (
        <div className={styles.advancedToggleRow}>
          {filterUser.active ? null : <StatusTag tone="err" label="Danh tính CTSV đã khóa" />}
          <button type="button" className={kitStyles.rowTriggerBtn} onClick={() => onPerson(filterUser.userId)}>
            Xem quyền trực tiếp
          </button>
        </div>
      )}
      <StatePanel loading={loading && !data?.items.length} error={error} onRetry={retry}
        empty={!busy && data?.items.length === 0}
        emptyTitle={chips.length ? 'Chưa có bản cấp quyền phù hợp' : 'Chưa có bản cấp quyền nào'}
        emptyMessage={chips.length ? 'Đổi từ khóa hoặc bỏ bớt điều kiện lọc để tìm lại.'
          : 'Chọn “Cấp quyền mới” để cấp vai trò trực tiếp.'} />
      {data && data.items.length > 0 && (
        <>
          <DataTable ariaLabel="Danh sách bản cấp quyền cố định toàn trường" busy={busy}>
            <thead>
              <tr>
                <th scope="col">Người dùng</th>
                <th scope="col">Vai trò và phân hệ</th>
                <th scope="col">Thời hạn hiệu lực</th>
                <th scope="col">Trạng thái</th>
                <th scope="col" className={kitStyles.textRight}>Ngoại lệ</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((grant) => {
                const name = displayIdentityName(grant.fullName, grant.email, grant.userId);
                const person = selectedUserId === grant.userId;
                const selected = selectedGrantId === grant.grantId;
                return (
                  <tr key={grant.grantId} className={[kitStyles.tableRowInteractive,
                    selected || person ? kitStyles.tableRowSelected : ''].join(' ')}
                    onClick={() => { if (!busy) onGrant(grant); }}>
                    <td data-label="Người dùng">
                      <div className={styles.cellStack}>
                        <button type="button" className={kitStyles.rowTriggerBtn} disabled={busy}
                          aria-expanded={person} onClick={(event) => { event.stopPropagation(); onPerson(grant.userId); }}>
                          {name}
                        </button>
                        {grant.email && grant.email !== name && (
                          <span className={styles.cellSubMono} translate="no">{grant.email}</span>
                        )}
                      </div>
                    </td>
                    <td data-label="Vai trò và phân hệ">
                      <div className={styles.cellStack}>
                        <button type="button" className={kitStyles.rowTriggerBtn} disabled={busy}
                          aria-expanded={selected} onClick={(event) => { event.stopPropagation(); onGrant(grant); }}>
                          {grant.roleName}
                        </button>
                        <span className={styles.cellSub}>{moduleLabel(grant.moduleCode)}</span>
                      </div>
                    </td>
                    <td data-label="Hiệu lực">
                      <div className={styles.cellStack}>
                        <span className={styles.periodCell}>Từ {formatViDateTime(grant.effectiveFrom)}</span>
                        <span className={styles.cellSub}>{grant.effectiveTo
                          ? 'Đến ' + formatViDateTime(grant.effectiveTo) : 'Không thời hạn'}</span>
                      </div>
                    </td>
                    <td data-label="Trạng thái">
                      <StatusTag tone={grant.grantStatus === 'ACTIVE' ? 'ok' : grant.grantStatus === 'SCHEDULED' ? 'warn' : 'muted'}
                        label={GRANT_STATUS_LABELS[grant.grantStatus] ?? 'Chưa rõ trạng thái'} />
                    </td>
                    <td data-label="Ngoại lệ" className={kitStyles.textRight}>
                      {grant.deniedCount > 0
                        ? <span className={styles.denyCount}>−{grant.deniedCount.toLocaleString('vi-VN')} quyền</span>
                        : <span className={styles.defaultCount}>Theo mẫu</span>}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>
          <PaginationBar page={data.page} disabled={busy} pageSizeOptions={[20, 50, 100]}
            onPageSizeChange={filters.onPageSizeChange} onPageChange={filters.onPageChange} />
        </>
      )}
    </>
  );
}
