import type {Directory} from 'expo-file-system';
import type {Services} from '../home/Shell';
import type {Rights} from '../auth/rights';
import {sections} from './menu.ts';

export async function savePublication(client:Services,rights:Rights,id:string,active:()=>boolean,pick:()=>Promise<Directory>){
  if(!client.access.isCurrent(rights))throw Error('STALE');
  const folder=await pick();
  // Returning from the picker also triggers AppState's refresh. Join that request.
  if(!active())throw Error('CLOSED');
  await client.access.load();
  const state=client.access.getState();
  if(!active()||state.status!=='ready'||state.rights.identity.userId!==rights.identity.userId||
    !sections(state.rights).includes('publications'))throw Error('DENIED');
  const bytes=await client.session.publishedPdf(id);
  if(!active()||!client.access.isCurrent(state.rights))throw Error('STALE');
  const file=folder.createFile('KKHT-'+id+'-'+Date.now()+'.pdf','application/pdf');
  await file.write(bytes);
}
