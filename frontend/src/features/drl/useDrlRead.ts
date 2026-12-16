import { useEffect, useState } from 'react';

type Read<T> = (signal: AbortSignal) => Promise<T>;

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
          const error = cause instanceof Error ? cause : new Error('Chưa đọc được dữ liệu. Vui lòng thử lại.');
          setResult({ load, refresh, retryCount, error });
        }
      }
    });
    return () => request.abort();
  }, [load, enabled, refresh, retryCount]);
  const current = enabled && result?.load === load && result.refresh === refresh && result.retryCount === retryCount
    ? result : undefined;
  return { data: current?.data, error: current?.error, loading: enabled && !current,
    retry: () => setRetryCount(count => count + 1) };
}
