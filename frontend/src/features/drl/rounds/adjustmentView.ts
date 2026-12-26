export const displayScore = (value:string) => value.replace('.',',');
export function difference(before:string,after:string) {
  const n = Math.round(Number(after)*10) - Math.round(Number(before)*10);
  return n ? (n > 0 ? '+' : '−') + displayScore((Math.abs(n)/10).toFixed(1)) : '';
}
