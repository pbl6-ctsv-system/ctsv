import { SYNC_API } from '../../shared/authz/adminPaths.mjs';
import { isId, type Command } from './syncAdminModel';
import { apiJson } from '../../shared/api/http';
import type { AuthClient } from '../../shared/types/api';
import type { Overview, Group, History } from './syncAdminTypes';

const GROUPS_API = SYNC_API + '/goi/';

export function overview(client: AuthClient, signal: AbortSignal) {
  return apiJson<Overview>(client, SYNC_API + '/tong-quan', { signal }).then(response => response.data);
}

export function groupDetail(client: AuthClient, id: string, signal: AbortSignal) {
  return apiJson<Group>(client, GROUPS_API + encodeURIComponent(id), { signal }).then(response => response.data);
}
export function history(client: AuthClient, query: string, signal: AbortSignal) {
  return apiJson<History>(client, SYNC_API + '/luot?' + query, { signal }).then(response => response.data);
}

export async function dispatch(client: AuthClient, request: Command, key: string, signal: AbortSignal) {
  const response = await apiJson<{ groupId: string }>(client, SYNC_API + request.path, {
    method: 'POST',
    body: request.body,
    idempotencyKey: key,
    signal,
  });
  const { groupId } = response.data;
  // Poll only the matching, same-service group, never a URL provided by another origin.
  if (response.status !== 202 || !groupId || !isId(groupId) || response.location !== GROUPS_API + groupId) {
    throw new Error('Missing dispatch receipt');
  }
  return groupId;
}
