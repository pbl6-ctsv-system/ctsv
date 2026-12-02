import { Input } from '../../shared/ui/index.tsx';
import { fieldError, fromLocalTime, toLocalTime } from './api.tsx';
import type { Schedule } from './types.ts';
export const scheduleLabels:Record<keyof Schedule,string>={selfStartsAt:'Bắt đầu SV',commonSelfDeadline:'Hết hạn SV chung',classStartsAt:'Bắt đầu khung LT',classDeadline:'Hết hạn khung LT'};
export const scheduleKeys=(Object.keys(scheduleLabels) as (keyof Schedule)[]);
export type LocalSchedule=Record<keyof Schedule,string>;
export const localSchedule=(schedule:Schedule):LocalSchedule=>Object.fromEntries(scheduleKeys.map(key=>[key,toLocalTime(schedule[key])])) as LocalSchedule;
export const utcSchedule=(schedule:LocalSchedule):Schedule=>Object.fromEntries(scheduleKeys.map(key=>[key,fromLocalTime(schedule[key])])) as unknown as Schedule;
export function ScheduleFields({value,onChange,editable,error,busy=false}:{value:LocalSchedule;onChange:(next:LocalSchedule)=>void;editable:(keyof Schedule)[];error:Error|null;busy?:boolean}) {
  return <div className="dr-form-grid">{scheduleKeys.map(key=><Input key={key} type="datetime-local" name={key} label={scheduleLabels[key]+' (giờ Việt Nam)'} value={value[key]} disabled={busy||!editable.includes(key)} error={fieldError(error,'schedule.'+key)} hint={!editable.includes(key)?'Mốc đã khóa theo trạng thái hoặc khung LT.':undefined} onChange={event=>onChange({...value,[key]:event.target.value})}/>)}</div>;
}
