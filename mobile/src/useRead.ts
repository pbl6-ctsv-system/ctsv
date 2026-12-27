import {useEffect,useState} from 'react';

// The caller memoizes the read for the current identity, object and filters.
// A previous response is hidden during render, before cleanup effects run.
export function useRead<T>(read:()=>Promise<T>){
  const [attempt,retry]=useState(0);
  const [result,set]=useState<{read:()=>Promise<T>;attempt:number;value?:T;failed?:boolean;denied?:boolean}>();
  useEffect(()=>{
    let current=true;
    read().then(value=>{if(current)set({read,attempt,value})},error=>{
      if(current)set({read,attempt,failed:true,denied:[401,403,404].includes(error?.status)});
    });
    return ()=>{current=false};
  },[read,attempt]);
  return {...(result?.read===read&&result.attempt===attempt?result:{}),retry:()=>retry(n=>n+1)};
}
