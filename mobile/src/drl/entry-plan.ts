import type {FormGroup} from './personal';

export function entryPlan(groups:FormGroup[],values:Record<string,string>){
  const ids:string[]=[];
  const hints=new Map<string,string[]>();
  const following=new Map<string,string>();
  for(const group of groups)for(const row of group.criteria){
    if(row.kind==='SCORING'){
      if(ids.length)following.set(ids[ids.length-1],row.criterionId);
      ids.push(row.criterionId);
    }else if(row.parentCriterionId){
      const lines=hints.get(row.parentCriterionId)??[];
      lines.push(row.content);
      hints.set(row.parentCriterionId,lines);
    }
  }
  return {hints,total:ids.length,filled:ids.filter(id=>!!values[id]).length,empty:ids.find(id=>!values[id]),
    next:(id:string)=>following.get(id)};
}
