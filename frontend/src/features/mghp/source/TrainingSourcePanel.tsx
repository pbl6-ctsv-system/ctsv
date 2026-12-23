type Row=Record<string,any>;
const issueNames:Record<string,string>={PROGRAM_MISSING:'Chưa xác định chương trình',COHORT_MISSING:'Thiếu khóa học',CLASS_MISSING:'Thiếu lớp',CLASS_PROGRAM_DIFFERS:'Chương trình của lớp khác chương trình sinh viên',STUDY_START_REQUIRES_VERIFICATION:'Cần xác minh ngày nhập học',STUDY_STATUS_REQUIRES_VERIFICATION:'Cần xác minh thời gian đang học',SEMESTER_ACADEMIC_DATA_MISSING:'Chưa có dữ liệu học vụ đúng kỳ',MULTIPLE_SEMESTER_ACADEMIC_RECORDS:'Có nhiều bản ghi học vụ trong kỳ'};

export function TrainingSourcePanel({source,resolution,onChange,disabled=false}:{source:Row|null|undefined;resolution?:Row|null;onChange?:(value:Row)=>void;disabled?:boolean}){
 if(!source)return null;
 const update=(key:string,value:string)=>onChange?.({...resolution,[key]:value||null});
 return <section aria-label="Dữ liệu học tập từ Đào tạo">
  <h3>Dữ liệu học tập từ Đào tạo</h3>
  <dl><dt>Chương trình</dt><dd>{source.program?.name??source.program?.code??'Chưa có dữ liệu'}</dd><dt>Khóa / Lớp</dt><dd>{[source.cohort?.name??source.cohort?.code,source.trainingClass?.name??source.trainingClass?.code].filter(Boolean).join(' · ')||'Chưa có dữ liệu'}</dd><dt>Ngày nhập học</dt><dd>{source.admissionDate??'Chưa có dữ liệu'}</dd><dt>Trạng thái nguồn</dt><dd>{source.studyStatus??'Chưa có dữ liệu'}</dd></dl>
  {!!source.issues?.length&&<ul>{source.issues.map((issue:string)=><li key={issue}>{issueNames[issue]??'Dữ liệu nguồn cần đối chiếu'}</li>)}</ul>}
  {onChange?<details open={!!resolution||source.issues?.includes('STUDY_STATUS_REQUIRES_VERIFICATION')}><summary>Xác minh phần học tập còn thiếu hoặc mâu thuẫn</summary><fieldset disabled={disabled}>
   <label>Đang học từ ngày<input type="date" value={resolution?.studyingFrom??''} onChange={e=>update('studyingFrom',e.target.value)}/></label>
   <label>Đang học đến ngày<input type="date" value={resolution?.studyingUntil??''} onChange={e=>update('studyingUntil',e.target.value)}/></label>
   <details><summary>Điều chỉnh mốc bắt đầu / kết thúc học nếu nguồn chưa đúng</summary><label>Ngày bắt đầu học đã xác minh<input type="date" value={resolution?.studyStartedOn??''} onChange={e=>update('studyStartedOn',e.target.value)}/></label><label>Ngày kết thúc học đã xác minh<input type="date" value={resolution?.studyEndedOn??''} onChange={e=>update('studyEndedOn',e.target.value)}/></label></details>
   <label>Căn cứ xác minh dữ liệu học tập<textarea maxLength={16000} value={resolution?.reason??''} onChange={e=>update('reason',e.target.value)}/></label>
  </fieldset></details>:resolution?.reason?<p>Căn cứ xác minh: {resolution.reason}</p>:null}
 </section>;
}
