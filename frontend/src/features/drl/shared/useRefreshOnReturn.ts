import { useEffect, useEffectEvent } from 'react';

export function useRefreshOnReturn(refresh: () => void) {
  const onReturn = useEffectEvent(refresh);
  useEffect(() => {
    // A tab switch can deliver both events, in either order.
    let last: Event | undefined;
    function visible(event: Event) {
      if (document.hidden) {
        last = undefined;
        return;
      }
      if (last && event.type !== last.type && Math.abs(event.timeStamp - last.timeStamp) < 120) {
        last = undefined;
        return;
      }
      last = event;
      onReturn();
    }
    window.addEventListener('focus', visible);
    document.addEventListener('visibilitychange', visible);
    return () => {
      window.removeEventListener('focus', visible);
      document.removeEventListener('visibilitychange', visible);
    };
  }, []);
}
