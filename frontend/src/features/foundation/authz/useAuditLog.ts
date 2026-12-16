import { useCallback, useLayoutEffect, useMemo, useState } from 'react';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { pageNumber, pageSize, type AdminLocation } from './adminLocation';
import { listAuditLogs } from './authzAdminApi';
import {
  AUDIT_ACTION_LABELS, AUDIT_TARGET_LABELS, isAuthzUserId, toLocalDateTimeInput,
  toUtcIso, validateAuditWindow,
} from './authzAdminModel';
import { useDirectoryPage } from './useDirectoryPage';

export const AUDIT_RANGES = [
  { value: '1', label: '24 giờ' }, { value: '7', label: '7 ngày' },
  { value: '30', label: '30 ngày' }, { value: '90', label: '90 ngày' },
];

export function useAuditLog(
  client: AuthClient, { params, update }: AdminLocation, isActive: boolean,
  canManageUsers: boolean, auditVersion: number,
) {
  const [refresh, setRefresh] = useState(0);
  const actions = Object.entries(AUDIT_ACTION_LABELS).filter(([code]) =>
    canManageUsers || (code !== 'ACCOUNT_STATUS_CHANGED' && code !== 'PASSWORD_RESET'));
  const targets = Object.entries(AUDIT_TARGET_LABELS).filter(([code]) => canManageUsers || code !== 'ACCOUNT');
  const action = actions.find(([code]) => code === params.get('action'))?.[0] ?? '';
  const targetType = targets.find(([code]) => code === params.get('targetType'))?.[0] ?? '';
  const keyword = params.get('keyword') ?? '';
  const targetId = params.get('targetId') ?? '';
  const actorId = params.get('actorUserId') ?? '';
  const actorUserId = isAuthzUserId(actorId) ? actorId : '';
  const range = AUDIT_RANGES.find(({ value }) => value === params.get('range'))?.value;
  const size = pageSize(params.get('size'));
  const page = pageNumber(params.get('page'));

  // A relative range has one exact pair of bounds while paging and switching tabs.
  const preset = useMemo(() => {
    if (!range) return;
    const end = Date.now();
    return { from: new Date(end - Number(range) * 86_400_000).toISOString(), to: new Date(end).toISOString() };
  }, [range, refresh, auditVersion]);
  const fromLocal = preset ? toLocalDateTimeInput(preset.from) : params.get('from') ?? '';
  const toLocal = preset ? toLocalDateTimeInput(preset.to) : params.get('to') ?? '';
  const errors = validateAuditWindow({ fromLocal, toLocal, size });
  const validation = errors.range || errors.size || (keyword.length > 512 ? 'Từ khóa có tối đa 512 ký tự.' : '');
  const from = preset?.from ?? toUtcIso(fromLocal);
  const to = preset?.to ?? toUtcIso(toLocal);

  const search = useDebouncedValue(keyword.trim(), 300);
  const target = useDebouncedValue(targetId.trim(), 300);
  const typing = search !== keyword.trim() || target !== targetId.trim();
  const query = {
    keyword: search || undefined, action: action || undefined, targetType: targetType || undefined,
    targetId: target || undefined, actorUserId: actorUserId || undefined,
    from: from || undefined, to: to || undefined, size, page,
  };
  const enabled = isActive && !validation && !typing;
  const result = useDirectoryPage(client, enabled, [query, refresh, auditVersion],
    (signal) => listAuditLogs(client, query, signal), canManageUsers);
  const { data } = result;
  const loading = !validation && (typing || result.loading);
  const error = typing ? undefined : result.error;
  useLayoutEffect(() => {
    if (enabled && !loading && !error && data && page > 0 && page >= data.page.totalPages) {
      update({ page: Math.max(0, data.page.totalPages - 1) || null, auditId: null });
    }
  }, [enabled, loading, error, data, page, update]);

  const filtered = Boolean(keyword.trim() || action || targetType || targetId.trim() || actorUserId || fromLocal || toLocal);
  const reload = useCallback(() => setRefresh((number) => number + 1), []);
  return {
    actions, targets, action, keyword, targetType, targetId, actorUserId, range, fromLocal, toLocal,
    filtered, validation, loading, data, error, reload,
  };
}
