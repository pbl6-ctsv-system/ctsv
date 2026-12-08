import type { ResourceDefinition } from '../../features/sync-admin/types.ts';
const row = (resourceCode: string, label: string, category: ResourceDefinition['category'], dependsOn: string[] = []): ResourceDefinition => ({ resourceCode, label, category, dependsOn });
/** FK order derived from foundation-resources.json; staff/advisors from DB_DaoTao. Self-FKs stay inside each export. */
export const RESOURCES: ResourceDefinition[] = [
  row('units','Đơn vị','DRL_CORE'), row('ethnicities','Dân tộc','DRL_PARENT'), row('nationalities','Quốc tịch','DRL_PARENT'), row('localities','Địa phương','DRL_PARENT'),
  row('plans','Học kỳ','DRL_CORE'), row('cohorts','Khóa tuyển sinh','DRL_CORE'), row('national-majors','Ngành quốc gia','DRL_PARENT'),
  row('internal-majors','Ngành nội bộ','DRL_PARENT',['national-majors']), row('programs','Chương trình đào tạo','DRL_CORE',['plans','internal-majors','national-majors']),
  row('classes','Lớp sinh hoạt','DRL_CORE',['programs','units','cohorts']),
  row('students','Sinh viên','DRL_CORE',['programs','ethnicities','localities','units','plans','cohorts','classes','nationalities']),
  row('academic-results','Dữ liệu học vụ','DRL_CORE',['programs','plans','students']), row('conduct-class-assignments','Phân lớp rèn luyện','DRL_CORE',['plans','classes','students']),
  row('staff','Cán bộ','DRL_CORE',['units']), row('class-advisors','Giáo viên chủ nhiệm','DRL_CORE',['plans','classes','staff']),
  row('courses','Học phần','OTHER'), row('curriculum-items','Khung chương trình','OTHER',['courses']),
  row('course-results','Kết quả học phần','OTHER',['plans','courses','students']), row('recognized-course-results','Kết quả công nhận','OTHER',['plans','courses','students']),
  row('reference-values','Danh mục tham chiếu','OTHER'), row('rooms','Phòng học','OTHER'), row('room-usage','Sử dụng phòng','OTHER',['rooms']),
  row('room-locks','Khóa phòng','OTHER'), row('room-lock-details','Chi tiết khóa phòng','OTHER',['room-locks','rooms']),
  row('class-merges','Ghép lớp','OTHER',['plans','classes']), row('student-progress','Tiến trình sinh viên','OTHER',['programs','plans','students']),
];
export const DRL_CODES = RESOURCES.filter(r => r.category !== 'OTHER').map(r => r.resourceCode);
export function orderResources(codes: string[]) { return RESOURCES.filter(r => codes.includes(r.resourceCode)); }

