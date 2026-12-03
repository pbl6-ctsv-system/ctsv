import {useId,useLayoutEffect,useRef,type ReactNode} from 'react';
import {Button} from '../../../shared/ui/Button';
import styles from './HocBongDialog.module.css';
export function HocBongDialog({title,children,footer,error,busy=false,onClose,returnFocus}:{title:string;children:ReactNode;footer?:ReactNode;error?:string;busy?:boolean;onClose:()=>void;returnFocus?:HTMLElement|null}){
 const dialog=useRef<HTMLDialogElement>(null),heading=useRef<HTMLHeadingElement>(null),body=useRef<HTMLDivElement>(null),titleId=useId();
 const latest=useRef({onClose,busy});latest.current={onClose,busy};
 useLayoutEffect(()=>{const element=dialog.current,previous=returnFocus??(document.activeElement instanceof HTMLElement?document.activeElement:null);if(element&&!element.open)element.showModal();heading.current?.focus();return()=>{element?.close();queueMicrotask(()=>{if(previous?.isConnected&&!document.querySelector('dialog:modal'))previous.focus({preventScroll:true});});};},[]);
 // Loading/error transitions may remove the focused retry/confirm button.
 useLayoutEffect(()=>{if(dialog.current?.open&&!dialog.current.contains(document.activeElement))heading.current?.focus();});
 useLayoutEffect(()=>{if(error)body.current?.scrollTo({top:0});},[error]);
 return <dialog ref={dialog} className={styles.dialog} aria-labelledby={titleId} aria-modal="true" onKeyDown={event=>{
  if(event.key!=='Tab')return;
  const items=Array.from(dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled),a[href],input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex]:not([tabindex="-1"])')??[]).filter(element=>element.getClientRects().length>0),first=items[0],last=items.at(-1),active=document.activeElement;
  if(!first){event.preventDefault();heading.current?.focus();}
  else if(event.shiftKey&&(active===first||active===heading.current)){event.preventDefault();last?.focus();}
  else if(!event.shiftKey&&(active===last||active===heading.current)){event.preventDefault();first.focus();}
 }} onCancel={event=>{event.preventDefault();if(!latest.current.busy)latest.current.onClose();}}>
  <div className={styles.frame}>
   <header className={styles.header}><h2 id={titleId} ref={heading} tabIndex={-1}>{title}</h2><Button variant="secondary" aria-label="Đóng hộp thoại" disabled={busy} onClick={onClose}>×</Button></header>
   <div ref={body} className={styles.body} role="region" aria-label="Nội dung hộp thoại" tabIndex={0}>{error&&<div className={styles.error} role="alert">{error}</div>}{children}</div>
   <footer className={styles.footer}>{footer??<Button variant="secondary" disabled={busy} onClick={onClose}>Đóng</Button>}</footer>
  </div>
 </dialog>;
}
