import { useEffect } from 'react';
export function useScheduleDialogGuard(dirty: boolean, busy: boolean) {
  useEffect(() => {
    const leave = (event: Event) => {
      if (busy || (dirty && !window.confirm('Bỏ nội dung đang chỉnh trong hộp thoại?')))
        event.preventDefault();
    };
    const unload = (event: BeforeUnloadEvent) => {
      if (dirty || busy) event.preventDefault();
    };
    window.addEventListener('shcn-leave', leave);
    window.addEventListener('beforeunload', unload);
    return () => {
      window.removeEventListener('shcn-leave', leave);
      window.removeEventListener('beforeunload', unload);
    };
  }, [dirty, busy]);
  return () => !busy && (!dirty || window.confirm('Bỏ nội dung đang chỉnh trong hộp thoại?'));
}
