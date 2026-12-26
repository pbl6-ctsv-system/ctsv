import { useEffect, useState } from 'react';

// Refresh at the deadline even if the specialist leaves the page open.
export function useDeadlinePassed(end: number) {
  const [tick, setTick] = useState(Date.now);
  const passed = end <= Date.now();
  useEffect(() => {
    if (!end || passed) return;
    const delay = Math.min(2147483647, Math.max(1, end - Date.now()));
    const timer = window.setTimeout(() => setTick(Date.now()), delay);
    return () => window.clearTimeout(timer);
  }, [end, passed, tick]);
  return passed;
}
