import { apiJson, type ApiJsonOptions } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import type { EntityWithEtag, RoleTemplateResponse } from './authzAdminTypes';

interface TemplateCatalog {
  generation: number;
  revision?: string;
  templates: Map<string, EntityWithEtag<RoleTemplateResponse>>;
  pending: Map<string, symbol>;
}

const catalogs = new WeakMap<AuthClient, TemplateCatalog>();

export function invalidateCatalog(client: AuthClient) {
  catalogs.delete(client);
}

export function catalogFor(client: AuthClient): TemplateCatalog {
  const generation = client.sessionGeneration();
  let catalog = catalogs.get(client);
  if (catalog?.generation !== generation) {
    catalog = { generation, templates: new Map(), pending: new Map() };
    catalogs.set(client, catalog);
  }
  return catalog;
}

// Both counters are monotonic within one login. Compare as integers to preserve SQL BIGINT values.
function isOlderRevision(incoming: string, current: string): boolean {
  const pattern = /^c(\d+)-u(\d+)$/;
  const next = pattern.exec(incoming);
  const last = pattern.exec(current);
  return Boolean(next && last && (BigInt(next[1]) < BigInt(last[1]) || BigInt(next[2]) < BigInt(last[2])));
}

// Replacing the catalog detaches in-flight reads, even when a write has no revision header.
export async function adminJson<T>(client: AuthClient, path: string, options: ApiJsonOptions) {
  let catalog = catalogFor(client);
  let superseded = false;
  const current = () => !superseded && !options.signal?.aborted && catalog === catalogs.get(client)
    && catalog.generation === client.sessionGeneration();
  try {
    const response = await apiJson<T>(client, path, {
      ...options,
      onRevision(revision) {
        if (!current()) return;
        if (catalog.revision && catalog.revision !== revision) {
          if (isOlderRevision(revision, catalog.revision)) {
            superseded = true;
            return;
          }
          invalidateCatalog(client);
          catalog = catalogFor(client);
        }
        catalog.revision = revision;
      },
    });
    options.signal?.throwIfAborted();
    return { ...response, catalog: current() ? catalog : undefined };
  } finally {
    if (options.method && options.method !== 'GET' && catalog.generation === client.sessionGeneration()) {
      invalidateCatalog(client);
    }
  }
}
