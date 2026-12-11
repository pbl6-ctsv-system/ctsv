import { ApiError } from '../auth/auth-client.mjs';
import type { AuthClient } from '../types/api';

export interface AuthzResponseHooks {
  onRevision?: (revision: string) => void;
  onReloadCapabilities?: (errorCode: string) => void;
}

export interface ApiJsonOptions extends AuthzResponseHooks {
  method?: 'GET' | 'HEAD' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  ifMatch?: string;
  idempotencyKey?: string;
  headers?: Record<string, string>;
  signal?: AbortSignal;
}

export interface ApiJsonResult<T> {
  data: T;
  status: number;
  etag: string | null;
  location: string | null;
  authzRevision: string | null;
  idempotencyReplayed: boolean | null;
}

export interface DownloadBlobResult {
  blob: Blob;
  filename: string;
  contentType: string;
  etag: string | null;
  authzRevision: string | null;
}

export interface SaveBlobDeps {
  createObjectURL?: (blob: Blob) => string;
  revokeObjectURL?: (url: string) => void;
  scheduleRevoke?: (fn: () => void) => void;
  createAnchor?: () => { href: string; download: string; click: () => void; remove: () => void };
}

let defaultAuthzHooks: AuthzResponseHooks | null = null;

/**
 * Registers tab-wide Channel 1 (403 RELOAD_CAPABILITIES) & Channel 2 (X-Authz-Revision) hooks
 * from App.tsx so every feature calling apiJson/downloadBlob syncs automatically without importing app/.
 */
export function setDefaultAuthzHooks(hooks: AuthzResponseHooks | null): () => void {
  defaultAuthzHooks = hooks;
  return () => {
    if (defaultAuthzHooks === hooks) {
      defaultAuthzHooks = null;
    }
  };
}

function effectiveHooks(options: AuthzResponseHooks): AuthzResponseHooks {
  const defaultOnRevision = defaultAuthzHooks?.onRevision;
  const localOnRevision = options.onRevision;
  const defaultOnReload = defaultAuthzHooks?.onReloadCapabilities;
  const localOnReload = options.onReloadCapabilities;
  return {
    onRevision:
      defaultOnRevision || localOnRevision
        ? (rev) => {
            defaultOnRevision?.(rev);
            if (localOnRevision && localOnRevision !== defaultOnRevision) {
              localOnRevision(rev);
            }
          }
        : undefined,
    onReloadCapabilities:
      defaultOnReload || localOnReload
        ? (code) => {
            defaultOnReload?.(code);
            if (localOnReload && localOnReload !== defaultOnReload) {
              localOnReload(code);
            }
          }
        : undefined,
  };
}

function observeFailure(error: unknown, hooks: AuthzResponseHooks): void {
  if (!(error instanceof ApiError)) {
    return;
  }
  if (error.authzRevision && hooks.onRevision) {
    hooks.onRevision(error.authzRevision);
  }
  if (error.status === 403 && error.authzAction === 'RELOAD_CAPABILITIES' && hooks.onReloadCapabilities) {
    hooks.onReloadCapabilities(error.code);
  }
}

export async function apiJson<T>(
  client: AuthClient,
  path: string,
  options: ApiJsonOptions = {},
): Promise<ApiJsonResult<T>> {
  const hooks = effectiveHooks(options);
  const method = options.method ?? 'GET';
  const headers: Record<string, string> = { ...(options.headers ?? {}) };
  if (options.ifMatch) {
    headers['If-Match'] = options.ifMatch;
  }
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey;
  }
  let serializedBody: string | undefined;
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
    serializedBody = JSON.stringify(options.body);
  }

  let response: Response;
  try {
    response = await client.request(path, {
      method,
      headers,
      ...(serializedBody !== undefined ? { body: serializedBody } : {}),
      ...(options.signal ? { signal: options.signal } : {}),
    });
  } catch (error) {
    observeFailure(error, hooks);
    throw error;
  }

  const authzRevision = response.headers.get('X-Authz-Revision');
  if (authzRevision && hooks.onRevision) {
    hooks.onRevision(authzRevision);
  }

  const replayedHeader = response.headers.get('Idempotency-Replayed');
  const idempotencyReplayed =
    replayedHeader === 'true' ? true : replayedHeader === 'false' ? false : null;

  const hasEmptyBody = method === 'HEAD' || response.status === 204 || response.status === 205;
  const data = (hasEmptyBody ? undefined : await response.json()) as T;
  return {
    data,
    status: response.status,
    etag: response.headers.get('ETag'),
    location: response.headers.get('Location'),
    authzRevision,
    idempotencyReplayed,
  };
}

export function parseContentDispositionFilename(headerValue: string | null): string {
  if (!headerValue) {
    return 'tai-xuong';
  }
  const utf8Match = headerValue.match(/filename\*\s*=\s*UTF-8''([^;\r\n]+)/i);
  if (utf8Match?.[1]) {
    try {
      const decoded = decodeURIComponent(utf8Match[1].trim());
      if (decoded) {
        return decoded;
      }
    } catch {
      // Fallback to quoted ASCII filename
    }
  }
  const plainMatch = headerValue.match(/filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\r\n]+)/i);
  const candidate = (plainMatch?.[1] ?? plainMatch?.[2] ?? '').trim();
  return candidate || 'tai-xuong';
}

export async function downloadBlob(
  client: AuthClient,
  path: string,
  options: AuthzResponseHooks & { headers?: Record<string, string>; signal?: AbortSignal } = {},
): Promise<DownloadBlobResult> {
  const hooks = effectiveHooks(options);
  let response: Response;
  try {
    response = await client.request(path, {
      method: 'GET',
      headers: options.headers ?? {},
      ...(options.signal ? { signal: options.signal } : {}),
    });
  } catch (error) {
    observeFailure(error, hooks);
    throw error;
  }

  const authzRevision = response.headers.get('X-Authz-Revision');
  if (authzRevision && hooks.onRevision) {
    hooks.onRevision(authzRevision);
  }

  const blob = await response.blob();
  return {
    blob,
    filename: parseContentDispositionFilename(response.headers.get('Content-Disposition')),
    contentType: response.headers.get('Content-Type') || blob.type || 'application/octet-stream',
    etag: response.headers.get('ETag'),
    authzRevision,
  };
}

export function saveBlobAsFile(blob: Blob, filename: string, deps: SaveBlobDeps = {}): void {
  const createObjectURL = deps.createObjectURL ?? ((b: Blob) => URL.createObjectURL(b));
  const revokeObjectURL = deps.revokeObjectURL ?? ((u: string) => URL.revokeObjectURL(u));
  const scheduleRevoke = deps.scheduleRevoke ?? ((fn: () => void) => setTimeout(fn, 1000));
  const createAnchor =
    deps.createAnchor ??
    (() => {
      const anchor = document.createElement('a');
      document.body.appendChild(anchor);
      return anchor;
    });

  const url = createObjectURL(blob);
  let anchor: { href: string; download: string; click: () => void; remove: () => void } | null = null;
  try {
    anchor = createAnchor();
    anchor.href = url;
    anchor.download = filename || 'tai-xuong';
    anchor.click();
  } catch (error) {
    anchor?.remove();
    revokeObjectURL(url);
    throw error;
  }
  anchor.remove();
  scheduleRevoke(() => revokeObjectURL(url));
}
