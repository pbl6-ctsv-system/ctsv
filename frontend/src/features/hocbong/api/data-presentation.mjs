// Exact display only; no conversion to floating point, rounding or NULL -> 0.
export function exactDecimal(value){if(value===null)return 'Thiếu dữ liệu';const [whole,fraction]=value.split('.');return whole.replace(/\B(?=(\d{3})+(?!\d))/g,'.')+(fraction?','+fraction:'');}
const fields={academicAverage:'Điểm trung bình học bổng',conductScore:'Điểm rèn luyện',graduationEligible:'Điều kiện tốt nghiệp',tuition:'Học phí đã nộp',programId:'CTĐT tại kỳ xét',academic:'Dữ liệu học vụ',courses:'Dữ liệu học phần',courseGrade:'Điểm học phần',student:'Sinh viên',roster:'Danh sách sinh viên tại kỳ',program:'Danh mục CTĐT',programType:'Loại CTĐT'};
const codes={MISSING_VALUE:'Thiếu dữ liệu',INVALID_VALUE:'Giá trị không hợp lệ',MISSING_TUITION:'Thiếu dòng học phí',AMBIGUOUS_TUITION:'Có nhiều dòng học phí cho cùng sinh viên/kỳ',MISSING_ACADEMIC:'Thiếu dòng học vụ',AMBIGUOUS_ACADEMIC:'Có nhiều dòng học vụ cho cùng sinh viên/kỳ',MISSING_PERIOD_MEMBER:'Chưa xác định sinh viên thuộc kỳ xét',AMBIGUOUS_PERIOD_MEMBER:'Có nhiều thông tin phạm vi sinh viên tại kỳ xét',MISSING_PERIOD_PROGRAM:'Chưa xác định CTĐT của sinh viên tại kỳ xét',AMBIGUOUS_PROGRAM:'Danh mục CTĐT bị trùng',AMBIGUOUS_STUDENT:'Sinh viên bị trùng',MISSING_STUDENT:'Thiếu thông tin sinh viên',SOURCE_NOT_PRESENT:'Sinh viên không còn hiện diện trong dữ liệu nguồn'};
export function dataDiagnostic(field,code){return `${fields[field]??'Dữ liệu nguồn'}: ${codes[code]??'Cần đối chiếu dữ liệu tại nguồn'}`;}
// The stored basis is opaque source text. Display its description without changing the stored evidence.
export function fundBasisDescription(value){
 if(typeof value!=='string'||!value.trim())return 'Nguồn chưa cung cấp mô tả căn cứ.';
 const source=value.trim(),unsupported='Căn cứ đã được lưu nhưng chưa có mô tả đọc được.';
 if(!source.startsWith('{')&&!source.startsWith('[')&&!source.startsWith('"'))return source;
 try{
  const parsed=JSON.parse(source),note=typeof parsed==='string'?parsed:parsed&&!Array.isArray(parsed)?parsed.note:null;
  if(parsed?.kind==='OPENING_BALANCE_EDIT')return 'Số dư được cập nhật trong chức năng quản lý số dư đầu kỳ.';
  if(parsed?.kind==='GROUP_CREATION')return 'Số dư được nhập khi tạo nhóm CTĐT.';
  if(typeof note!=='string'||!note.trim())return unsupported;
  return(parsed?.kind==='SYNTHETIC'?'Dữ liệu mô phỏng. ':'')+note.trim();
 }catch{return unsupported;}
}
