import type {Session} from '../auth/session';

type Reader=Pick<Session,'read'>;
const root='/api/ctsv/hoc-bong/ca-nhan/tai-tro/';
const applicationMedia='application/vnd.ctsv.hocbong.sponsored-applications-1+json';
const supplementMedia='application/vnd.ctsv.hocbong.sponsored-supplements-1+json';
const reviewMedia='application/vnd.ctsv.hocbong.sponsored-review-1+json';
type Item={id:string;noticeId:string;title:string;status:'DA_NOP'|'DA_RUT';submittedAt:string;withdrawnAt:string|null;etag:string};
type Page={items:Item[];page:number;size:number;totalElements:number};
type Detail=Item&{studentId:string;profile:{studentId:string};reason:string|null;files:{file:{fileName:string}}[]};
type Submission={id:string;number:number;requestId:string|null;submittedAt:string};
type Request={id:string;baseSubmissionId:string;content:string;deadline:string;requestedAt:string;
  status:keyof typeof requests;respondedAt:string|null;canRespond:boolean};
type Workspace={application:Detail;requests:Request[];submissions:Submission[];canRequest:boolean};
type Appointment={id:string;submissionNumber:number;scheduledAt:string;location:string;completed:boolean};
type Progress={applicationId:string;submissionNumber:number;stage:keyof typeof stages;appointments:Appointment[]};
const requests={CHO_BO_SUNG:'Chờ bổ sung',DA_BO_SUNG:'Đã bổ sung',HET_HAN:'Hết hạn'};
const stages={DA_RUT:'Đã rút',CAN_BO_SUNG:'Cần bổ sung',CHUA_SO_DUYET:'Chưa sơ duyệt',
  CAN_SO_DUYET_LAI:'Cần sơ duyệt lại',DU_HO_SO:'Đủ hồ sơ',DA_HEN:'Đã hẹn đối chiếu',
  DA_DOI_CHIEU:'Đã đối chiếu',CO_KET_QUA_DU_KIEN:'Có kết quả dự kiến'};

function check(value:unknown):asserts value{if(!value)throw Error('INVALID_APPLICATION')}
const id=(s:string)=>typeof s==='string'&&/^[1-9]\d{0,18}$/.test(s)&&BigInt(s)<=9223372036854775807n;
const text=(s:string)=>typeof s==='string'&&s.trim().length>0;
const date=(s:string)=>text(s)&&Number.isFinite(Date.parse(s));
const unique=(rows:{id:string}[])=>Array.isArray(rows)&&rows.every(r=>r&&id(r.id))&&new Set(rows.map(r=>r.id)).size===rows.length;
function valid(row:Item){
  return row&&id(row.id)&&id(row.noticeId)&&text(row.title)&&date(row.submittedAt)&&/^"hbttapp_[\w-]{11}"$/.test(row.etag)
    &&(row.status==='DA_NOP'?row.withdrawnAt===null:row.status==='DA_RUT'&&!!row.withdrawnAt&&date(row.withdrawnAt));
}
export async function applications(session:Reader,page:number){
  check(Number.isSafeInteger(page)&&page>=0&&page*20<=100000);
  const {value:v}=await session.read<Page>(root+'ho-so?page='+page+'&size=20',applicationMedia);
  check(v&&v.page===page&&v.size===20&&Number.isSafeInteger(v.totalElements)&&v.totalElements>=0&&unique(v.items)
    &&v.items.length===Math.min(20,Math.max(0,v.totalElements-page*20))&&v.items.every(valid));
  return v;
}

// The supplement workspace contains the full application and its matching revision.
export async function application(session:Reader,key:string,student:string){
  check(id(key)&&id(student));
  const {value:v,etag}=await session.read<Workspace>(root+'ho-so/'+key+'/bo-sung',supplementMedia);
  const app=v?.application;
  check(valid(app)&&app.id===key&&app.studentId===student&&app.profile?.studentId===student
    &&app.etag===etag&&v.canRequest===false&&(app.reason===null||text(app.reason))
    &&Array.isArray(app.files)&&app.files.every(f=>f?.file&&text(f.file.fileName)));
  check(unique(v.requests)&&unique(v.submissions)&&v.submissions.length>0);
  const submissions=new Set(v.submissions.map(s=>s.id));
  const requestIds=new Set(v.requests.map(r=>r.id));
  check(v.submissions.every((s,i)=>s.number===v.submissions.length-i&&date(s.submittedAt)
    &&(s.number===1?s.requestId===null:s.requestId!==null&&requestIds.has(s.requestId))));
  check(v.requests.every(r=>submissions.has(r.baseSubmissionId)&&text(r.content)&&date(r.requestedAt)&&date(r.deadline)
    &&Date.parse(r.deadline)>Date.parse(r.requestedAt)&&Object.hasOwn(requests,r.status)&&typeof r.canRespond==='boolean'
    &&(!r.canRespond||(r.status==='CHO_BO_SUNG'&&app.status==='DA_NOP'))
    &&(r.status==='DA_BO_SUNG'?!!r.respondedAt&&date(r.respondedAt)&&v.submissions.some(s=>s.requestId===r.id):r.respondedAt===null)));
  return {title:app.title,withdrawnAt:app.withdrawnAt,reason:app.reason,files:app.files.map(f=>f.file.fileName),
    submissions:v.submissions,requests:v.requests.map(r=>({...r,label:requests[r.status]}))};
}

export async function review(session:Reader,key:string,submission:number,withdrawn:boolean){
  check(id(key));
  const {value:v}=await session.read<Progress>(root+'so-duyet/'+key,reviewMedia);
  check(v&&v.applicationId===key&&v.submissionNumber===submission&&Object.hasOwn(stages,v.stage)&&withdrawn===(v.stage==='DA_RUT')
    &&Object.keys(v).every(k=>['applicationId','submissionNumber','stage','appointments'].includes(k))&&unique(v.appointments));
  return {stage:stages[v.stage],appointments:v.appointments.map((a,i)=>{
    check(Object.keys(a).every(k=>['id','submissionNumber','scheduledAt','location','completed'].includes(k))
      &&Number.isSafeInteger(a.submissionNumber)&&a.submissionNumber>0&&a.submissionNumber<=submission
      &&date(a.scheduledAt)&&text(a.location)&&typeof a.completed==='boolean'
      &&(!i||BigInt(v.appointments[i-1].id)>BigInt(a.id)));
    return {...a,current:i===0&&v.stage!=='DA_RUT'&&a.submissionNumber===submission};
  })};
}
