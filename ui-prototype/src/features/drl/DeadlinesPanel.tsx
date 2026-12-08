import { useEffect, useRef, useState } from 'react';
import { Badge, Banner, Button, Card, FilterBar, Input, Modal, ReasonField, Select, StateView, Table } from '../../shared/ui/index.tsx';
import { CommandError, fieldError, fromLocalTime, LoadState, Pager, ReadError, toLocalTime, useDrlCommand, useDrlResource, vnTime } from './api.tsx';
import type { DrlProps } from './api.tsx';
import type { BallotDeadline, BallotDeadlineDetail, Collection, DeadlineAction, Round } from './types.ts';
const actionPaths:Record<DeadlineAction,string>={grantDeadline:'cap-han',updateDeadline:'sua-han',revokeDeadline:'huy-han'};
const actionLabels:Record<DeadlineAction,string>={grantDeadline:'Cấp hạn',updateDeadline:'Sửa hạn',revokeDeadline:'Hủy hạn'};
export function DeadlinesPanel({props,round,onRoundChanged}:{props:DrlProps;round:Round;onRoundChanged:()=>void}) {
  const [search,setSearch]=useState(''),[confirmed,setConfirmed]=useState(''),[query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(10),[selected,setSelected]=useState<{ballotId:string;action:DeadlineAction}|null>(null);
  const result=useDrlResource<Collection<BallotDeadline>>(props,`/dot/${round.roundId}/han-ca-nhan?page=${page}&size=${size}&${query}`);
  return <Card className="dr-deadlines" title="Gia hạn" description="Gia hạn cho từng sinh viên chưa xác nhận, thuộc lớp chưa chốt. Hạn hiệu lực là mốc muộn hơn giữa hạn SV chung và hạn riêng."><ReadError error={result.error} onRetry={result.reload}/><FilterBar onSubmit={event=>{event.preventDefault();setPage(0);setQuery(new URLSearchParams({search,...(confirmed?{selfConfirmed:confirmed}:{})}).toString());}}><Input label="Tìm SV hoặc lớp" value={search} type="search" placeholder="Mã SV, tên hoặc lớp…" onChange={e=>setSearch(e.target.value)}/><Select label="Xác nhận SV" value={confirmed} onChange={e=>setConfirmed(e.target.value)}><option value="">Tất cả phiếu</option><option value="false">Chưa xác nhận</option><option value="true">Đã xác nhận</option></Select><Button type="submit" icon="filter">Lọc phiếu</Button></FilterBar>
    {!result.data?<LoadState {...result}/>:<>{result.data.items.length?<Table caption="Hạn cá nhân của phiếu SV trong đợt" rows={result.data.items} rowKey={b=>b.ballotId} columns={[
      {key:'student',label:'Sinh viên / lớp',render:b=><div className="dr-cell"><strong>{b.studentName}</strong><code>{b.studentCode}</code><span>{b.classLabel}</span></div>},
      {key:'common',label:'Hạn SV chung',render:b=><span className="dr-time">{vnTime(b.commonSelfDeadline)}</span>},
      {key:'extended',label:'Hạn cá nhân',render:b=><span className="dr-time">{vnTime(b.extendedSelfDeadline)}</span>},
      {key:'effective',label:'Hạn hiệu lực',render:b=><strong className="dr-time">{vnTime(b.effectiveSelfDeadline)}</strong>},
      {key:'state',label:'Trạng thái phiếu / lớp',render:b=><div className="dr-cell"><Badge tone={b.selfConfirmed?'success':'neutral'}>{b.selfConfirmed?'Đã xác nhận':'Chưa xác nhận'}</Badge><span>{b.classLockedAt?'Lớp đã chốt':'Lớp chưa chốt'}</span></div>},
      {key:'actions',label:'Thao tác',render:b=><div className="dr-actions">{(['grantDeadline','updateDeadline','revokeDeadline'] as const).filter(action=>b.allowedActions.includes(action)).map(action=><Button key={action} size="sm" variant={action==='revokeDeadline'?'ghost':'secondary'} aria-label={`${actionLabels[action]} ${b.ballotId}`} disabled={result.loading||!!result.error} onClick={()=>setSelected({ballotId:b.ballotId,action})}>{actionLabels[action]}</Button>)}</div>},
    ]}/>:<StateView state="empty" title="Không có phiếu khớp bộ lọc" detail={round.status==='CREATED'?'Danh sách xét sẽ được triển khai ở Task 5.':undefined}/>}<Pager label="phiếu" page={result.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/></>}
    {selected&&<DeadlineModal key={selected.ballotId+selected.action} props={props} roundId={round.roundId} {...selected} onClose={()=>setSelected(null)} onSaved={()=>{setSelected(null);result.reload();onRoundChanged();}}/>}
  </Card>;
}
function DeadlineModal({props,roundId,ballotId,action,onClose,onSaved}:{props:DrlProps;roundId:string;ballotId:string;action:DeadlineAction;onClose:()=>void;onSaved:()=>void}) {
  const detail=useDrlResource<BallotDeadlineDetail>(props,`/dot/${roundId}/han-ca-nhan/${ballotId}`),cmd=useDrlCommand(props),[value,setValue]=useState(''),[reason,setReason]=useState(''),initialized=useRef(false),root=useRef<HTMLDivElement>(null);
  useEffect(()=>{if(detail.data&&!initialized.current){initialized.current=true;setValue(detail.data.extendedSelfDeadline?toLocalTime(detail.data.extendedSelfDeadline):'');}},[detail.data]);
  useEffect(()=>{if(cmd.error)root.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();},[cmd.error]);
  async function save(){const result=await cmd.run<BallotDeadlineDetail>(`/dot/${roundId}/han-ca-nhan/${ballotId}/${actionPaths[action]}`,'POST',{extendedSelfDeadline:action==='revokeDeadline'?null:fromLocalTime(value),reason:reason.trim()},detail.etag);if(result?.response)onSaved();}
  const allowed=detail.data?.allowedActions.includes(action);
  return <Modal open title={`${actionLabels[action]} cá nhân`} onClose={()=>{if(!cmd.busy)onClose();}} footer={<><Button disabled={cmd.busy} onClick={onClose}>Hủy</Button><Button variant={action==='revokeDeadline'?'danger':'primary'} disabled={!allowed||detail.loading||!!detail.error} loading={cmd.busy} onClick={()=>void save()}>Xác nhận {actionLabels[action].toLocaleLowerCase('vi')}</Button></>}>
    {!detail.data?<LoadState {...detail}/>:<div className="dr-stack" ref={root}><CommandError error={cmd.error} onReload={detail.reload}/><ReadError error={detail.error} onRetry={detail.reload}/><div className="dr-identity"><h3>{detail.data.studentName}</h3><p>{detail.data.studentCode} · {detail.data.classLabel}</p></div><dl className="dr-deadline-facts"><div><dt>Hạn SV chung</dt><dd>{vnTime(detail.data.commonSelfDeadline)}</dd></div><div><dt>Hạn cá nhân hiện hành</dt><dd>{vnTime(detail.data.extendedSelfDeadline)}</dd></div><div><dt>Hạn hiệu lực hiện hành</dt><dd>{vnTime(detail.data.effectiveSelfDeadline)}</dd></div><div><dt>Giới hạn hết hạn LT</dt><dd>{vnTime(detail.data.classDeadline)}</dd></div></dl>
      {!allowed&&<Banner tone="warning" title="Thao tác không còn phù hợp với phiếu hiện hành.">Phiếu đã xác nhận, lớp đã chốt hoặc hạn riêng đã thay đổi. Nội dung nhập và lý do vẫn được giữ.</Banner>}
      {action==='revokeDeadline'?<Banner tone="warning" title="Hủy đặt hạn riêng về null">Hạn hiệu lực trở về hạn SV chung. Thao tác không mở lại phiếu đã xác nhận và không thay mốc chốt lớp.</Banner>:<Input type="datetime-local" name="extendedSelfDeadline" label="Hạn cá nhân mới (giờ Việt Nam)" value={value} disabled={cmd.busy} error={fieldError(cmd.error,'extendedSelfDeadline')} hint="max(giờ server, hạn SV chung) < hạn mới ≤ hết hạn LT. Không áp khoảng đệm cố định 24 giờ." onChange={e=>setValue(e.target.value)}/>}
      <ReasonField value={reason} onChange={setReason} disabled={cmd.busy} error={fieldError(cmd.error,'reason')}/>
      {detail.data.deadlineHistory.length>0&&<section className="dr-audit"><h4>Lịch sử hạn riêng</h4><ol>{detail.data.deadlineHistory.map(a=><li key={a.auditId}><strong>{a.action==='CAP_HAN_SV'?'Cấp hạn':a.action==='SUA_HAN_SV'?'Sửa hạn':'Hủy hạn'} · {vnTime(a.createdAt)}</strong><span>{vnTime(a.before)} → {vnTime(a.after)}</span><p>{a.reason} · Người thực hiện #{a.actorUserId}</p></li>)}</ol></section>}
    </div>}
  </Modal>;
}

