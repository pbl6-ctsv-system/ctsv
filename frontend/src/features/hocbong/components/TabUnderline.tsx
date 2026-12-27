// Adapted from Lucian UX/UI Prompt #048 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#048
import {useLayoutEffect,useRef} from 'react';
import styles from './TabUnderline.module.css';

/** Visual indicator only; its parent retains navigation and keyboard behavior. */
export function TabUnderline({activeKey,thickness=3}:{activeKey:string;thickness?:number}){
 const underlineRef=useRef<HTMLSpanElement>(null),metricRef=useRef<HTMLSpanElement>(null),positioned=useRef(false);
 useLayoutEffect(()=>{
  const underline=underlineRef.current,metric=metricRef.current,navigation=underline?.parentElement;
  if(!navigation||!underline||!metric)return;
  const update=()=>{
   const active=navigation.querySelector<HTMLElement>('[aria-current="page"],[role="tab"][aria-selected="true"]');
   if(!active||active.offsetWidth===0){underline.style.visibility='hidden';positioned.current=false;return;}
   if(!positioned.current)underline.style.transition='none';
   // Measure in the indicator's own coordinate system, including ancestor zoom.
   // A 100px base avoids magnifying fractional-pixel rounding of a 1px line.
   const box=metric.getBoundingClientRect(),target=active.getBoundingClientRect();
   const scaleX=box.width/100,scaleY=box.height/10;
   if(!scaleX||!scaleY)return;
   const left=(target.left-box.left)/scaleX,bottom=(target.bottom-box.top)/scaleY;
   Object.assign(underline.style,{transform:`translate(${left}px,${bottom-thickness}px) scaleX(${target.width/(100*scaleX)})`,visibility:'visible'});
   if(!positioned.current){void underline.offsetWidth;underline.style.transition='';positioned.current=true;}
  };
  update();
  const observer=new ResizeObserver(update);observer.observe(navigation);observer.observe(metric);
  navigation.querySelectorAll('a,button').forEach(item=>observer.observe(item));
  window.addEventListener('resize',update);
  return()=>{observer.disconnect();window.removeEventListener('resize',update);};
 },[activeKey,thickness]);
 return <><span ref={metricRef} className={styles.metric} aria-hidden="true"/><span ref={underlineRef} className={styles.underline} style={{height:thickness}} aria-hidden="true" data-hb-tab-underline/></>;
}
