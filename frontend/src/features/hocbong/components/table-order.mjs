const collator=new Intl.Collator('vi',{numeric:true,sensitivity:'base'});
const missing=v=>v===null||v===undefined||v==='';
export const nextOrder=(current,key)=>current?.key!==key?{key,direction:'asc'}:current.direction==='asc'?{key,direction:'desc'}:null;
export const compareText=(a,b)=>collator.compare(a,b);
// Canonical decimal strings remain exact, including signed money beyond Number.MAX_SAFE_INTEGER.
export function compareDecimal(a,b){
 const parts=value=>{const match=/^(-?)(\d+)(?:\.(\d+))?$/.exec(String(value));if(!match)throw new TypeError('Expected a canonical decimal');return {negative:match[1]==='-',whole:match[2],fraction:match[3]??''};};
 const x=parts(a),y=parts(b),scale=Math.max(x.fraction.length,y.fraction.length);
 const integer=p=>BigInt(p.whole+p.fraction.padEnd(scale,'0'))*(p.negative?-1n:1n);
 const left=integer(x),right=integer(y);return left<right?-1:left>right?1:0;
}
/** Sort the complete read view, never the underlying snapshot or draft. Missing values stay last. */
export function orderRows(rows,order,value,compare=compareText){
 if(!order)return rows;
 return rows.map((row,index)=>({row,index})).sort((a,b)=>{
  const x=value(a.row,order.key),y=value(b.row,order.key);
  if(missing(x)||missing(y))return missing(x)===missing(y)?a.index-b.index:missing(x)?1:-1;
  const result=compare(x,y);return (order.direction==='asc'?result:-result)||a.index-b.index;
 }).map(item=>item.row);
}
