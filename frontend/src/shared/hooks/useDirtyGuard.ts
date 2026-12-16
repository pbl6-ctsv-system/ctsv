import { useCallback, useLayoutEffect } from 'react';

const pending = new Map<symbol, boolean>();
const question = 'Bạn có thay đổi chưa lưu. Bỏ thay đổi và tiếp tục?';

export function allowNavigation(from: string, to: string): boolean {
  if (from === to || pending.size === 0) return true;
  const samePath = from.split('?')[0] === to.split('?')[0];
  if (samePath && [...pending.values()].every(Boolean)) return true;
  return window.confirm(question);
}

/** Filters within the same workspace can keep an editable matrix mounted. */
export function useDirtyGuard(dirty: boolean, { keepOnPath = false } = {}) {
  useLayoutEffect(() => {
    if (!dirty) return;
    const id = Symbol();
    pending.set(id, keepOnPath);
    function beforeUnload(event: BeforeUnloadEvent) {
      event.preventDefault();
      event.returnValue = true;
    }
    window.addEventListener('beforeunload', beforeUnload);
    return () => {
      pending.delete(id);
      window.removeEventListener('beforeunload', beforeUnload);
    };
  }, [dirty, keepOnPath]);
  return useCallback(() => !dirty || window.confirm(question), [dirty]);
}
