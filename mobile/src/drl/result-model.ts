import type {PersonalItem} from './personal';
export function points(value:string|null){return value===null?'—':value.replace('.',',')}
export function resultColumns(item:PersonalItem){
  const self=item.draftState==='HIDDEN'?null:item.selfTotal;
  if(!item.published&&self===null&&item.classTotal===null&&item.officeTotal===null&&item.finalScore===null)return [];
  const columns=[
    {label:'Cá nhân',value:points(self)},
    {label:'Lớp',value:points(item.classTotal)},
  ];
  if(item.published||item.finalScore!==null)columns.push({label:'Điểm cuối',value:points(item.finalScore)});
  return columns;
}
