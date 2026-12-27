import {useLayoutEffect,useRef,useState} from 'react';
import {Icon} from '../../../shared/ui/Icon';
import {TabUnderline} from './TabUnderline';
import styles from './HocBongProcessNavigation.module.css';

export type HocBongProcessItem={id:string;label:string;href?:string;disabled?:boolean;overview?:boolean};
/** The viewed tab and the optional persisted workflow stage are independent. */
export function HocBongProcessNavigation({items,active,onSelect,label,baseId,progressId,progressLabel,completedThrough=0}:{items:HocBongProcessItem[];active:string;onSelect:(id:string)=>void;label:string;baseId?:string;progressId?:string|null;progressLabel?:string;completedThrough?:number}){
 const shell=useRef<HTMLDivElement>(null),root=useRef<HTMLDivElement>(null),tabs=!!baseId;
 const [edges,setEdges]=useState({overflow:false,before:false,after:false});
 useLayoutEffect(()=>{
  const nav=root.current,container=shell.current;if(!nav||!container)return;
  let frame=0;
  const measure=()=>{
   const entries=nav.querySelectorAll<HTMLElement>(':scope > a,:scope > button');
   const first=entries[0],last=entries[entries.length-1];
   // Measure intrinsic content against the full shell, avoiding arrow/resize feedback.
   const overflow=!!first&&!!last&&last.offsetLeft+last.offsetWidth-first.offsetLeft>container.clientWidth+1;
   const next={overflow,before:overflow&&nav.scrollLeft>1,after:overflow&&nav.scrollLeft+nav.clientWidth<nav.scrollWidth-1};
   setEdges(old=>old.overflow===next.overflow&&old.before===next.before&&old.after===next.after?old:next);
  };
  const schedule=()=>{cancelAnimationFrame(frame);frame=requestAnimationFrame(measure);};
  const observer=new ResizeObserver(schedule);observer.observe(container);observer.observe(nav);
  nav.querySelectorAll(':scope > a,:scope > button').forEach(item=>observer.observe(item));
  nav.addEventListener('scroll',schedule,{passive:true});measure();
  return()=>{cancelAnimationFrame(frame);observer.disconnect();nav.removeEventListener('scroll',schedule);};
 },[items]);
 useLayoutEffect(()=>{const nav=root.current,selected=nav?.querySelector<HTMLElement>('[aria-current="page"],[aria-selected="true"]');if(!nav||!selected)return;const left=selected.offsetLeft,right=left+selected.offsetWidth;if(left<nav.scrollLeft)nav.scrollLeft=left;else if(right>nav.scrollLeft+nav.clientWidth)nav.scrollLeft=right-nav.clientWidth;},[active,edges.overflow]);
 function scroll(direction:number){const nav=root.current;if(nav)nav.scrollBy({left:direction*Math.max(160,nav.clientWidth*.75),behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});}
 function keyDown(event:React.KeyboardEvent,index:number){
  const direction=event.key==='ArrowRight'?1:event.key==='ArrowLeft'?-1:0;
  const enabled=items.map((item,i)=>item.disabled?-1:i).filter(i=>i>=0);
  let next=event.key==='Home'?enabled[0]:event.key==='End'?enabled.at(-1):index;
  if(direction){for(let offset=1;offset<=items.length;offset++){const candidate=(index+direction*offset+items.length)%items.length;if(!items[candidate].disabled){next=candidate;break;}}}
  if(!direction&&event.key!=='Home'&&event.key!=='End')return;
  if(next===undefined||items[next]?.disabled||next===index)return;
  event.preventDefault();onSelect(items[next].id);root.current?.querySelectorAll<HTMLElement>('[role="tab"]')[next]?.focus({preventScroll:true});
 }
 return <div ref={shell} className={styles.shell} data-hb-process-overflow={edges.overflow||undefined}>
  {edges.overflow&&<button type="button" className={styles.scrollButton} aria-label="Cuộn các bước sang trái" title="Cuộn các bước sang trái" disabled={!edges.before} onClick={()=>scroll(-1)}><Icon name="chevron-left" size={16}/></button>}
  <div ref={root} className={styles.navigation} role={tabs?'tablist':'navigation'} aria-label={label} data-hb-process-navigation><TabUnderline activeKey={active}/>{items.map((item,index)=>{
  const selected=item.id===active,current=item.id===progressId,complete=index<completedThrough,progressTitle=current&&progressLabel?'Tiến độ hiện tại: '+progressLabel:complete?'Đã hoàn thành':undefined,content=<>{!item.overview&&<span className={styles.number} aria-hidden="true">{items[0]?.overview?index:index+1}</span>}<span className={styles.label}>{item.label.replace(/^\d+\.\s*/,'')}</span></>;
  return tabs?<button key={item.id} type="button" role="tab" id={baseId+'-tab-'+item.id} aria-controls={selected?baseId+'-panel-'+item.id:undefined} aria-selected={selected} aria-label={item.label} aria-description={progressTitle} title={progressTitle} data-hb-process-current={current||undefined} data-hb-process-complete={complete||undefined} tabIndex={selected?0:-1} disabled={item.disabled} onClick={()=>{if(!selected)onSelect(item.id);}} onKeyDown={event=>keyDown(event,index)}>{content}</button>:<a key={item.id} href={item.href} aria-label={item.label} aria-current={selected?'page':undefined} aria-description={progressTitle} title={progressTitle} data-hb-process-current={current||undefined} data-hb-process-complete={complete||undefined} onClick={event=>{if(!event.ctrlKey&&!event.metaKey&&!event.shiftKey&&!event.altKey){event.preventDefault();if(!selected)onSelect(item.id);}}}>{content}</a>;
 })}</div>
  {edges.overflow&&<button type="button" className={styles.scrollButton} aria-label="Cuộn các bước sang phải" title="Cuộn các bước sang phải" disabled={!edges.after} onClick={()=>scroll(1)}><Icon name="chevron" size={16}/></button>}
  <span className={styles.progressStatus} role="status">{progressId&&progressLabel?'Tiến độ hiện tại: '+progressLabel:''}</span>
 </div>;
}
