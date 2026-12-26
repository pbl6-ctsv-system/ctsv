import { useEffect, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';

type Read<T> = (signal: AbortSignal) => Promise<T>;

export function normalizeNetworkError(cause: unknown, fallback = 'Chưa đọc được dữ liệu. Vui lòng thử lại.'): Error {
  if (cause instanceof ApiError) {
    return cause;
  }
  if (cause instanceof TypeError || cause instanceof DOMException) {
    return new Error('Không thể kết nối với máy chủ. Hãy kiểm tra kết nối và tải lại.');
  }
  return cause instanceof Error ? cause : new Error(fallback);
}

export function useDrlRead<T>(load: Read<T>, enabled = true, refresh = 0) {
  const [retryCount, setRetryCount] = useState(0);
  const [result, setResult] = useState<{
    load: Read<T>; refresh: number; retryCount: number; data?: T; error?: Error;
  }>();
  useEffect(() => {
    if (!enabled) {
      setResult(undefined);
      return;
    }
    const request = new AbortController();
    queueMicrotask(async () => {
      if (request.signal.aborted) {
        return;
      }
      try {
        const data = await load(request.signal);
        if (!request.signal.aborted) {
          setResult({ load, refresh, retryCount, data });
        }
      } catch (cause) {
        if (!request.signal.aborted) {
          setResult({ load, refresh, retryCount, error: normalizeNetworkError(cause) });
        }
      }
    });
    return () => request.abort();
  }, [load, enabled, refresh, retryCount]);
  const current = enabled && result?.load === load && result.refresh === refresh && result.retryCount === retryCount
    ? result : undefined;
  return {
    data: current?.data,
    error: current?.error,
    loading: enabled && !current,
    retry: () => setRetryCount(count => count + 1),
  };
}

export function useScopeCheck(error: Error | undefined, onLost: () => void) {
  useEffect(() => {
    if (error instanceof ApiError && (error.status === 403 || error.status === 404)) onLost();
  }, [error, onLost]);
}
