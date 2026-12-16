import { useCallback, useLayoutEffect, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { DataTable, PaginationBar, StatePanel, StatusTag, kitStyles as k } from '../../../shared/ui/kit';
import { AuditFilters } from './AuditFilters';
import { AuditInspector } from './AuditInspector';
import type { AdminLocation } from './adminLocation';
import { auditActionLabel, auditActionTone, auditActorLabel, auditSubject } from './authzAdminModel';
import { useAuditLog } from './useAuditLog';
import s from './AuthzAdminEditorial.module.css';
import styles from './AuditTab.module.css';

const tones = { create: 'ok', danger: 'err', update: 'info' } as const;
const dateFormat = new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
const timeFormat = new Intl.DateTimeFormat('vi-VN', { hour: '2-digit', minute: '2-digit', second: '2-digit' });

export function AuditTab({
  client, location, isActive, canManageUsers, auditVersion, onNavigate, onShowGrant,
  onHeaderActionsChange, onInspectorChange,
}: {
  client: AuthClient;
  location: AdminLocation;
  canManageUsers: boolean;
  isActive: boolean;
  auditVersion: number;
  onNavigate: (href: string) => void;
  onShowGrant: (grantId: string) => void;
  onHeaderActionsChange: (node: ReactNode) => void;
  onInspectorChange: (node: ReactNode) => void;
}) {
  const filters = useAuditLog(client, location, isActive, canManageUsers, auditVersion);
  const { loading, validation, data, error, reload, filtered } = filters;
  const { params, update } = location;
  const rows = data?.items ?? [];
  const blocked = Boolean(loading || error || validation);
  const selected = blocked ? undefined : rows.find((row) => row.id === params.get('auditId'));
  const close = useCallback(() => update({ auditId: null }, true), [update]);
  const select = (id: string) => {
    if (blocked) return;
    if (id === selected?.id) close();
    else update({ auditId: id }, true);
  };

  useLayoutEffect(() => {
    if (!isActive) return;
    onHeaderActionsChange(
      <button type="button" className={k.btn + ' ' + k.btnSecondary}
        disabled={loading || Boolean(validation)} onClick={reload}>
        <Icon name="refresh" size={14} /> Tải lại
      </button>,
    );
    return () => onHeaderActionsChange(null);
  }, [isActive, onHeaderActionsChange, loading, validation, reload]);

  useLayoutEffect(() => {
    if (!isActive || !selected) return;
    onInspectorChange(
      <AuditInspector entry={selected} canManageUsers={canManageUsers} onClose={close}
        onShowGrant={onShowGrant} onNavigate={onNavigate} />,
    );
    return () => onInspectorChange(null);
  }, [isActive, selected, canManageUsers, close, onInspectorChange, onNavigate, onShowGrant]);

  return (
    <>
      <AuditFilters client={client} filters={filters} update={update} />
      {!validation && (
        <StatePanel
          loading={loading && rows.length === 0}
          error={error}
          empty={!loading && !error && rows.length === 0}
          emptyTitle={filtered ? 'Không có bản ghi nhật ký phù hợp' : 'Chưa có nhật ký phân quyền'}
          emptyMessage={filtered ? 'Hãy đổi từ khóa hoặc khoảng thời gian tra cứu.'
            : 'Chưa ghi nhận thay đổi về quyền hoặc hồ sơ CTSV trong 90 ngày gần nhất.'}
          onRetry={reload}
        />
      )}

      {data && rows.length > 0 && (
        <>
          <DataTable ariaLabel="Danh sách nhật ký phân quyền" busy={loading}>
            <thead>
              <tr>
                <th scope="col">Thời điểm</th>
                <th scope="col">Người thực hiện</th>
                <th scope="col">Hành động</th>
                <th scope="col">Đối tượng</th>
                <th scope="col">Lý do</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((entry) => {
                const current = entry.id === selected?.id;
                const date = new Date(entry.createdAt);
                return (
                  <tr key={entry.id}
                    className={k.tableRowInteractive + (current ? ' ' + k.tableRowSelected : '')}
                    onClick={(event) => {
                      if (blocked) return;
                      event.currentTarget.querySelector('button')?.focus({ preventScroll: true });
                      select(entry.id);
                    }}>
                    <td data-label="Thời điểm" className={s.periodCell}>
                      <time dateTime={entry.createdAt} className={styles.time}>
                        {dateFormat.format(date)} <span>{timeFormat.format(date)}</span>
                      </time>
                    </td>
                    <td data-label="Người thực hiện" className={styles.actor}>{auditActorLabel(entry)}</td>
                    <td data-label="Hành động">
                      <StatusTag tone={tones[auditActionTone(entry.action, entry.afterSnapshot)]}
                        label={auditActionLabel(entry.action)} />
                    </td>
                    <td data-label="Đối tượng">
                      <button type="button" className={k.rowTriggerBtn} translate="no"
                        disabled={blocked} aria-expanded={current}>
                        {auditSubject(entry)}
                      </button>
                    </td>
                    <td data-label="Lý do">
                      <span className={s.reasonPreview}>{entry.reason || '—'}</span>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>
          <PaginationBar page={data.page} disabled={blocked} pageSizeOptions={[20, 50, 100]}
            onPageSizeChange={(size) => update({ size: size === 20 ? null : size, page: null, auditId: null })}
            onPageChange={(page) => update({ page: page || null, auditId: null })} />
        </>
      )}
    </>
  );
}
