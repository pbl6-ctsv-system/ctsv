import { useLayoutEffect, useRef, type ComponentProps } from 'react';
import { createPortal } from 'react-dom';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { ModalDialog } from '../../../shared/ui/kit';
import styles from './GrantActionDrawer.module.css';

export function useGrantForm(dirty: boolean, busy: boolean, onClose: () => void) {
  const formRef = useRef<HTMLFormElement>(null);
  const canDiscard = useDirtyGuard(dirty && !busy);
  function close() {
    if (!busy && canDiscard()) onClose();
  }
  function focusInvalidField() {
    requestAnimationFrame(() => {
      const form = formRef.current;
      const target = form?.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)')
        ?? form?.querySelector<HTMLElement>('[data-form-message]');
      target?.focus();
    });
  }
  return { formRef, close, focusInvalidField };
}

export function GrantActionDrawer(props: Omit<ComponentProps<typeof ModalDialog>, 'placement'>) {
  useLayoutEffect(() => {
    const trigger = document.activeElement;
    if (!(trigger instanceof HTMLButtonElement)) return;
    const inspector = trigger.closest('aside');
    const key = trigger.dataset.grantAction;
    if (!inspector || !key) return;
    return () => {
      // A successful write can replace or remove the original button before the dialog closes.
      requestAnimationFrame(() => {
        if (!inspector.isConnected || document.activeElement !== document.body || document.querySelector('dialog[open]')) return;
        const replacement = inspector.querySelector<HTMLElement>(`[data-grant-action="${CSS.escape(key)}"]`);
        const fallback = inspector.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]')
          ?? inspector.querySelector<HTMLElement>('button:not(:disabled)');
        (replacement && !replacement.closest('[inert]') ? replacement : fallback)?.focus();
      });
    };
  }, []);

  // The inspector makes the underlying workspace inert at desktop zoom.
  return createPortal(
    <div className={styles.drawer} data-content-skin="editorial">
      <ModalDialog {...props} placement="end" />
    </div>,
    document.body,
  );
}
