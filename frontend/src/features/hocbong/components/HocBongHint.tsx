import {useEffect,useId,useLayoutEffect,useRef,useState,type ReactNode} from 'react';
import styles from './HocBongHint.module.css';

/** Supplemental text, never the only source of required instructions. No portal outside modal. */
export function HocBongHint({text,children,disabled=false,id}:{text:string;children:ReactNode;disabled?:boolean;id?:string}){
 const generated=useId(),tipId=id??generated,anchor=useRef<HTMLSpanElement>(null),tip=useRef<HTMLSpanElement>(null);
 const [hover,setHover]=useState(false),[focus,setFocus]=useState(false),[dismissed,setDismissed]=useState(false),open=(hover||focus)&&!dismissed;
 const leaving=useRef<ReturnType<typeof setTimeout>|null>(null);
 function enter(){if(leaving.current)clearTimeout(leaving.current);setHover(true);setDismissed(false);}
 function leave(){if(leaving.current)clearTimeout(leaving.current);leaving.current=setTimeout(()=>setHover(false),150);}
 function obscuredByModal(){
  const dialogs=document.querySelectorAll<HTMLDialogElement>('dialog:modal');
  const focused=document.activeElement instanceof Element?document.activeElement.closest('dialog:modal'):null;
  const modal=focused??dialogs[dialogs.length-1];return !!modal&&!modal.contains(anchor.current);
 }
 useEffect(()=>()=>{if(leaving.current)clearTimeout(leaving.current);},[]);
 useEffect(()=>{
  if(!open)return;
  const dismissBackground=()=>{if(obscuredByModal())setDismissed(true);};
  const escape=(event:KeyboardEvent)=>{if(event.key==='Escape'){setDismissed(true);if(!obscuredByModal()){event.preventDefault();event.stopPropagation();}}};
  document.addEventListener('focusin',dismissBackground,true);document.addEventListener('keydown',escape,true);dismissBackground();
  return()=>{document.removeEventListener('focusin',dismissBackground,true);document.removeEventListener('keydown',escape,true);};
 },[open]);
 useLayoutEffect(()=>{
  const element=tip.current,trigger=anchor.current;if(!open||!element||!trigger)return;
  if(obscuredByModal()){setDismissed(true);return;}
  element.showPopover?.();
  const scale=element.getBoundingClientRect().width/element.offsetWidth||1;
  element.style.maxWidth=Math.min(320,window.innerWidth/scale-24)+'px';
  const a=trigger.getBoundingClientRect(),b=element.getBoundingClientRect();
  const left=Math.max(12,Math.min(a.left+(a.width-b.width)/2,window.innerWidth-b.width-12));
  const top=a.bottom+b.height+10<window.innerHeight?a.bottom+8:Math.max(8,a.top-b.height-8);
  Object.assign(element.style,{left:`${left/scale}px`,top:`${top/scale}px`,visibility:'visible'});
  const dismiss=()=>setDismissed(true);window.addEventListener('resize',dismiss);window.addEventListener('scroll',dismiss,true);
  return()=>{element.hidePopover?.();element.style.visibility='';window.removeEventListener('resize',dismiss);window.removeEventListener('scroll',dismiss,true);};
 },[open,text]);
 return <span ref={anchor} className={styles.anchor} data-hb-hint tabIndex={disabled?0:undefined} role={disabled?'group':undefined} aria-label={disabled?text:undefined} aria-describedby={disabled?tipId:undefined}
  onPointerEnter={e=>{if(e.pointerType==='mouse')enter();}} onPointerLeave={leave}
  onFocus={()=>{setFocus(true);setDismissed(false);}} onBlur={e=>{if(!e.currentTarget.contains(e.relatedTarget))setFocus(false);}}
  onPointerDown={()=>setDismissed(true)} onKeyDownCapture={e=>{if(e.key==='Escape'&&open){setDismissed(true);e.preventDefault();e.stopPropagation();}}}>
  {children}<span ref={tip} id={tipId} role="tooltip" popover="manual" hidden={!open} className={styles.tooltip} onPointerEnter={enter} onPointerLeave={leave}>{text}</span>
 </span>;
}
