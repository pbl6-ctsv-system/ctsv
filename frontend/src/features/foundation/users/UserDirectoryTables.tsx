import { DataTable, kitStyles as k, StatusTag } from '../../../shared/ui/kit';
import { reasonText, states, statuses, tabSelect, tones, type ProfileTab, type Row } from './userAdminModel';
import s from './UserAdmin.module.css';

function Issues({ row }: { row: Row }) {
  return row.issues?.map((code) => (
    <div className={s.problem} key={code}>
      {reasonText(code)}
    </div>
  ));
}

function profileLabel(row: Row) {
  if (row.rootAdmin) {
    return 'Quản trị Auth gốc';
  }
  if (!row.profileTypes || row.issues?.includes('LINK_CONFLICT')) {
    return undefined;
  }
  return row.profileTypes.map((type) => states[type]).join(' · ') || 'Độc lập';
}

export function AccountTable({
  rows,
  url,
  accountId,
  openDetail,
  busy,
}: {
  rows: Row[];
  url: string;
  accountId?: string | null;
  openDetail: (uuid: string) => void;
  busy: boolean;
}) {
  return (
    <DataTable ariaLabel="Danh sách tài khoản" busy={busy}>
      <thead>
        <tr>
          <th scope="col">Người dùng</th>
          <th scope="col">Hồ sơ liên kết</th>
          <th scope="col">Trạng thái</th>
          <th scope="col">Thao tác</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => {
          const uuid = row.accountId;
          const expanded = !!uuid && accountId === uuid;
          const label = row.allowedActions.includes('completeAccount') ? 'Hoàn tất…' : 'Chi tiết';
          const name = row.rootAdmin || row.fullName === row.username ? undefined : row.fullName;
          const profile = profileLabel(row);
          return (
            <tr
              key={uuid ?? row.username}
              className={uuid ? k.tableRowInteractive + (expanded ? ' ' + k.tableRowSelected : '') : undefined}
              onClick={uuid && !busy ? () => openDetail(uuid) : undefined}
            >
              <td data-label="Người dùng">
                <div className={s.accountPerson}>
                  {name && <strong>{name}</strong>}
                  <div className={name ? s.accountMeta : undefined}>
                    {uuid ? (
                      <button
                        type="button"
                        translate="no"
                        disabled={busy}
                        className={k.rowTriggerBtn}
                        aria-expanded={expanded}
                        onClick={(event) => {
                          event.stopPropagation();
                          openDetail(uuid);
                        }}
                      >
                        {row.username}
                      </button>
                    ) : (
                      <span translate="no">{row.username || '—'}</span>
                    )}
                  </div>
                </div>
              </td>
              <td data-label="Hồ sơ liên kết">{profile ?? (row.issues?.includes('LINK_CONFLICT') ? 'Cần đối chiếu' : '—')}</td>
              <td data-label="Trạng thái">
                <StatusTag tone={tones[row.status]} label={statuses[row.status]} />
                <Issues row={row} />
              </td>
              <td data-label="Thao tác">
                {uuid ? (
                  <a
                    className={s.link}
                    href={busy ? undefined : url + '&accountId=' + encodeURIComponent(uuid)}
                    aria-disabled={busy || undefined}
                    aria-expanded={expanded}
                    onClick={(event) => {
                      event.stopPropagation();
                      if (busy) return;
                      if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
                        event.preventDefault();
                        openDetail(uuid);
                      }
                    }}
                  >
                    {expanded ? 'Đóng chi tiết' : label}
                  </a>
                ) : (
                  '—'
                )}
              </td>
            </tr>
          );
        })}
      </tbody>
    </DataTable>
  );
}

export function ProvisionTable({
  rows,
  tab,
  all,
  selected,
  filterPending,
  onToggle,
  onCreate,
}: {
  rows: Row[];
  tab: ProfileTab;
  all: boolean;
  selected: string[];
  filterPending: boolean;
  onToggle: (id: string) => void;
  onCreate: (row: Row) => void;
}) {
  const student = tab === 'student';
  const groupLabel = student ? 'Lớp · Khoa · Khóa học' : 'Đơn vị';
  return (
    <DataTable ariaLabel="Hồ sơ chưa có tài khoản" busy={filterPending}>
      <thead>
        <tr>
          <th scope="col">Chọn</th>
          <th scope="col">Hồ sơ</th>
          <th scope="col">{groupLabel}</th>
          <th scope="col">{tabSelect[tab].label}</th>
          <th scope="col">Điều kiện tạo</th>
          <th scope="col">Thao tác</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => {
          const { profileId, code } = row;
          const canCreate = !row.rootAdmin && row.status === 'NO_ACCOUNT' && row.allowedActions.includes('create');
          const eligible = !!row.eligibleForBatch && !row.rootAdmin && !!profileId;
          const checked = eligible && (all || selected.includes(profileId));
          const group = student
            ? [row.className, row.facultyName, row.cohortName].filter(Boolean).join(' · ')
            : row.unitName;
          return (
            <tr key={profileId} className={checked ? s.selected : undefined}>
              <td data-label="Chọn">
                {eligible && (
                  <label className={s.check}>
                    <input
                      type="checkbox"
                      aria-label={'Chọn ' + code}
                      checked={checked}
                      disabled={all || filterPending}
                      onChange={() => onToggle(profileId)}
                    />
                  </label>
                )}
              </td>
              <td data-label="Hồ sơ">
                <div className={s.accountPerson}>
                  <strong>{row.fullName || '—'}</strong>
                  <span className={k.mono} translate="no">{code || '—'}</span>
                </div>
              </td>
              <td data-label={groupLabel}>{group || '—'}</td>
              <td data-label="Tình trạng">{states[row.studyStatus ?? row.employmentStatus ?? ''] || '—'}</td>
              <td data-label="Điều kiện tạo">
                {eligible ? (
                  <StatusTag tone="ok" label="Đủ điều kiện" />
                ) : (
                  <StatusTag tone="warn" label={canCreate ? 'Xem xét riêng' : 'Chưa đủ điều kiện'} />
                )}
                <Issues row={row} />
              </td>
              <td data-label="Thao tác">
                {canCreate ? (
                  <button type="button" className={s.link} disabled={filterPending} onClick={() => onCreate(row)}>
                    Tạo tài khoản…
                  </button>
                ) : (
                  '—'
                )}
              </td>
            </tr>
          );
        })}
      </tbody>
    </DataTable>
  );
}
