// Adapted from Lucian UX/UI Prompt #048 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#048
import {useLayoutEffect,useRef} from 'react';
import styles from './TabUnderline.module.css';

/** Visual indicator only; its parent retains navigation and keyboard behavior. */
export function TabUnderline({activeKey,thickness=3}:{activeKey:string;thickness?:number}){
 const underlineRef=useRef<HTMLSpanElement>(null),positioned=useRef(false);
 useLayoutEffect(()=>{
  const underline=underlineRef.current,navigation=underline?.parentElement;
  if(!navigation||!underline)return;
  const update=()=>{
   const active=navigation.querySelector<HTMLElement>('[aria-current="page"],[role="tab"][aria-selected="true"]');
   if(!active){underline.style.visibility='hidden';return;}
   if(!positioned.current)underline.style.transition='none';
   Object.assign(underline.style,{width:`${active.offsetWidth}px`,transform:`translate(${active.offsetLeft}px,${active.offsetTop+active.offsetHeight-thickness}px)`,visibility:'visible'});
   if(!positioned.current){void underline.offsetWidth;underline.style.transition='';positioned.current=true;}
  };
  update();
  const observer=new ResizeObserver(update);observer.observe(navigation);
  navigation.querySelectorAll('a,button').forEach(item=>observer.observe(item));
  return()=>observer.disconnect();
 },[activeKey,thickness]);
 return <span ref={underlineRef} className={styles.underline} style={{height:thickness}} aria-hidden="true" data-hb-tab-underline/>;
}
