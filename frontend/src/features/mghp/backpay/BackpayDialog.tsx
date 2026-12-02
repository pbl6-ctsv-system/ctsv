import {useEffect,useRef,type ReactNode} from 'react';
import css from './Backpay.module.css';
export function BackpayDialog({title,busy,onClose,children,footer}:{title:string;busy:boolean;onClose:()=>void;children:ReactNode;footer:ReactNode}){
 const ref=useRef<HTMLDialogElement>(null);
 useEffect(()=>{const previous=document.activeElement as HTMLElement|null;const dialog=ref.current;dialog?.showModal();return()=>{dialog?.close();previous?.focus?.();};},[]);
 return <dialog ref={ref} className={css.dialog} aria-labelledby="backpay-dialog-title" onCancel={e=>{e.preventDefault();if(!busy)onClose();}}>
  <div className={css.dialogHead}><h2 id="backpay-dialog-title">{title}</h2><button type="button" onClick={onClose} disabled={busy} aria-label="Đóng hộp thoại">×</button></div>
  <div className={css.dialogBody}>{children}</div><div className={css.dialogFooter}>{footer}</div>
 </dialog>;
}
