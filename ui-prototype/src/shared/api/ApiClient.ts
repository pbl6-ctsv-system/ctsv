export const BOOTSTRAP_PATH = '/api/ctsv/nen-tang/toi/quyen-han';
export interface ApiRequest {
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  path: string;
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
  /** UI route whose capability was used to issue this request. Never sent on the wire. */
  contextPath?: string;
}
export interface ApiResponse<T> { data: T; status?: number; headers: Record<string, string> }
export interface ApiClient { request<T>(request: ApiRequest): Promise<ApiResponse<T>> }
export interface ProblemDetail {
  type: string; title: string; status: number; detail: string; instance: string;
  traceId?: string; timestamp?: string; errors?: { field: string; message: string; code: string }[];
  errorCode: string; authzAction: 'NONE' | 'RELOGIN' | 'RELOAD_CAPABILITIES';
}
export class ApiError extends Error {
  readonly problem: ProblemDetail;
  readonly headers: Record<string, string>;
  constructor(problem: ProblemDetail, headers: Record<string, string> = {}) {
    super(problem.detail); this.name = 'ApiError'; this.problem = problem; this.headers = headers;
  }
}
/** Production adapter: inject the existing CTSV in-memory token accessor when cloning. */
export function createFetchClient(getAccessToken: () => string | null): ApiClient {
  return { async request<T>(request: ApiRequest): Promise<ApiResponse<T>> {
    const token = getAccessToken();
    const response = await fetch(request.path, {
      method: request.method, signal: request.signal, credentials: 'include', cache: 'no-store',
      headers: { ...(request.body ? { 'Content-Type': 'application/json' } : {}), ...request.headers,
        ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: request.body === undefined ? undefined : JSON.stringify(request.body),
    });
    if (!response.ok) throw new ApiError(await response.json() as ProblemDetail, Object.fromEntries(response.headers.entries()));
    return { status: response.status, data: response.status === 204 ? undefined as T : await response.json() as T,
      headers: Object.fromEntries(response.headers.entries()) };
  } };
}

export function readHeader(headers: Record<string, string> | Headers, name: string): string | undefined {
  if (headers instanceof Headers) return headers.get(name) ?? undefined;
  return Object.entries(headers).find(([key]) => key.toLowerCase() === name.toLowerCase())?.[1];
}
export function createIdempotencyKey(): string { return crypto.randomUUID(); }
/** Empty string means valid. Callers send the trimmed reason. */
export function validateReason(reason: string): string {
  const length = reason.trim().length;
  return length < 5 || length > 500 ? 'Lý do phải có từ 5 đến 500 ký tự sau khi bỏ khoảng trắng đầu cuối.' : '';
}
