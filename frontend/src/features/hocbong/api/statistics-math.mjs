// Exact decimal values stay bigint. Only bounded SVG coordinates become Number.
export function statsDecimal(value){return typeof value==='string'&&/^-?(?:0|[1-9][0-9]{0,79})(?:\.[0-9]{1,12})?$/.test(value)&&!/^\-0(?:\.0+)?$/.test(value);}
export function statsUnits(value){
 if(!statsDecimal(value))throw new Error('Giá trị thống kê không hợp lệ.');
 const [whole,fraction='']=value.split('.');return BigInt(whole+fraction.padEnd(12,'0'));
}
export function chartScale(values){return values.reduce((max,v)=>{const n=statsUnits(v),a=n<0n?-n:n;return a>max?a:max;},0n);}
export function chartRatio(value,max){if(typeof max!=='bigint'||max<0n)throw new Error('Thang thống kê không hợp lệ.');const n=statsUnits(value),a=n<0n?-n:n;return max===0n?0:Number((a*10000n)/max)/10000;}
