import {access,type Rights} from '../auth/rights.ts';
export type Section='offers'|'applications'|'publications';
export function sections(rights:Rights){
  const available:Section[]=[];
  const can=(code:string)=>['ACTIVE','HISTORY_ONLY'].includes(access(rights,'HOC_BONG','CA_NHAN',code));
  if(can('hocbong.taitro.self.read'))available.push('offers','applications');
  if(can('hocbong.kkht.result.read'))available.push('publications');
  return available;
}
