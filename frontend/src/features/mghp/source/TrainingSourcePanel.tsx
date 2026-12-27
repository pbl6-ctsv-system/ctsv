import styles from './TrainingSourcePanel.module.css';

type Row=Record<string,any>;
const issueNames:Record<string,string>={PROGRAM_MISSING:'Chưa xác định chương trình',COHORT_MISSING:'Thiếu khóa học',CLASS_MISSING:'Thiếu lớp',CLASS_PROGRAM_DIFFERS:'Chương trình của lớp khác chương trình sinh viên',STUDY_START_REQUIRES_VERIFICATION:'Nguồn chưa xác định ngày nhập học',STUDY_STATUS_REQUIRES_VERIFICATION:'Trạng thái học tập nguồn chưa đủ thông tin',SEMESTER_ACADEMIC_DATA_MISSING:'Chưa có dữ liệu học vụ đúng kỳ',MULTIPLE_SEMESTER_ACADEMIC_RECORDS:'Có nhiều bản ghi học vụ trong kỳ'};

export function TrainingSourcePanel({source,resolution,showSourceDetails=true}:{source:Row|null|undefined;resolution?:Row|null;disabled?:boolean;showSourceDetails?:boolean}){
 if(!source||!showSourceDetails&&!resolution)return null;
 const displayDay=(value:string|null|undefined)=>value?value.split('-').reverse().join('/'):'Chưa nhập';
 return <section aria-label={showSourceDetails?'Dữ liệu học tập từ Đào tạo':'Xác minh dữ liệu học tập'}>
  {showSourceDetails&&<>
  <h3>Dữ liệu học tập từ Đào tạo</h3>
  <dl><dt>Chương trình</dt><dd>{source.program?.name??source.program?.code??'Chưa có dữ liệu'}</dd><dt>Khóa / Lớp</dt><dd>{[source.cohort?.name??source.cohort?.code,source.trainingClass?.name??source.trainingClass?.code].filter(Boolean).join(' · ')||'Chưa có dữ liệu'}</dd><dt>Ngày nhập học</dt><dd>{source.admissionDate??'Chưa có dữ liệu'}</dd><dt>Trạng thái nguồn</dt><dd>{source.studyStatus??'Chưa có dữ liệu'}</dd></dl>
  {!!source.issues?.length&&<ul>{source.issues.map((issue:string)=><li key={issue}>{issueNames[issue]??'Dữ liệu nguồn cần đối chiếu'}</li>)}</ul>}
  </>}
  {resolution?<dl className={styles.studyDates}><div><dt>Đang học từ ngày</dt><dd>{displayDay(resolution.studyingFrom)}</dd></div><div><dt>Đang học đến ngày</dt><dd>{displayDay(resolution.studyingUntil)}</dd></div></dl>:null}
 </section>;
}
