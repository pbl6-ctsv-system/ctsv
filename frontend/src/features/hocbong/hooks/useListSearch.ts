import {useEffect,useState} from 'react';
import {scheduleSearch} from './listPerformance';

export function useListSearch(raw:string,current:string,setQuery:(value:string)=>void,setPage:(page:number)=>void,paused=false){
 const [composing,setComposing]=useState(false);
 useEffect(()=>scheduleSearch(raw,current,paused||composing,value=>{
  setQuery(value);
  setPage(0);
 }),[raw,current,paused,composing,setQuery,setPage]);
 return {onCompositionStart:()=>setComposing(true),onCompositionEnd:()=>setComposing(false)};
}
