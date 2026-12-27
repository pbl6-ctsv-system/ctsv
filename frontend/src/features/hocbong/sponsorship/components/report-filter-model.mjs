export function academicYear(start){return String(start).padStart(4,'0')+'-'+String(start+1).padStart(4,'0');}
export function yearWindow(start){const first=Math.max(1,Math.min(9987,1+Math.floor((start-1)/12)*12));return Array.from({length:12},(_,i)=>first+i);}
export function matchesScholarship(row,query,year=''){
 const normalize=value=>value.normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/[đĐ]/g,'d').toLocaleLowerCase('vi').replace(/[^a-z0-9]+/g,' ').trim();
 const words=normalize(query).split(/\s+/).filter(Boolean),text=normalize(row.title+' '+row.academicYear);
 return (!year||row.academicYear===year)&&words.every(word=>text.includes(word));
}
