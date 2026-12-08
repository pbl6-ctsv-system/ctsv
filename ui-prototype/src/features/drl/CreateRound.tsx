import {useEffect,useRef,useState} from 'react';
import {Banner,Button,Input,Modal,Select} from '../../shared/ui/index.tsx';
import {CommandError,fieldError,LoadState,useDrlCommand,useDrlResource} from './api.tsx';
import type {DrlProps} from './api.tsx';
import type {Collection,FormSummary,Round,Semester} from './types.ts';
import {localSchedule,ScheduleFields,scheduleKeys,utcSchedule} from './ScheduleFields.tsx';

export function CreateRound({props,onClose,onSaved}:{props:DrlProps;onClose:()=>void;onSaved:(round:Round)=>void}) {
  const semesters=useDrlResource<Collection<Semester>>(props,'/danh-muc/hoc-ky?size=100');
  const forms=useDrlResource<Collection<FormSummary>>(props,'/danh-muc/bieu-mau?size=100');
  const [step,setStep]=useState<'info'|'schedule'>('info');
  const [title,setTitle]=useState(''),[code,setCode]=useState(''),[semesterId,setSemesterId]=useState(''),[formId,setFormId]=useState('');
  const [schedule,setSchedule]=useState(()=>{const day=86400000,now=Date.now();return localSchedule({selfStartsAt:new Date(now+day).toISOString(),commonSelfDeadline:new Date(now+7*day).toISOString(),classStartsAt:new Date(now+7*day).toISOString(),classDeadline:new Date(now+14*day).toISOString()});});
  const cmd=useDrlCommand(props),root=useRef<HTMLDivElement>(null);
  useEffect(()=>{const target=root.current?.querySelector<HTMLElement>(cmd.error?'[aria-invalid="true"]':'input,select');target?.focus();},[cmd.error,step]);
  const ready=!!(code.trim()&&title.trim()&&semesterId&&formId&&semesters.data&&forms.data&&!semesters.error&&!forms.error);
  async function save(){
    const result=await cmd.run<Round>('/dot','POST',{roundCode:code,title,semesterId,formVersionId:formId,schedule:utcSchedule(schedule)});
    if(result?.response)onSaved(result.response.data);
    else if(result?.error&&['roundCode','title','semesterId','formVersionId'].some(field=>fieldError(result.error,field)))setStep('info');
  }
  return <Modal open size="lg" title="Tạo đợt mới" onClose={()=>{if(!cmd.busy)onClose();}} footer={<>
    <Button disabled={cmd.busy} onClick={onClose}>Hủy</Button>
    {step==='schedule'?<><Button disabled={cmd.busy} onClick={()=>setStep('info')}>Quay lại thông tin</Button><Button variant="primary" loading={cmd.busy} disabled={!ready} onClick={()=>void save()}>Tạo đợt & chọn sinh viên</Button></>:<Button variant="primary" icon="arrow-right" disabled={!ready} onClick={()=>setStep('schedule')}>Tiếp tục đến lịch</Button>}
  </>}>
    <div className="dr-create-round dr-stack" ref={root}>
      <ol className="dr-step-indicator" aria-label="Các bước tạo đợt"><li aria-current={step==='info'?'step':undefined}><span>1</span>Thông tin đợt</li><li aria-current={step==='schedule'?'step':undefined}><span>2</span>Lịch thực hiện</li></ol>
      <CommandError error={cmd.error}/>
      {step==='info'?<>
        <p className="dr-note">Chọn học kỳ và phiên bản biểu mẫu đã niêm phong. Hai thông tin này được ghim khi tạo đợt.</p>
        {!semesters.data?<LoadState {...semesters}/>:!forms.data?<LoadState {...forms}/>:<div className="dr-form-grid">
          <Input label="Mã đợt" name="roundCode" value={code} disabled={cmd.busy} error={fieldError(cmd.error,'roundCode')} onChange={e=>setCode(e.target.value.toUpperCase())}/>
          <Select label="Học kỳ của đợt" name="semesterId" value={semesterId} disabled={cmd.busy} error={fieldError(cmd.error,'semesterId')} onChange={e=>setSemesterId(e.target.value)}><option value="">Chọn học kỳ</option>{semesters.data.items.map(s=><option key={s.semesterId} value={s.semesterId}>{s.label}</option>)}</Select>
          <div className="dr-full"><Input label="Tên đợt" name="title" value={title} disabled={cmd.busy} error={fieldError(cmd.error,'title')} onChange={e=>setTitle(e.target.value)}/></div>
          <div className="dr-full"><Select label="Phiên bản biểu mẫu đã niêm phong" name="formVersionId" value={formId} disabled={cmd.busy} error={fieldError(cmd.error,'formVersionId')} onChange={e=>setFormId(e.target.value)}><option value="">Chọn phiên bản bất biến</option>{forms.data.items.map(f=><option key={f.formVersionId} value={f.formVersionId}>{f.formCode} · v{f.formVersion} — {f.title}</option>)}</Select></div>
        </div>}
        <Banner title="Mỗi học kỳ chỉ có một đợt chưa công bố">Hệ thống kiểm lại điều kiện này khi tạo đợt. Sau khi tạo, bạn sẽ chọn sinh viên và phân công trước khi mở.</Banner>
      </>:<>
        <div className="dr-create-summary"><strong>{title}</strong><span>{code} · {semesters.data?.items.find(s=>s.semesterId===semesterId)?.label}</span><span>{forms.data?.items.find(f=>f.formVersionId===formId)?.formCode} · Phiên bản {forms.data?.items.find(f=>f.formVersionId===formId)?.formVersion}</span></div>
        <ScheduleFields value={schedule} onChange={setSchedule} editable={scheduleKeys} error={cmd.error} busy={cmd.busy}/>
        <p className="dr-note">Giờ Việt Nam (UTC+7). Bắt đầu SV &lt; Hết hạn SV ≤ Bắt đầu LT &lt; Hết hạn LT. Tạo đợt chưa mở cho sinh viên.</p>
      </>}
    </div>
  </Modal>;
}
