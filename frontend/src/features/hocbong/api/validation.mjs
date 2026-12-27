// Runtime boundaries for HB wire; IDs/decimals never pass through Number.
export const invalid=()=>new Error('Phản hồi Học bổng không hợp lệ. Vui lòng thử lại.');
/** @param {unknown} value @returns {Record<string,unknown>|null} */
export const record=value=>typeof value==='object'&&value!==null&&!Array.isArray(value)?value:null;
/** @param {unknown} value @param {number} min @param {number} max @returns {value is number} */
export const integer=(value,min,max)=>Number.isSafeInteger(value)&&Number(value)>=min&&Number(value)<=max;
/** @param {unknown} value @returns {value is string} */
export const id=value=>typeof value==='string'&&/^[1-9][0-9]*$/.test(value)&&value.length<=19&&BigInt(value)<=9223372036854775807n;
/** @param {unknown} value */
export const nullableText=value=>value===null||typeof value==='string';
export function pageParams(page=0,size=20,maxSize=100){
 if(!integer(page,0,100000)||!integer(size,1,maxSize)||page*size>100000)throw new Error('Trang dữ liệu không hợp lệ.');
 return new URLSearchParams({page:String(page),size:String(size)});
}
/** @param {AbortSignal} [signal] */
export const requestSignal=signal=>signal?AbortSignal.any([signal,AbortSignal.timeout(20000)]):AbortSignal.timeout(20000);
