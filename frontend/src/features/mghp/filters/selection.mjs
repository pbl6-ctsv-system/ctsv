const sessions=new WeakMap();

/** UI preference only. Every destination still loads its own permitted round options. */
export function managementRoundSelection(client){
 if(sessions.has(client))return sessions.get(client);
 let selected,account=client.accountId?.();
 function checkAccount(){const current=client.accountId?.();if(current!==account){selected=undefined;account=current;}}
 const store={
  get(){checkAccount();return selected;},
  set(id){checkAccount();selected=id;},
 };
 client.onSessionEnded?.(()=>{selected=undefined;});
 sessions.set(client,store);
 return store;
}
export function roundSelectionFor(client){return client?.mghpRoundSelection??null;}
export function rememberedRound(client,rounds){
 const id=roundSelectionFor(client)?.get();
 return id!==undefined&&(id===''||rounds.some(round=>round.id===id))?id:undefined;
}
