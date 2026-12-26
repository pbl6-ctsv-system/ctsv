import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Icon } from '../Icon';
import baseStyles from './EditorialBase.module.css';
import styles from './ModalDialog.module.css';

export function ModalDialog({
  title,
  size = 'md',
  placement = 'center',
  busy = false,
  onClose,
  footer,
  returnFocusId,
  children,
}: {
  title: string;
  size?: 'md' | 'lg' | 'xl';
  placement?: 'center' | 'end';
  busy?: boolean;
  onClose: () => void;
  footer?: ReactNode;
  returnFocusId?: string;
  children: ReactNode;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const previousFocusRef = useRef<HTMLElement | null>(null);
  const previousPresentation = useRef({title,size});
  const headingRef = useRef<HTMLHeadingElement>(null);
  const bodyRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const previous=previousPresentation.current;
    if(previous.title!==title&&(size==='xl'||previous.size==='xl')){
      headingRef.current?.focus({preventScroll:true});
      bodyRef.current?.scrollTo({top:0});
    }
    previousPresentation.current={title,size};
  },[title,size]);

  useEffect(() => {
    previousFocusRef.current =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const dialog = dialogRef.current;
    if (dialog && !dialog.open) {
      dialog.showModal();
    }
    return () => {
      if (dialog?.open) {
        dialog.close();
      }
      const prev = previousFocusRef.current;
      const prevDisabled = Boolean(prev && 'disabled' in prev && (prev as HTMLButtonElement).disabled);
      if (prev && prev.isConnected && !prevDisabled) {
        prev.focus();
      } else {
        const openDialogs = document.querySelectorAll<HTMLDialogElement>('dialog[open]');
        const topDialog = openDialogs[openDialogs.length - 1];
        if(topDialog){
          topDialog.querySelector<HTMLElement>('button:not([disabled]), input:not([disabled]), [tabindex="0"]')?.focus();
        }else if(returnFocusId){
          const fallback=document.getElementById(returnFocusId);
          if(fallback&&!('disabled' in fallback&&fallback.disabled))fallback.focus({preventScroll:true});
        }
      }
    };
  }, []);

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      className={`${styles.dialog}${size === 'lg' ? ` ${styles.dialogLarge}` : ''}${size === 'xl' ? ` ${styles.dialogWorkspace}` : ''}${placement === 'end' ? ` ${styles.dialogEnd}` : ''}`}
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) {
          onClose();
        }
      }}
      onClick={(event) => {
        if (event.target === dialogRef.current && !busy) {
          onClose();
        }
      }}
    >
      <div className={styles.dialogFrame}>
        <div className={styles.dialogHeader}>
          <h2 id={titleId} ref={headingRef} tabIndex={size==='xl'||previousPresentation.current.size==='xl'?-1:undefined}>{title}</h2>
          <button
            type="button"
            className={baseStyles.iconCloseBtn}
            aria-label="Đóng hộp thoại"
            disabled={busy}
            onClick={onClose}
          >
            <Icon name="close" size={18} />
          </button>
        </div>
        <div className={styles.dialogBody} ref={bodyRef}>{children}</div>
        {footer && <div className={styles.dialogFooter}>{footer}</div>}
      </div>
    </dialog>
  );
}
