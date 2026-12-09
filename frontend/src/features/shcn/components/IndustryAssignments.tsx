import {useCallback,useEffect,useState} from 'react';
import type {AssignmentsApi} from '../api/assignments';
import type {Assignment,Lecturer,Page,Program,SchoolClass} from '../types/assignments';
import {assignmentError} from '../api/errors';
import {AsyncChoice} from './AsyncChoice';
import {Button,Card,Input,Pager,StateView,Table,Banner} from '../ui';
import styles from '../pages/Assignments.module.css';
const programLabel=(p:Program)=>`${p.tenNganhMoi||p.ten||p.ma}`;
const lecturerLabel=(g:Lecturer)=>`${g.hoTen} · ${g.maGiaoVien}`;
export function IndustryAssignments({api,faculty,rows,activeClasses,writable,disabled,onChange,onFailure}:{api:AssignmentsApi;faculty:string;rows:Assignment[];activeClasses:SchoolClass[];writable:boolean;disabled:boolean;onChange:(rows:Assignment[])=>void;onFailure:(error:unknown)=>void}){
 const[program,setProgram]=useState<Program|null>(null),[query,setQuery]=useState(''),[page,setPage]=useState(0),[onlyMissing,setOnlyMissing]=useState(false);
 const[classes,setClasses]=useState<Page<SchoolClass>|null>(null),[loading,setLoading]=useState(false),[error,setError]=useState(''),[retry,setRetry]=useState(0);
 const loadPrograms=useCallback((q:string,p:number,s:AbortSignal)=>api.programs(faculty,q,p,s),[api,faculty]);
 const loadTeachers=useCallback((q:string,p:number,s:AbortSignal)=>api.lecturers(faculty,q,p,s),[api,faculty]);
 useEffect(()=>{
  if(!writable||onlyMissing)return;const abort=new AbortController();setLoading(true);setClasses(null);setError('');
  const timer=window.setTimeout(()=>{api.classes(faculty,query,page,program?.id,abort.signal,100).then(v=>{if(!abort.signal.aborted)setClasses(v);}).catch(e=>{if(!abort.signal.aborted){setError(assignmentError(e));onFailure(e);}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});},180);
  return()=>{window.clearTimeout(timer);abort.abort();};
 },[api,faculty,writable,onlyMissing,query,page,program,retry,onFailure]);
 const assigned=new Map(rows.map(r=>[r.maLop,r]));
 const missing=activeClasses.filter(c=>!assigned.has(c.maLop)&&(!program||c.chuongTrinh?.id===program.id)&&`${c.maLop} ${c.tenLop}`.toLocaleLowerCase('vi').includes(query.toLocaleLowerCase('vi')));
 const effectivePage=onlyMissing?Math.min(page,Math.max(0,Math.ceil(missing.length/25)-1)):page;
 const data=onlyMissing?{items:missing.slice(effectivePage*25,(effectivePage+1)*25),page:effectivePage,size:25,totalElements:missing.length}:classes;
 function setTeacher(c:SchoolClass,g:Lecturer){const current=assigned.get(c.maLop);const next={...current,maLop:c.maLop,maGiaoVien:g.maGiaoVien,ghiChu:current?.ghiChu??null,lopHienTai:c,giangVienHienTai:g};onChange(current?rows.map(r=>r.maLop===c.maLop?next:r):[...rows,next]);}
 function remove(code:string){onChange(rows.filter(r=>r.maLop!==code));}
 function note(code:string,value:string){onChange(rows.map(r=>r.maLop===code?{...r,ghiChu:value}:r));}
 const invalidRows=rows.filter(r=>!r.lopHienTai?.coTheChon||!r.giangVienHienTai?.coTheChon);
 function warnings(r:Assignment){return <>{!r.lopHienTai?.coTheChon&&<small className="shcn-missing-label">Lớp {r.maLop} không còn hợp lệ trong Khoa.</small>}{!r.giangVienHienTai?.coTheChon&&<small className="shcn-missing-label">Giảng viên {r.maGiaoVien} cần được chọn lại.</small>}</>;}
 function teacher(c:SchoolClass,r?:Assignment){return <><AsyncChoice label={`GVCN lớp ${c.maLop}`} value={r?(r.giangVienHienTai?lecturerLabel(r.giangVienHienTai):r.maGiaoVien):''} load={loadTeachers} itemKey={g=>g.idCanBo} itemLabel={lecturerLabel} unavailable={g=>g.coTheChon?null:g.lyDoKhongTheChon||'Không thể chọn'} disabled={disabled||!c.coTheChon} onChoose={g=>setTeacher(c,g)} onFailure={onFailure}/>{r&&warnings(r)}</>;}
 if(!writable)return <Card title="Danh sách lớp–GVCN đã lưu">{rows.length?<Table caption="Phân công GVCN chỉ đọc" rows={rows} rowKey={r=>r.maLop} columns={[
  {key:'class',label:'Lớp',render:r=><div className={styles.cell}><strong>{r.lopHienTai?.tenLop||r.maLop}</strong><small>{r.maLop}</small>{warnings(r)}</div>},
  {key:'teacher',label:'GVCN',render:r=><div className={styles.cell}><strong>{r.giangVienHienTai?.hoTen||r.maGiaoVien}</strong><small>{r.maGiaoVien}</small></div>},
  {key:'note',label:'Ghi chú',render:r=>r.ghiChu||'—'},
 ]}/>:<StateView state="empty" title="Chưa có dòng phân công"/>}</Card>;
 return <Card title="Danh sách lớp thuộc Khoa" description="Chọn GVCN trực tiếp cho từng lớp. Bộ lọc chỉ thay đổi phần đang xem; các phân công khác vẫn được giữ.">
  <div className={styles.classToolbar}><Input label="Tìm lớp" type="search" value={query} disabled={disabled} placeholder="Mã hoặc tên lớp" onChange={e=>{setQuery(e.target.value);setPage(0);setClasses(null);}}/>
   <AsyncChoice label="Ngành (tùy chọn)" value={program?programLabel(program):'Tất cả ngành'} load={loadPrograms} itemKey={p=>p.id} itemLabel={programLabel} disabled={disabled} onChoose={p=>{setProgram(p);setPage(0);setClasses(null);}} onFailure={onFailure}/>
   {program&&<Button size="sm" variant="ghost" disabled={disabled} onClick={()=>{setProgram(null);setPage(0);setClasses(null);}}>Tất cả ngành</Button>}
   <Button variant={onlyMissing?'primary':'secondary'} aria-pressed={onlyMissing} disabled={disabled} onClick={()=>{setOnlyMissing(v=>!v);setPage(0);}}>Chỉ xem lớp chưa phân công ({activeClasses.filter(c=>!assigned.has(c.maLop)).length})</Button>
  </div>
  {!onlyMissing&&loading?<StateView state="loading"/>:!onlyMissing&&error?<StateView state="error" detail={error} onRetry={()=>setRetry(v=>v+1)}/>:data&&<>
   {data.items.length?<div className={styles.assignmentTable}><Table caption="Phân công GVCN theo lớp" rows={data.items} rowKey={c=>c.id} columns={[
    {key:'class',label:'Lớp',render:c=><div className={styles.cell}><strong>{c.tenLop||c.maLop}</strong><small>{c.maLop} · {c.chuongTrinh?programLabel(c.chuongTrinh):'Chưa gắn ngành'}</small>{!assigned.has(c.maLop)&&<span className={styles.missing}>Chưa phân công</span>}{!c.coTheChon&&<small className="shcn-missing-label">{c.lyDoKhongTheChon||'Lớp chưa đủ điều kiện phân công'}</small>}</div>},
    {key:'teacher',label:'GVCN',render:c=>teacher(c,assigned.get(c.maLop))},
    {key:'note',label:'Ghi chú',render:c=><input type="text" className="ds-input" aria-label={`Ghi chú lớp ${c.maLop}`} maxLength={4000} disabled={disabled||!assigned.has(c.maLop)} value={assigned.get(c.maLop)?.ghiChu??''} onChange={e=>note(c.maLop,e.target.value)}/>},
    {key:'action',label:'Thao tác',render:c=>assigned.has(c.maLop)?<Button size="sm" variant="ghost" disabled={disabled} onClick={()=>remove(c.maLop)}>Bỏ gán</Button>:'—'},
   ]}/></div>:<StateView state="empty" title={onlyMissing?'Không còn lớp chưa phân công khớp bộ lọc':'Không có lớp khớp bộ lọc'} detail="Các phân công đang soạn vẫn được giữ. Bạn có thể đổi bộ lọc để xem tiếp."/>}
   <Pager page={effectivePage} total={data.totalElements} size={data.size} disabled={disabled} onChange={p=>{setPage(p);setClasses(null);}} label="lớp"/>
  </>}
  {invalidRows.length>0&&<div className={styles.review}><Banner tone="warning" title="Phân công cần rà soát">Các dòng kế thừa không còn hợp lệ phải được sửa hoặc bỏ trước khi lưu/chốt gửi.</Banner>{invalidRows.map(r=><div className={styles.reviewRow} key={r.maLop}><div><strong>{r.maLop} · {r.maGiaoVien}</strong>{warnings(r)}</div><Button size="sm" variant="ghost" disabled={disabled} onClick={()=>remove(r.maLop)}>Bỏ phân công {r.maLop}</Button></div>)}</div>}
 </Card>;
}
