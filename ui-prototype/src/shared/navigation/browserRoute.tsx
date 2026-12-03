import { useEffect, useState } from 'react';
import type { AnchorHTMLAttributes } from 'react';
export function currentRoute() { return window.location.pathname + window.location.search; }
export function navigate(href: string, replace = false) {
  if (currentRoute() === href) return;
  window.history[replace ? 'replaceState' : 'pushState'](null, '', href);
  window.dispatchEvent(new PopStateEvent('popstate'));
}
export function useBrowserRoute() {
  const [route, setRoute] = useState(currentRoute);
  useEffect(() => { const change = () => setRoute(currentRoute()); window.addEventListener('popstate', change); return () => window.removeEventListener('popstate', change); }, []);
  return route;
}
export function Link({ href = '/', onClick, ...props }: AnchorHTMLAttributes<HTMLAnchorElement>) {
  return <a {...props} href={href} onClick={event => {
    onClick?.(event);
    if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || props.target === '_blank') return;
    event.preventDefault(); navigate(href);
  }} />;
}
