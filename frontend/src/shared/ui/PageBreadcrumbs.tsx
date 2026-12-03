import {createContext,useContext,useLayoutEffect,useMemo,useRef,useState,type Dispatch,type SetStateAction,type ReactNode} from 'react';
export type PageCrumb={label:string;href?:string;onSelect?:()=>void};
type Trail={path:string;owner:symbol;items:PageCrumb[]};
const BreadcrumbContext=createContext<{trail:Trail|null;setTrail:Dispatch<SetStateAction<Trail|null>>}|null>(null);
// Features provide navigation metadata; AppShell owns rendering and the default trail.
export function PageBreadcrumbProvider({children}:{children:ReactNode}){
 const [trail,setTrail]=useState<Trail|null>(null),value=useMemo(()=>({trail,setTrail}),[trail]);
 return <BreadcrumbContext.Provider value={value}>{children}</BreadcrumbContext.Provider>;
}
export function usePageBreadcrumbs(items:PageCrumb[]|null){
 const context=useContext(BreadcrumbContext),setTrail=context?.setTrail,latest=useRef(items);latest.current=items;
 const path=window.location.pathname,signature=JSON.stringify(items?.map(({label,href})=>({label,href}))??null);
 useLayoutEffect(()=>{
  if(!setTrail||!latest.current)return;const owner=Symbol();
  setTrail({path,owner,items:latest.current.map((c,i)=>({...c,onSelect:c.onSelect?()=>latest.current?.[i]?.onSelect?.():undefined}))});
  return()=>setTrail(current=>current?.owner===owner?null:current);
 },[setTrail,path,signature]);
}
export function useCurrentBreadcrumbs(path:string){const context=useContext(BreadcrumbContext);return context?.trail?.path===path?context.trail.items:null;}
