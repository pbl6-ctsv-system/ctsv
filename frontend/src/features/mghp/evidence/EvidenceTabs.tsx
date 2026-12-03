import {useRef,type ReactNode} from 'react';
import css from './Evidence.module.css';

export function EvidenceTabs({id,label,items,value,change,disabled=false}:{id:string;label:string;items:readonly {id:string;label:string}[];value:string;change:(id:string)=>void;disabled?:boolean}){
 const buttons=useRef<(HTMLButtonElement|null)[]>([]);
 return <div className={css.sectionTabs} role="tablist" aria-label={label}>{items.map((item,index)=><button key={item.id} ref={node=>{buttons.current[index]=node;}} type="button" role="tab" id={`${id}-tab-${item.id}`} aria-controls={`${id}-panel-${item.id}`} aria-selected={value===item.id} tabIndex={value===item.id?0:-1} disabled={disabled} onClick={()=>change(item.id)} onKeyDown={e=>{
  const next=e.key==='ArrowRight'?(index+1)%items.length:e.key==='ArrowLeft'?(index+items.length-1)%items.length:e.key==='Home'?0:e.key==='End'?items.length-1:null;
  if(next!==null){e.preventDefault();change(items[next].id);buttons.current[next]?.focus();}
 }}>{item.label}</button>)}</div>;
}
export function EvidencePanel({id,name,active,children}:{id:string;name:string;active:string;children:ReactNode}){
 return <div className={css.tabPanel} role="tabpanel" id={`${id}-panel-${name}`} aria-labelledby={`${id}-tab-${name}`} hidden={active!==name}>{children}</div>;
}
