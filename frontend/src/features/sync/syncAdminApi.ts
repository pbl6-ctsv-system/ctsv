import { isId, type Command } from './syncAdminModel';
import { apiJson } from '../../shared/api/http';
import type { AuthClient } from '../../shared/types/api';
import type { Overview, Group, History } from './syncAdminTypes';

const base = '/api/ctsv/nen-tang/quan-tri/dong-bo';

export function overview(client: AuthClient, signal: AbortSignal) {
  return apiJson<Overview>(client, base + '/tong-quan', { signal }).then(response => response.data);
}

export function groupDetail(client: AuthClient, id: string, signal: AbortSignal) {
  return apiJson<Group>(client, base + '/goi/' + encodeURIComponent(id), { signal }).then(response => response.data);
}
export function history(client: AuthClient, query: string, signal: AbortSignal) {
  return apiJson<History>(client, base + '/luot?' + query, { signal }).then(response => response.data);
}

export async function dispatch(client: AuthClient, request: Command, key: string, signal: AbortSignal) {
  const response = await apiJson<{ groupId: string }>(client, base + request.path, {
    method: 'POST', body: request.body, idempotencyKey: key, signal,
  });
  const { groupId } = response.data;
  // Poll only the matching, same-service group, never a URL provided by another origin.
  if (response.status !== 202 || !groupId || !isId(groupId) || response.location !== base + '/goi/' + groupId) {
    throw new Error('Missing dispatch receipt');
  }
  return groupId;
}
