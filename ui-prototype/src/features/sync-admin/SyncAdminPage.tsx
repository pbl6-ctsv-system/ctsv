import { useEffect, useRef, useState } from 'react';
import { Badge, Banner, Button, Modal, Select, StateView, Tabs } from '../../shared/ui/index.tsx';
import { message, syncRequest, useOverview } from './api.tsx';
import type { SyncAdminProps } from './api.tsx';
import type { Scenario, Scope, SyncGroup, SyncIssue, SyncPlan } from './types.ts';
import { RunConfirmation } from './RunConfirmation.tsx';
import { SyncToolbar } from './SyncToolbar.tsx';
import { ResourceSummary } from './ResourceSummary.tsx';
import { Resources, initialResourceFilters } from './Resources.tsx';
import { Groups, initialGroupFilters } from './Groups.tsx';
import { History } from './History.tsx';
import { LaunchDialog } from './LaunchDialog.tsx';
import { time } from './api.tsx';
import './sync-admin.css';
export function SyncAdminPage(props:SyncAdminProps) {
  const [startedRun,setStartedRun]=useState<SyncGroup|null>(null);
  const {data,error,reload}=useOverview(props,startedRun?.groupId);
  const [tab,setTab]=useState('resources'),[resourceFilters,setResourceFilters]=useState(initialResourceFilters),[groupFilters,setGroupFilters]=useState(initialGroupFilters);
  const [plan,setPlan]=useState<SyncPlan|null>(null),[launch,setLaunch]=useState(false),[simulating,setSimulating]=useState(false),[conditions,setConditions]=useState(false);
  const [pending,setPending]=useState(false),[actionError,setActionError]=useState(''),[issue,setIssue]=useState<SyncIssue|null>(null),[selectedGroup,setSelectedGroup]=useState(''),[scenario,setScenario]=useState<Scenario>('RECOVERY');
  const controller=useRef<AbortController|null>(null),locked=useRef(false);
  useEffect(()=>()=>controller.current?.abort(),[]);
  async function preview(scope:Scope,resourceCode?:string,retryOfGroupId?:string) {
    if(locked.current)return;
    locked.current=true;setPending(true);setActionError('');
    const current=new AbortController();controller.current=current;
    try {
      const query=new URLSearchParams({scope,...(resourceCode?{resourceCode}:{}),...(retryOfGroupId?{retryOfGroupId}:{})});
      const result=await syncRequest<SyncPlan>(props,'/ke-hoach?'+query,{signal:current.signal});
      if(!current.signal.aborted){setLaunch(false);setPlan(result.data);}
    }catch(failure){if(!current.signal.aborted)setActionError(message(failure));}
    finally{locked.current=false;if(!current.signal.aborted)setPending(false);}
  }
  async function simulate() {
    if(locked.current)return;
    locked.current=true;setPending(true);setActionError('');
    const current=new AbortController();controller.current=current;
    try{await syncRequest(props,'/mo-phong',{method:'POST',body:{scenario},signal:current.signal});if(!current.signal.aborted){setSimulating(false);reload();}}
    catch(failure){if(!current.signal.aborted)setActionError(message(failure));}
    finally{locked.current=false;if(!current.signal.aborted)setPending(false);}
  }
  if(!data)return <StateView state={error?'error':'loading'} title={error?'Không tải được Đồng bộ':undefined} detail={error||undefined} onRetry={error?reload:undefined}/>;
  const canLaunch=data.allowedActions.some(action=>['runDrl','runAll'].includes(action))||data.groups.some(g=>g.allowedActions.includes('retry'));
  const acceptedRun=startedRun?(data.groups.find(group=>group.groupId===startedRun.groupId)??startedRun):undefined;
  const currentRun=acceptedRun?.status==='RUNNING'?acceptedRun:data.groups.find(group=>group.status==='RUNNING')??acceptedRun??data.groups[0];
  const running=currentRun?.status==='RUNNING';
  return <div className="sync-admin page-stack">
    <SyncToolbar group={currentRun} resources={data.resources} running={running} busy={pending} canLaunch={canLaunch} stale={!!error} onRun={()=>{setActionError('');setLaunch(true);}} onScenario={()=>{setScenario(data.scenario);setActionError('');setSimulating(true);}} onDetails={()=>{if(currentRun){setSelectedGroup(currentRun.groupId);setGroupFilters(initialGroupFilters);setTab('groups');}}}/>
    {(error||actionError)&&!launch&&!simulating&&<Banner tone="danger" title={actionError||error} action={<Button size="sm" onClick={()=>{setActionError('');reload();}}>Đọc lại trạng thái</Button>}>Chỉ đọc lại dữ liệu; không tự gửi lại lệnh chạy.</Banner>}
    <Tabs label="Quản trị đồng bộ CTSV" value={tab} onChange={setTab} items={[
      {id:'resources',label:`Tài nguyên (${data.resources.length})`,content:<Resources rows={data.resources} filters={resourceFilters} onFilter={setResourceFilters} busy={pending} onRun={code=>void preview('SINGLE',code)} onIssue={setIssue} summary={<ResourceSummary data={data} status={resourceFilters.status} onFilter={status=>setResourceFilters({...initialResourceFilters,status})} onGroups={()=>{setGroupFilters({...initialGroupFilters,status:'RUNNING'});setSelectedGroup('');setTab('groups');}} onConditions={()=>setConditions(true)}/>}/>},
      {id:'groups',label:'Gói & Tiến độ',content:<Groups active={tab==='groups'} overview={data} selectedId={selectedGroup} onSelect={setSelectedGroup} filters={groupFilters} onFilter={setGroupFilters} busy={pending} onRetry={group=>void preview(group.scope,undefined,group.groupId)} onIssue={setIssue}/>},
      {id:'history',label:'Lịch sử lượt',content:<History props={props} overview={data} active={tab==='history'} onIssue={setIssue}/>},
    ]}/>
    {launch&&<LaunchDialog overview={data} busy={pending} error={actionError} onClose={()=>setLaunch(false)} onPreview={(scope,resource,retry)=>void preview(scope,resource,retry)}/>}
    {plan&&<RunConfirmation key={plan.planToken} props={props} plan={plan} onClose={()=>setPlan(null)} onAccepted={group=>{setStartedRun(group);setSelectedGroup('');setGroupFilters(initialGroupFilters);setPlan(null);reload();}} onRefresh={()=>{const old=plan;setPlan(null);void preview(old.scope,old.resourceCode,old.retryOfGroupId);}}/>}
    <Modal open={simulating} title="Kịch bản giả lập" onClose={()=>{if(!pending)setSimulating(false);}} footer={<><Button disabled={pending} onClick={()=>setSimulating(false)}>Hủy</Button><Button variant="primary" loading={pending} disabled={!data.allowedActions.includes('simulate')} onClick={()=>void simulate()}>Áp dụng kịch bản</Button></>}>
      <div className="sy-modal-stack">{actionError&&<Banner tone="danger" title={actionError}/>}<Badge icon="database">Nguồn mẫu · Chưa kết nối Đào tạo thật</Badge><Select label="Kịch bản nguồn" value={scenario} disabled={pending} onChange={e=>setScenario(e.target.value as Scenario)}><option value="RECOVERY">Nguồn ổn định · Phục hồi lên 15/15</option><option value="EPOCH_CHANGED">SOURCE_EPOCH_CHANGED · Chặn trước lượt</option><option value="INTERRUPTED">INTERRUPTED · Worker dừng giữa gói</option></Select><p className="sy-note">Áp dụng chỉ đổi phản hồi nguồn mẫu. Sau đó kích hoạt Gói ĐRL để kiểm thử; chọn nguồn ổn định và chạy lại phần chưa đạt để phục hồi.</p>{!data.allowedActions.includes('simulate')&&<Banner tone="warning" title="Chờ gói đang chạy kết thúc trước khi đổi kịch bản."/>}</div>
    </Modal>
    <Modal open={conditions} title="Điều kiện sẵn sàng của gói ĐRL" onClose={()=>setConditions(false)} footer={<Button onClick={()=>setConditions(false)}>Đóng</Button>}><div className="sy-modal-stack"><Badge tone={data.readiness.ready?'success':'warning'}>{`${data.readiness.completed}/15 tài nguyên đủ điều kiện`}</Badge><p className="sy-note">{data.readiness.reason}</p><ul className="sy-conditions"><li>Đủ 10 tài nguyên cốt lõi và 5 cha bắt buộc; có baseline cùng epoch nguồn.</li><li>Không có gói giữ phạm vi phụ thuộc hoặc dữ liệu ghi dở sau lỗi/gián đoạn.</li><li>Đường đọc 2 tiếp tục theo quyền hiện hành.</li></ul><p className="sy-note">{data.persistence}</p></div></Modal>
    <Modal open={!!issue} title="Chi tiết lỗi đồng bộ" onClose={()=>setIssue(null)} footer={<Button onClick={()=>setIssue(null)}>Đóng</Button>}>{issue&&<div className="sy-error-detail"><Badge tone="danger">{issue.code}</Badge><p>{issue.message}</p><dl><div><dt>Giai đoạn</dt><dd>{issue.stage==='PRE_RUN'?'Trước lượt · Không tạo lượt export':'Trong lượt export'}</dd></div><div><dt>Gói</dt><dd><code>{issue.groupId}</code></dd></div><div><dt>Ghi nhận (VN)</dt><dd>{time(issue.at)}</dd></div><div><dt>Khắc phục</dt><dd>{issue.remedy}</dd></div></dl><p className="sy-note">Chi tiết đã lọc thông tin nhạy cảm; không có token, chuỗi kết nối hay bản ghi nguồn.</p></div>}</Modal>
  </div>;
}
