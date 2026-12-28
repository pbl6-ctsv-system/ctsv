export function scheduleSearch(raw:string, current:string, paused:boolean, apply:(q:string)=>void) {
 const q=raw.trim();
 if(paused||q===current)return ()=>{};
 const timer=setTimeout(()=>apply(q),300);
 return ()=>clearTimeout(timer);
}

// Keep originals for recalculating decisions after a page change or a change of selection.
export function retainChanges<T extends {resultId:string}>(seen:Map<string,T>,changes:readonly {resultId:string}[],visible:readonly T[]) {
 const keep=new Set(changes.map(c=>c.resultId));
 for(const row of visible)keep.add(row.resultId);
 for(const id of seen.keys())if(!keep.has(id))seen.delete(id);
}
