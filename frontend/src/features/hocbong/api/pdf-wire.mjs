import {record,id} from './validation.mjs';
export function isHbPdf(v){const f=record(v);return !!f&&id(f.id)&&typeof f.fileName==='string'&&f.contentType==='application/pdf'&&typeof f.size==='string'&&/^[1-9][0-9]*$/.test(f.size)&&BigInt(f.size)<=10000000n&&typeof f.sha256==='string'&&/^[a-f0-9]{64}$/.test(f.sha256)&&f.state==='ready';}
