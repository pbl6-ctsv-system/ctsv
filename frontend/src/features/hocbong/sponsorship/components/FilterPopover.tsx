import {useLayoutEffect,useRef,type ReactNode,type RefObject} from 'react';
import styles from './ReportFilters.module.css';

export function FilterPopover({id,label,anchor,focusTarget,onClose,children,width}:{id:string;label:string;anchor:RefObject<HTMLElement|null>;focusTarget?:RefObject<HTMLElement|null>;onClose:()=>void;children:ReactNode;width?:number}){
 const panel=useRef<HTMLDivElement>(null),close=useRef(onClose);close.current=onClose;
 useLayoutEffect(()=>{
  const element=panel.current,target=anchor.current;if(!element||!target)return;
  const place=()=>{
   const rect=target.getBoundingClientRect(),zoom=target.offsetWidth?rect.width/target.offsetWidth:1;
   // Anchor geometry is independent of popup content; rounding avoids subpixel resize feedback.
   const scale=Math.max(.1,Math.round(zoom*100)/100),edge=12,gap=6,availableBelow=innerHeight-rect.bottom-gap-edge,availableAbove=rect.top-gap-edge;
   const below=availableBelow>=Math.min(320*scale,availableAbove),space=below?availableBelow:availableAbove;
   element.style.width=Math.min(width?width*scale:rect.width,innerWidth-edge*2)/scale+'px';
   element.style.maxHeight=Math.max(64,Math.min(420*scale,space))/scale+'px';
   const box=element.getBoundingClientRect();
   element.style.left=Math.max(edge,Math.min(rect.left,innerWidth-box.width-edge))/scale+'px';
   element.style.top=Math.max(edge,Math.min(below?rect.bottom+gap:rect.top-box.height-gap,innerHeight-box.height-edge))/scale+'px';
  };
  element.showPopover();place();
  const toggle=(event:Event)=>{if((event as ToggleEvent).newState==='closed')close.current();};
  const focus=(event:FocusEvent)=>{if(!target.contains(event.target as Node)&&!element.contains(event.target as Node))close.current();};
  const scroll=(event:Event)=>{if(!element.contains(event.target as Node))place();};
  element.addEventListener('toggle',toggle);
  document.addEventListener('focusin',focus);
  const observer=new ResizeObserver(place);observer.observe(element);observer.observe(target);
  window.addEventListener('resize',place);window.addEventListener('scroll',scroll,true);
  return()=>{observer.disconnect();window.removeEventListener('resize',place);window.removeEventListener('scroll',scroll,true);document.removeEventListener('focusin',focus);element.removeEventListener('toggle',toggle);if(element.matches(':popover-open'))element.hidePopover();};
 },[anchor,width]);
 return <div ref={panel} id={id} popover="auto" role="dialog" aria-label={label} className={styles.popover} onKeyDown={event=>{if(event.key==='Escape'){event.preventDefault();event.stopPropagation();close.current();(focusTarget??anchor).current?.focus();}}}>{children}</div>;
}

export function FilterGlyph({kind}:{kind:'search'|'down'|'close'}){
 return <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{kind==='search'?<><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/></>:<path d={kind==='close'?'m6 6 12 12 M18 6 6 18':'m6 9 6 6 6-6'}/>}</svg>;
}

export function FilterChip({children,label,onRemove}:{children:ReactNode;label:string;onRemove:()=>void}){
 return <button type="button" className={styles.chip} aria-label={label} onClick={onRemove}><span>{children}</span><FilterGlyph kind="close"/></button>;
}
