import {useLayoutEffect,useRef,type ReactNode} from 'react';
/** Read the actual MSSV column width, including auto-layout tables, to keep the next pinned column aligned. */
export function StudentTableRegion({className,label,children}:{className:string;label:string;children:ReactNode}){
 const region=useRef<HTMLDivElement>(null);
 useLayoutEffect(()=>{const element=region.current,column=element?.querySelector('[data-hb-sticky="id"]');if(!element||!column)return;const observer=new ResizeObserver(()=>element.style.setProperty('--hb-student-id-width',column.getBoundingClientRect().width+'px'));observer.observe(column);return()=>observer.disconnect();},[]);
 return <div ref={region} className={className} data-hb-student-table role="region" aria-label={label} tabIndex={0}>{children}</div>;
}
