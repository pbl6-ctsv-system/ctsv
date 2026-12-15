import { useEffect, useState } from 'react';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { DataTable, FilterBar, PaginationBar, SearchBox, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import { listIdentities } from './authzAdminApi';
import { displayIdentityName } from './authzAdminModel';
import type { IdentitySummaryResponse, PageResponse } from './authzAdminTypes';
import styles from './AuthzAdminEditorial.module.css';

export function PeopleTable({ people, selectedUserId, onSelect }: {
  people: IdentitySummaryResponse[];
  selectedUserId: string;
  onSelect: (userId: string) => void;
}) {
  return (
    <DataTable ariaLabel="Danh sách người dùng phân quyền">
      <thead>
        <tr>
          <th scope="col">Người dùng</th>
          <th scope="col">Danh tính CTSV</th>
          <th scope="col">Thao tác</th>
        </tr>
      </thead>
      <tbody>
        {people.map((person) => {
          const name = displayIdentityName(person.fullName, person.email, person.userId);
          const profile = person.staffId && person.studentId ? 'Cán bộ · Sinh viên'
            : person.staffId ? 'Cán bộ' : person.studentId ? 'Sinh viên' : '';
          const selected = person.userId === selectedUserId;
          return (
            <tr key={person.userId} className={selected ? kitStyles.tableRowSelected : undefined}>
              <td data-label="Người dùng">
                <div className={styles.cellStack}>
                  <button type="button" className={kitStyles.rowTriggerBtn} aria-expanded={selected}
                    onClick={() => onSelect(person.userId)}>{name}</button>
                  {profile && <span className={styles.cellSub}>{profile}</span>}
                  {person.email && person.email !== name && (
                    <span className={styles.cellSubMono} translate="no">{person.email}</span>
                  )}
                  {person.fullName && !person.email && (
                    <span className={styles.cellSub}>Danh tính #{person.userId}</span>
                  )}
                </div>
              </td>
              <td data-label="Danh tính CTSV">
                <StatusTag tone={person.active ? 'ok' : 'err'} label={person.active ? 'Đang hoạt động' : 'Đã khóa'} />
              </td>
              <td data-label="Thao tác">
                <button type="button" className={kitStyles.rowTriggerBtn} aria-expanded={selected}
                  onClick={() => onSelect(person.userId)}>Xem quyền</button>
              </td>
            </tr>
          );
        })}
      </tbody>
    </DataTable>
  );
}

export function PeopleDirectory({ client, isActive, selectedUserId, onSelect }: {
  client: AuthClient;
  isActive: boolean;
  selectedUserId: string;
  onSelect: (userId: string) => void;
}) {
  const [keyword, setKeyword] = useState('');
  const term = keyword.trim();
  const query = useDebouncedValue(term, 300);
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const requestKey = JSON.stringify([query, page, retry]);
  const [result, setResult] = useState<{
    client: AuthClient;
    key: string;
    data?: PageResponse<IdentitySummaryResponse>;
    error?: unknown;
  }>();
  const current = term === query && result?.client === client && result.key === requestKey ? result : undefined;
  const hasResult = current != null;

  useEffect(() => {
    if (!isActive || term !== query || hasResult) {
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void listIdentities(client, { keyword: query || undefined, page, size: 20 }, signal)
        .then((data) => {
          if (!signal.aborted) setResult({ client, key: requestKey, data });
        })
        .catch((error: unknown) => {
          if (!signal.aborted) setResult({ client, key: requestKey, error });
        });
    });
    return () => controller.abort();
  }, [client, isActive, term, query, page, requestKey, hasResult]);

  function changeKeyword(nextKeyword: string) {
    setPage(0);
    setKeyword(nextKeyword);
  }

  return (
    <>
      <FilterBar>
        <SearchBox label="Tìm người dùng" value={keyword} placeholder="Tìm theo họ tên…"
          onChange={changeKeyword} maxLength={256} className={styles.searchBoxGrants} />
      </FilterBar>
      <StatePanel loading={!current} error={current?.error} onRetry={() => setRetry((n) => n + 1)}
        empty={current?.data?.items.length === 0}
        emptyTitle={query ? 'Không tìm thấy người dùng phù hợp' : 'Chưa có danh tính CTSV'}
        emptyAction={query && (
          <button type="button" className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            onClick={() => changeKeyword('')}>Xóa tìm kiếm</button>
        )} />
      {current?.data && current.data.items.length > 0 && (
        <>
          <PeopleTable people={current.data.items} selectedUserId={selectedUserId} onSelect={onSelect} />
          <PaginationBar page={current.data.page} onPageChange={setPage} />
        </>
      )}
    </>
  );
}
