/** @type {('semesterIds'|'policyCodes'|'states')[]} */
export const filterKeys=['semesterIds','policyCodes','states'];
export const selectionKey=value=>filterKeys.map(k=>[...value[k]].sort().join(',')).join('|');
export function exportQuery(filters,choices,{page,hash}={}){
 const q=new URLSearchParams();for(const k of filterKeys){const selected=[...filters[k]].sort(),all=[...choices[k]].sort();if(selected.join(',')!==all.join(','))q.set(k,selected.join(','));}
 if(page!==undefined){q.set('page',String(page));q.set('size','10');}if(hash)q.set('expectedDataHash',hash);return q;
}
export function restoreExport(search){const q=new URLSearchParams(search),raw=q.get('page');return {filters:Object.fromEntries(filterKeys.map(k=>[k,q.has(k)?q.get(k).split(','):null])),listed:q.get('listed')==='1',page:raw&&/^(0|[1-9][0-9]{0,8})$/.test(raw)?Number(raw):0};}
