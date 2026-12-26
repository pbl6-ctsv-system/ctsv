import {statsUnits} from '../../api/statistics-math.mjs';

export function unitsDecimal(value){
 const negative=value<0n,absolute=negative?-value:value;
 const fraction=(absolute%1000000000000n).toString().padStart(12,'0').replace(/0+$/,'');
 return (negative?'-':'')+(absolute/1000000000000n)+(fraction?'.'+fraction:'');
}

/** Exact decimal arithmetic; Number is used only for bounded display coordinates. */
export function makeAxis(values){
 const units=values.map(statsUnits);
 let min=units.reduce((a,b)=>b<a?b:a,0n),max=units.reduce((a,b)=>b>a?b:a,0n);
 if(min===max)max=1000000000000n;
 const rough=(max-min+4n)/5n,power=10n**BigInt(rough.toString().length-1);
 const step=[1n,2n,5n,10n].map(n=>n*power).find(n=>n>=rough)??power*10n;
 min=min<0n?-(((-min+step-1n)/step)*step):0n;max=((max+step-1n)/step)*step;
 const ticks=[];for(let n=min;n<=max;n+=step)ticks.push(n);
 return {min,max,step,ticks};
}
export function axisRatio(value,axis){
 return Number(((value-axis.min)*1000000n)/(axis.max-axis.min))/1000000;
}
export function colorIndex(id){let hash=0;for(const c of id)hash=(hash*31+c.charCodeAt(0))>>>0;return hash%8;}
export function rankRows(rows){return rows.map(row=>({...row,units:statsUnits(row.value)})).sort((a,b)=>a.units===b.units?(a.id<b.id?-1:a.id>b.id?1:0):a.units>b.units?-1:1);}
