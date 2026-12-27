export type TableOrder<K extends string=string>={key:K;direction:'asc'|'desc'}|null;
export function nextOrder<K extends string>(current:TableOrder<K>,key:K):TableOrder<K>;
export function compareText(a:string,b:string):number;
export function compareDecimal(a:string|number,b:string|number):number;
export function orderRows<T,K extends string>(rows:T[],order:TableOrder<K>,value:(row:T,key:K)=>string|number|null|undefined,compare?:(a:string|number,b:string|number)=>number):T[];
