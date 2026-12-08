import type { ApiResponse } from '../../shared/api/ApiClient.ts';
import { useEffect, useRef, useState } from 'react';
import { Banner, Button, Card, ReasonField } from '../../shared/ui/index.tsx';
import { readHeader } from '../../shared/api/ApiClient.ts';
import { CommandError, drlRequest, fieldError, message, useDrlCommand, useServerNow, vnTime } from './api.tsx';
import type { DrlProps } from './api.tsx';
import type { Round } from './types.ts';
import { localSchedule, ScheduleFields, utcSchedule } from './ScheduleFields.tsx';
export function SchedulePanel({props,round,etag,serverTime,receivedAt,onSaved,blocked=false}:{props:DrlProps;round:Round;etag:string;serverTime:string;receivedAt:number;onSaved:(response:ApiResponse<Round>)=>void;blocked?:boolean}) {
  const [base,setBase]=useState(round),[token,setToken]=useState(etag),[value,setValue]=useState(()=>localSchedule(round.schedule)),[reason,setReason]=useState(''),[reading,setReading]=useState(false),[readError,setReadError]=useState<Error|null>(null),[notice,setNotice]=useState(false);
  const cmd=useDrlCommand(props),root=useRef<HTMLDivElement>(null),reader=useRef<AbortController|null>(null),now=useServerNow(serverTime,receivedAt);
  useEffect(()=>()=>reader.current?.abort(),[]);
  useEffect(()=>{if(cmd.error)root.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();},[cmd.error]);
  const editable=(blocked?[]:base.editableScheduleFields).filter(key=>now<Date.parse(base.schedule.classStartsAt)||key==='classDeadline');
  async function reload(){setReading(true);setReadError(null);const controller=new AbortController();reader.current=controller;try{const result=await drlRequest<Round>(props,'/dot/'+round.roundId,{signal:controller.signal});if(!controller.signal.aborted){setBase(result.data);setToken(readHeader(result.headers,'etag')??'');setNotice(true);cmd.clearError();}}catch(failure){if(!controller.signal.aborted)setReadError(new Error(message(failure)));}finally{if(!controller.signal.aborted)setReading(false);}}
  async function save(){const result=await cmd.run<Round>(`/dot/${round.roundId}/lich`,'PATCH',{...utcSchedule(value),reason:reason.trim()},token);if(result?.response)onSaved(result.response);}
  return <Card className="dr-schedule" title="Khung lịch tuần tự" description="Giờ Việt Nam (UTC+7) · Bắt đầu SV < Hết hạn SV ≤ Bắt đầu LT < Hết hạn LT"><div className="dr-padded dr-stack" ref={root}><CommandError error={cmd.error} onReload={()=>void reload()}/>{readError&&<Banner tone="danger" title={readError.message} action={<Button onClick={()=>void reload()}>Thử đọc lại</Button>}/>}{notice&&<Banner title="Đã đọc bản mới nhất; nội dung nhập và lý do được giữ nguyên.">Rà soát lịch trước khi lưu lại. Thao tác đọc lại không gửi lệnh ghi.</Banner>}
    {round.status==='PUBLISHED'?<Banner title="Đợt đã công bố · Lịch chỉ đọc"/>:now>=Date.parse(base.schedule.classStartsAt)&&<Banner title="Khung LT đã bắt đầu">Các mốc SV và đầu khung LT đã khóa. Dùng hạn cá nhân cho phiếu chưa xác nhận hoặc gia hạn kết thúc khung LT.</Banner>}
    <ScheduleFields value={value} onChange={setValue} editable={editable} error={cmd.error} busy={cmd.busy||reading}/>
    <p className="dr-note">{base.activePersonalDeadlineCount} hạn cá nhân đang hiệu lực{base.latestActivePersonalDeadline?` · Hạn muộn nhất ${vnTime(base.latestActivePersonalDeadline)}`:''}. Không cắt hạn riêng khi đổi lịch.</p>
    {base.allowedActions.includes('update')&&<><ReasonField value={reason} onChange={setReason} disabled={cmd.busy||reading||blocked} error={fieldError(cmd.error,'reason')}/><div className="dr-actions"><Button variant="primary" loading={cmd.busy} disabled={reading||blocked} onClick={()=>void save()}>Lưu lịch</Button><span className="dr-note">Ghi theo phiên bản đợt đã đọc; không thay học kỳ hay biểu mẫu.</span></div></>}
  </div></Card>;
}

