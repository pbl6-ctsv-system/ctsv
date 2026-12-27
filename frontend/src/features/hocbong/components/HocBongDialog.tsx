import {useId,useLayoutEffect,useRef,useState,type ReactNode} from 'react';
import {HocBongButton as Button} from './HocBongButton';
import styles from './HocBongDialog.module.css';
import {useHocBongDialogBounds} from '../hooks/useHocBongDialogBounds';
export function HocBongDialog({title,children,footer,error,busy=false,unsaved=false,unresolved=false,open=true,onHold,onClose,returnFocus,size='regular',fillHeight=false}:{title:string;children:ReactNode;footer?:ReactNode|((close:()=>void)=>ReactNode);error?:string;busy?:boolean;unsaved?:boolean;unresolved?:boolean;open?:boolean;onHold?:()=>void;onClose:()=>void;returnFocus?:HTMLElement|null;size?:'compact'|'regular'|'wide';fillHeight?:boolean}){
 const dialog=useRef<HTMLDialogElement>(null),heading=useRef<HTMLHeadingElement>(null),body=useRef<HTMLDivElement>(null),titleId=useId();
 const [closing,setClosing]=useState(false),closeHeading=useRef<HTMLParagraphElement>(null);
 useHocBongDialogBounds(dialog,open);
 const latest=useRef({onClose,busy,unsaved,unresolved});latest.current={onClose,busy,unsaved,unresolved};
 function requestClose(){const v=latest.current;if(v.busy)return;if(v.unsaved||v.unresolved){setClosing(true);body.current?.scrollTo({top:0});queueMicrotask(()=>closeHeading.current?.focus());}else v.onClose();}
 const backdropPress=useRef(false);
 function outside(element:HTMLDialogElement,x:number,y:number){const box=element.getBoundingClientRect();return x<box.left||x>box.right||y<box.top||y>box.bottom;}
 useLayoutEffect(()=>{const element=dialog.current,previous=returnFocus??(document.activeElement instanceof HTMLElement?document.activeElement:null);if(!open)return;if(element&&!element.open)element.showModal();heading.current?.focus();return()=>{element?.close();queueMicrotask(()=>{if(previous?.isConnected&&!document.querySelector('dialog:modal'))previous.focus({preventScroll:true});});};},[open]);
 useLayoutEffect(()=>{if(closing&&open)closeHeading.current?.focus();},[closing,open]);
 // Loading/error transitions may remove the focused retry/confirm button.
 useLayoutEffect(()=>{if(dialog.current?.open&&!dialog.current.contains(document.activeElement))heading.current?.focus();});
 useLayoutEffect(()=>{if(error)body.current?.scrollTo({top:0});},[error]);
 return <dialog ref={dialog} className={`${styles.dialog} ${styles[size]??''} ${fillHeight?styles.fillHeight:''}`} aria-labelledby={titleId} aria-modal="true" aria-busy={busy||undefined}
 onPointerDown={event=>{backdropPress.current=event.button===0&&event.target===event.currentTarget&&outside(event.currentTarget,event.clientX,event.clientY);}}
 onPointerCancel={()=>{backdropPress.current=false;}}
 onClick={event=>{const dismiss=backdropPress.current&&event.target===event.currentTarget&&outside(event.currentTarget,event.clientX,event.clientY);backdropPress.current=false;if(dismiss)requestClose();}}
 onKeyDown={event=>{
  if(event.key!=='Tab')return;
  const items=Array.from(dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled),a[href],input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex]:not([tabindex="-1"])')??[]).filter(element=>element.getClientRects().length>0),first=items[0],last=items.at(-1),active=document.activeElement;
  if(!first){event.preventDefault();heading.current?.focus();}
  else if(event.shiftKey&&(active===first||active===heading.current)){event.preventDefault();last?.focus();}
  else if(!event.shiftKey&&(active===last||active===heading.current)){event.preventDefault();first.focus();}
 }} onCancel={event=>{event.preventDefault();event.stopPropagation();requestClose();}} onClose={event=>event.stopPropagation()}>
  <div className={styles.frame}>
   <header className={styles.header}><h2 id={titleId} ref={heading} tabIndex={-1}>{title}</h2><Button variant="secondary" icon="close" aria-label="Đóng hộp thoại" disabled={busy} onClick={requestClose}/></header>
   <div ref={body} className={styles.body} role="region" aria-label="Nội dung hộp thoại" tabIndex={0}>
    {closing&&<section className={styles.closeNotice} aria-label="Nội dung chưa lưu"><p ref={closeHeading} tabIndex={-1}>{unresolved?'Chưa xác định được kết quả lưu. Giữ yêu cầu để kiểm tra tiếp; không tạo hoặc gửi lại yêu cầu khác.':'Bạn có nội dung chưa lưu. Tiếp tục chỉnh sửa hoặc bỏ nội dung này để đóng.'}</p><div className={styles.closeActions}><Button variant="secondary" onClick={()=>{setClosing(false);heading.current?.focus();}}>{unresolved?'Tiếp tục kiểm tra':'Tiếp tục chỉnh sửa'}</Button>{unresolved&&onHold&&<Button variant="secondary" disabled={busy} onClick={()=>{setClosing(false);onHold();}}>Đóng và giữ yêu cầu</Button>}{!unresolved&&<Button variant="danger" disabled={busy} onClick={()=>latest.current.onClose()}>Bỏ thay đổi và đóng</Button>}</div></section>}
    {error&&<div className={styles.error} role="alert">{error}</div>}{children}</div>
   <footer className={styles.footer}>{typeof footer==='function'?footer(requestClose):footer??<Button variant="secondary" disabled={busy} onClick={requestClose}>Đóng</Button>}</footer>
  </div>
 </dialog>;
}
