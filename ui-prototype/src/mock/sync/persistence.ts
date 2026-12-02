import type { SyncPersistence } from './MockSyncBackend.ts';
/** Operational mock data only. No identity, token or authorization snapshot is stored. */
export function tabSyncPersistence(): SyncPersistence | undefined {
  if(typeof window==='undefined')return undefined;
  return {load:()=>window.sessionStorage.getItem('ctsv.prototype.sync.v1'),save:value=>window.sessionStorage.setItem('ctsv.prototype.sync.v1',value)};
}
