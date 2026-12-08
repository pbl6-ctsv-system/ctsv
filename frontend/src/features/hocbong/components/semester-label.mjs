/** Presentation only; identifiers and search queries retain their existing API meaning. */
export function semesterLabel(value){
 if(typeof value?.name==='string'&&value.name.trim())return value.name.trim();
 return value?.academicYear&&value?.semesterOrder?`Học kỳ ${value.semesterOrder} năm học ${value.academicYear}`:'Học kỳ chưa có tên';
}
