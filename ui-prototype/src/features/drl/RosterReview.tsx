import {useState} from 'react';
import {Badge,Button,Modal,Table} from '../../shared/ui/index.tsx';
import {FacultyNavigation} from './FacultyNavigation.tsx';
import {PersonPicker,roleLabel} from './OrganizationCommon.tsx';
import type {DrlProps} from './api.tsx';
import type {AssignmentRole,NewClassScope,NewFacultyScope,Person,RosterPlan} from './organizationTypes.ts';
interface ReviewRow {id:string;label:string;isNew:boolean;leader:Person|null;advisor:Person|null}
export function RosterReview({props,plan,classes,faculties,busy,onClassChange,onFacultyChange}:{props:DrlProps;plan:RosterPlan;classes:NewClassScope[];faculties:NewFacultyScope[];busy:boolean;onClassChange:(id:string,role:'LEADER'|'ADVISOR',person:Person)=>void;onFacultyChange:(id:string,person:Person)=>void}) {
  const [unit,setUnit]=useState(faculties[0]?.unitId??classes[0]?.unitId??plan.existingFaculties[0]?.unitId??'');
  const [picker,setPicker]=useState<{role:AssignmentRole;classId?:string;unitId:string}|null>(null);
  const units=[...faculties.map(f=>({id:f.unitId,label:f.unitLabel,isNew:true})),...plan.existingFaculties.filter(f=>!faculties.some(n=>n.unitId===f.unitId)).map(f=>({id:f.unitId,label:f.unitLabel,isNew:false}))];
  const selected=units.find(f=>f.id===unit)??units[0];
  const currentUnit=selected?.id??'';
  const newFaculty=faculties.find(f=>f.unitId===currentUnit),existing=plan.existingFaculties.find(f=>f.unitId===currentUnit);
  const newClasses=classes.filter(c=>c.unitId===currentUnit);
  const rows:ReviewRow[]=[...newClasses.map(c=>({id:c.classId,label:c.classLabel,isNew:true,leader:c.leader,advisor:c.advisor})),...(existing?.classes??[]).map(c=>({id:c.classId,label:c.classLabel,isNew:false,leader:c.leader.person,advisor:c.advisor.person}))];
  const representative=newFaculty?.representative??existing?.representative.person??null;
  function chooseCell(row:ReviewRow,role:'LEADER'|'ADVISOR') {
    const person=role==='LEADER'?row.leader:row.advisor;
    return <div className="dr-cell"><strong>{person?.name??'Chưa phân công'}</strong>{person&&<span>{person.code}</span>}{person&&!person.eligible&&<span className="dr-missing-label">{person.reason}</span>}{row.isNew?<Button size="sm" disabled={busy} aria-label={`Chọn ${role==='LEADER'?'LT':'GVCN'} lớp ${row.id}`} onClick={()=>setPicker({role,classId:row.id,unitId:currentUnit})}>Chọn / Đổi</Button>:<span>Phân công đã lưu</span>}</div>;
  }
  return <div className="dr-roster-review dr-faculty-layout">
    <FacultyNavigation value={currentUnit} onChange={setUnit} disabled={busy} items={units.map(f=>({id:f.id,label:f.label,count:classes.filter(c=>c.unitId===f.id).length,description:f.isNew?'Khoa mới trong lần bổ sung này':'Khoa đã có trong đợt',missing:(faculties.find(n=>n.unitId===f.id)?.representativeId===null?1:0)+classes.filter(c=>c.unitId===f.id).reduce((n,c)=>n+Number(!c.leaderId)+Number(!c.advisorId),0)}))}/>
    <section className="dr-faculty-content">
      {selected?<>
        <div className="dr-faculty-content-heading"><div><h3>{selected.label}</h3><p>{newClasses.length} lớp mới · {existing?.classes.length??0} lớp đã có</p></div><Badge tone={newFaculty?'warning':'neutral'}>{newFaculty?'Phạm vi mới':'Khoa đã gắn'}</Badge></div>
        <div className="dr-representative"><div><span>Đại diện Khoa</span><strong>{representative?.name??'Chưa phân công'}</strong>{representative&&<small>{representative.code} · {representative.jobTitle}</small>}</div>{newFaculty?<Button size="sm" disabled={busy} aria-label={`Chọn đại diện Khoa ${currentUnit}`} onClick={()=>setPicker({role:'REPRESENTATIVE',unitId:currentUnit})}>Chọn đại diện</Button>:<Badge>Phân công đã lưu</Badge>}</div>
        <Table caption="Rà soát phân công các lớp của Khoa" rows={rows} rowKey={r=>r.id} columns={[
          {key:'class',label:'Lớp đánh giá',render:r=><div className="dr-cell"><strong>{r.label}</strong><Badge tone={r.isNew?'warning':'neutral'}>{r.isNew?'Lớp mới':'Đã có trong đợt'}</Badge></div>},
          {key:'leader',label:'Lớp trưởng',render:r=>chooseCell(r,'LEADER')},
          {key:'advisor',label:'GVCN',render:r=>chooseCell(r,'ADVISOR')},
        ]}/>
        <p className="dr-note dr-padded">{plan.requiresAssignments?'Cần đủ người hợp lệ cho mỗi phạm vi mới trước khi xác nhận. Phân công đã gắn được giữ nguyên.':'Đợt Đã lập: có thể hoàn thiện người phụ trách sau, tại Phân công & Mở đợt.'}</p>
      </>:<p className="dr-note dr-padded">Lần bổ sung này không tạo phạm vi mới.</p>}
    </section>
    {picker&&<Modal open size="lg" title={`Chọn ${roleLabel(picker.role)}`} onClose={()=>setPicker(null)} footer={<Button onClick={()=>setPicker(null)}>Đóng</Button>}>
      <PersonPicker key={JSON.stringify(picker)} props={props} roundId={plan.roundId} {...picker} value={picker.role==='REPRESENTATIVE'?faculties.find(f=>f.unitId===picker.unitId)?.representativeId??null:classes.find(c=>c.classId===picker.classId)?.[picker.role==='LEADER'?'leaderId':'advisorId']??null} disabled={busy} onChange={(_id,person)=>{if(picker.role==='REPRESENTATIVE')onFacultyChange(picker.unitId,person);else onClassChange(picker.classId!,picker.role,person);setPicker(null);}}/>
    </Modal>}
  </div>;
}
