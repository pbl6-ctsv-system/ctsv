import { useLayoutEffect, useRef, useState } from 'react';
import type { WorkspaceTab } from './RoundsPage';

// Positions belong to one round. Wait for paged content to return before restoring a deep scroll.
export function useWorkspaceNavigation(tab: WorkspaceTab, loaded: boolean) {
  const workspace = useRef<HTMLElement>(null);
  const positions = useRef(new Map<WorkspaceTab, number>());
  const [visited, setVisited] = useState<Set<WorkspaceTab>>(() => new Set());
  useLayoutEffect(() => {
    const root = workspace.current;
    if (!loaded || !root) return;
    setVisited(prev => prev.has(tab) ? prev : new Set(prev).add(tab));
    const target = positions.current.get(tab) ?? 0;
    const panel = root.querySelector<HTMLElement>('[role="tabpanel"]:not([hidden])');
    const observer = new ResizeObserver(restore);
    function restore() {
      if (!root) return;
      root.scrollTop = target;
      if (root.scrollTop >= target - 1) observer.disconnect();
    }
    function stop() { observer.disconnect(); }
    if (panel) observer.observe(panel);
    restore();
    root.addEventListener('wheel', stop);
    root.addEventListener('pointerdown', stop);
    root.addEventListener('keydown', stop);
    return () => {
      stop();
      root.removeEventListener('wheel', stop);
      root.removeEventListener('pointerdown', stop);
      root.removeEventListener('keydown', stop);
    };
  }, [tab, loaded]);

  function remember() {
    if (workspace.current) positions.current.set(tab, workspace.current.scrollTop);
  }
  function resetPosition(next: WorkspaceTab) {
    positions.current.delete(next);
    if (next === tab && workspace.current) workspace.current.scrollTop = 0;
  }
  return { workspace, remember, resetPosition, visited: (key: WorkspaceTab) => key === tab || visited.has(key) };
}
