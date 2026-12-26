import {useCallback,useLayoutEffect,useState} from 'react';

export function useChartWidth(){
 const [element,setElement]=useState<HTMLDivElement|null>(null),[width,setWidth]=useState(640);
 const ref=useCallback((node:HTMLDivElement|null)=>setElement(node),[]);
 useLayoutEffect(()=>{
  if(!element)return;
  const measure=()=>setWidth(Math.max(250,Math.round(element.clientWidth)));
  const observer=new ResizeObserver(measure);observer.observe(element);measure();return()=>observer.disconnect();
 },[element]);
 return {ref,width};
}
