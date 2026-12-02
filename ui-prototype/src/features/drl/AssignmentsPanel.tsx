import {useEffect,useState} from 'react';
import {Badge,Banner,Button,Card,Input,Modal,ReasonField,StateView,Table} from '../../shared/ui/index.tsx';
import {fieldError,LoadState,ReadError,useDrlCommand,useDrlResource,vnTime} from './api.tsx';
import type {DrlProps} from './api.tsx';
import type {Round} from './types.ts';
import type {AssignmentCollection,AssignmentRole,AssignmentSlot,ClassAssignment,FacultyAssignment} from './organizationTypes.ts';
import {PersonPicker,roleLabel,OrganizationError} from './OrganizationCommon.tsx';
import {FacultyNavigation} from './FacultyNavigation.tsx';
import {DataRegion} from './DataRegion.tsx';
interface EditScope {kind:'lop'|'khoa';id:string;role:AssignmentRole;viewOnly?:boolean}
const missingSlot=(slot:AssignmentSlot)=>!slot.person||!slot.person.eligible;
export function AssignmentsPanel({props,round,etag,onChanged}:{props:DrlProps;round:Round;etag:string;onChanged:()=>void}) {
  const result=useDrlResource<AssignmentCollection>(props,`/dot/${round.roundId}/phan-cong?size=100`);
  const [unit,setUnit]=useState(''),[search,setSearch]=useState(''),[onlyMissing,setOnlyMissing]=useState(false);
  const [editing,setEditing]=useState<EditScope|null>(null),[confirm,setConfirm]=useState<'suggest'|'open'|null>(null);
  const cmd=useDrlCommand(props);
  const selected=result.data?.items.find(f=>f.unitId===unit)??result.data?.items[0];
  const normalize=(value:string)=>value.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{Diacritic}/gu,'').replaceAll('đ','d');
  const classes=(selected?.classes??[]).filter(c=>(!onlyMissing||missingSlot(c.leader)||missingSlot(c.advisor))&&normalize(c.classLabel).includes(normalize(search)));
  async function run(){const response=await cmd.run(`/dot/${round.roundId}/${confirm==='open'?'mo-dot':'goi-y'}`,'POST',{},etag);if(response?.response){setConfirm(null);result.reload();onChanged();}}
  function confirmAction(action:'suggest'|'open'){cmd.clearError();setConfirm(action);}
  function personCell(slot:AssignmentSlot,id:string,kind:'lop'|'khoa') {
    return <div className="dr-cell"><strong className={missingSlot(slot)?'dr-missing-label':''}>{slot.person?.name??'Chưa phân công'}</strong>
      {slot.person&&<span>{slot.person.code} · {slot.person.jobTitle}</span>}
      {slot.person&&!slot.person.eligible&&<span className="dr-missing-label">{slot.person.reason}</span>}
      {slot.blockedReason&&<span className="dr-blocked">{slot.blockedReason}</span>}
      {slot.allowedActions.length>0&&<Button size="sm" disabled={result.loading||!!result.error} aria-label={`${slot.allowedActions.includes('reassign')?'Thay':'Chọn'} ${roleLabel(slot.role)} ${id}`} onClick={()=>setEditing({kind,id,role:slot.role})}>{slot.allowedActions.includes('reassign')?'Thay người':'Chọn / Sửa'}</Button>}
    </div>;
  }
  return <Card className="dr-assignments" title="Phân công & Mở đợt" description="Rà soát Đại diện Khoa, lớp trưởng và GVCN theo từng Khoa." action={<div className="dr-actions">
    {result.data?.allowedActions.includes('update')&&<Button disabled={result.loading||!!result.error} onClick={()=>confirmAction('suggest')}>Gợi ý theo lô</Button>}
    {round.allowedActions.includes('open')&&result.data?.meta.canOpen&&<Button variant="primary" disabled={result.loading||!!result.error} onClick={()=>confirmAction('open')}>Mở đợt</Button>}
  </div>}>
    {result.data&&<><div className="dr-selection-summary"><strong>{result.data.meta.studentCount} sinh viên</strong><span>{result.data.items.length} Khoa</span><span>{result.data.items.reduce((n,f)=>n+f.classes.length,0)} lớp</span><Badge tone={result.data.meta.missingCount?'warning':'success'}>{result.data.meta.missingCount?`${result.data.meta.missingCount} vị trí cần bổ sung`:'Đủ phân công'}</Badge></div>
      {!result.data.meta.sourceReady&&<div className="dr-panel-note"><Banner title="Nguồn chưa sẵn sàng cho phân công mới">{result.data.meta.sourceReason} Phân công đã gắn vẫn xem được.</Banner></div>}
    </>}
    <DataRegion {...result} hasData={!!result.data} onRetry={result.reload}>
      {result.data&&<div className="dr-faculty-layout">
        <FacultyNavigation value={selected?.unitId??''} onChange={id=>{setUnit(id);setSearch('');}} items={result.data.items.map(f=>({id:f.unitId,label:f.unitLabel,count:f.classes.length,description:`${f.classes.reduce((n,c)=>n+c.studentCount,0)} sinh viên · ${f.classes.length} lớp`,missing:Number(missingSlot(f.representative))+f.classes.reduce((n,c)=>n+Number(missingSlot(c.leader))+Number(missingSlot(c.advisor)),0)}))}/>
        <div className="dr-faculty-content">{selected?<>
          <div className="dr-faculty-content-heading"><div><h3>{selected.unitLabel}</h3><p>{selected.classes.length} lớp trong đợt</p></div><Button size="sm" variant="ghost" onClick={()=>setEditing({kind:'khoa',id:selected.facultyRoundId,role:'REPRESENTATIVE',viewOnly:true})}>Lịch sử Khoa</Button></div>
          <div className="dr-representative"><div><span>Đại diện Khoa</span>{personCell(selected.representative,selected.facultyRoundId,'khoa')}</div></div>
          <div className="dr-class-toolbar"><Input label="Tìm lớp trong Khoa" type="search" placeholder="Tên lớp…" value={search} onChange={e=>setSearch(e.target.value)}/><Button aria-pressed={onlyMissing} onClick={()=>setOnlyMissing(v=>!v)}>{onlyMissing?'Đang lọc lớp thiếu người':'Lớp còn thiếu người'}</Button></div>
          {classes.length?<Table caption="Phân công LT và GVCN theo lớp–đợt" rows={classes} rowKey={c=>c.classRoundId} columns={[
            {key:'class',label:'Lớp đánh giá',render:c=><div className="dr-cell"><strong>{c.classLabel}</strong><span>{c.studentCount} sinh viên</span>{(missingSlot(c.leader)||missingSlot(c.advisor))&&<Badge tone="warning">Chưa đủ người</Badge>}</div>},
            {key:'leader',label:'Lớp trưởng',render:c=>personCell(c.leader,c.classRoundId,'lop')},
            {key:'advisor',label:'GVCN',render:c=>personCell(c.advisor,c.classRoundId,'lop')},
            {key:'history',label:'Lịch sử',render:c=><Button size="sm" variant="ghost" onClick={()=>setEditing({kind:'lop',id:c.classRoundId,role:'ADVISOR',viewOnly:true})}>Xem lịch sử</Button>},
          ]}/>:<StateView state="empty" title="Không có lớp khớp bộ lọc"/>}
        </>:<StateView state="empty" title="Chưa có Khoa trong đợt" detail="Chọn sinh viên tại Danh sách xét để hình thành các lớp và Khoa cần phân công."/>}</div>
      </div>}
    </DataRegion>
    {round.status==='CREATED'&&result.data&&<div className="dr-panel-note"><p className="dr-note">{result.data.meta.canOpen?'Đủ điều kiện mở đợt. Hệ thống sẽ kiểm lại danh sách, nguồn và phân công trước khi mở.':'Để mở đợt: có ít nhất một SV, đủ người ở mọi phạm vi và nguồn sẵn sàng 15/15.'} Gợi ý theo lô chỉ điền vị trí trống.</p></div>}
    <Modal open={!!confirm} title={confirm==='open'?'Mở đợt đánh giá':'Gợi ý theo lô'} onClose={()=>{if(!cmd.busy)setConfirm(null);}} footer={<><Button disabled={cmd.busy} onClick={()=>setConfirm(null)}>Hủy</Button><Button variant="primary" loading={cmd.busy} onClick={()=>void run()}>{confirm==='open'?'Xác nhận mở đợt':'Áp dụng gợi ý vào vị trí trống'}</Button></>}>
      <div className="dr-stack"><OrganizationError error={cmd.error} onRetry={()=>{onChanged();result.reload();}}/>{cmd.error&&<Button onClick={()=>{onChanged();result.reload();}}>Đọc lại trạng thái</Button>}<p className="dr-note">{confirm==='open'?'Mở đợt cho sinh viên theo lịch đã thiết lập. Hệ thống kiểm lại nguồn, danh sách và toàn bộ phân công trước khi chuyển sang Đang mở.':'Chỉ điền các vị trí trống. Gợi ý LT theo chức vụ, GVCN theo lớp–học kỳ. Đại diện Khoa chỉ điền khi có đúng một Trưởng khoa hợp lệ.'}</p></div>
    </Modal>
    {editing&&<AssignmentModal key={JSON.stringify(editing)} props={props} round={round} scope={editing} onClose={()=>setEditing(null)} onSaved={()=>{setEditing(null);result.reload();onChanged();}}/>}
  </Card>;
}
function AssignmentModal({props,round,scope,onClose,onSaved}:{props:DrlProps;round:Round;scope:EditScope;onClose:()=>void;onSaved:()=>void}){
 const detail=useDrlResource<ClassAssignment|FacultyAssignment>(props,`/dot/${round.roundId}/phan-cong/${scope.kind}/${scope.id}`),cmd=useDrlCommand(props),[selected,setSelected]=useState<string|null>(null),[reason,setReason]=useState(''),[initialized,setInitialized]=useState(false);
 const cl=detail.data&&'classRoundId' in detail.data?detail.data:null,faculty=detail.data&&'facultyRoundId' in detail.data&&!('classRoundId' in detail.data)?detail.data:null,slot=scope.role==='REPRESENTATIVE'?faculty?.representative:scope.role==='LEADER'?cl?.leader:cl?.advisor;
 useEffect(()=>{if(slot&&!initialized){setSelected(slot.person?.personId??null);setInitialized(true);}},[slot,initialized]);
 const action=round.status==='CREATED'?'update':'reassign',allowed=slot?.allowedActions.includes(action);
 async function save(){if(!detail.data)return;const isReassign=action==='reassign',body=isReassign?{role:scope.role,personId:selected,reason:reason.trim()}:scope.kind==='lop'?{leaderId:scope.role==='LEADER'?selected:cl?.leader.person?.personId??null,advisorId:scope.role==='ADVISOR'?selected:cl?.advisor.person?.personId??null}:{representativeId:selected};const response=await cmd.run(`/dot/${round.roundId}/phan-cong/${scope.kind}/${scope.id}${isReassign?'/thay-nguoi':''}`,isReassign?'POST':'PUT',body,detail.etag);if(response?.response)onSaved();}
 return <Modal open size="lg" title={scope.viewOnly?'Lịch sử thay người':`${action==='reassign'?'Thay':'Chọn'} ${roleLabel(scope.role)}`} onClose={()=>{if(!cmd.busy)onClose();}} footer={<><Button disabled={cmd.busy} onClick={onClose}>{scope.viewOnly?'Đóng':'Hủy'}</Button>{!scope.viewOnly&&<Button variant="primary" loading={cmd.busy} disabled={!allowed||detail.loading||!!detail.error} onClick={()=>void save()}>{action==='reassign'?'Xác nhận thay người':'Lưu phân công'}</Button>}</>}>
  {!detail.data?<LoadState {...detail}/>:<div className="dr-stack"><ReadError error={detail.error} onRetry={detail.reload}/><OrganizationError error={cmd.error} onRetry={detail.reload}/>{!scope.viewOnly&&<><Banner title={`Đang phụ trách: ${slot?.person?.name??'Chưa có người'}`}>{slot?.blockedReason??'Thay người chỉ khi chính người cũ chưa ký và không có lượt ký ảnh hưởng đang treo ở vai trò/phạm vi này.'}</Banner><PersonPicker props={props} roundId={round.roundId} role={scope.role} unitId={detail.data.unitId} classId={cl?.classId} value={selected} onChange={setSelected} disabled={cmd.busy||!allowed}/>{action==='update'&&<Button size="sm" variant="ghost" onClick={()=>setSelected(null)}>Để trống vị trí này</Button>}{action==='reassign'&&<ReasonField value={reason} onChange={setReason} disabled={cmd.busy} error={fieldError(cmd.error,'reason')}/>}</>}
   <section className="dr-audit"><h4>Lịch sử thay người của phạm vi</h4>{detail.data.history.length?<ol>{detail.data.history.map(h=><li key={h.id}><strong>{roleLabel(h.role)} · {vnTime(h.createdAt)}</strong><span>{h.oldPerson?.name??'Chưa có'} → {h.newPerson.name}</span><p>{h.reason} · Người thực hiện #{h.actorUserId}</p></li>)}</ol>:<p className="dr-note">Chưa có lần thay người được ghi nhận.</p>}</section>
  </div>}
 </Modal>;
}


