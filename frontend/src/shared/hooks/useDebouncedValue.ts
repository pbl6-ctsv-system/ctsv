import { useEffect, useState } from 'react';

/**
 * Debounces string search inputs before triggering API requests.
 * Clears to empty string immediately (0ms) so clicking "Xóa lọc" responds without lag.
 */
export function useDebouncedValue(value: string, delayMs = 250): string {
  const [debounced, setDebounced] = useState(value);

  useEffect(() => {
    if (value === '' || delayMs <= 0) {
      setDebounced(value);
      return;
    }
    const timer = window.setTimeout(() => setDebounced(value), delayMs);
    return () => window.clearTimeout(timer);
  }, [value, delayMs]);

  return debounced;
}
