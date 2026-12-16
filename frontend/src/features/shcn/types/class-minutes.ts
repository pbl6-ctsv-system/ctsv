import type {PdfGeometry} from '../../../shared/ui/pdf';
import type {TemplateSection,TemplateAdministration} from './minutes-templates';
import type {ScheduleMode} from './my-schedules';

export type MinutesStatus='CHUA_LAP'|'DANG_SOAN'|'CHO_LOP_TRUONG_KY'|'CHO_GVCN_KY'|'HOAN_TAT';
export type MinutesValue=string|number|boolean|null;
export type MinutesContent=Record<string,Record<string,MinutesValue>>;
export type MinutesRecommendation={id:string|null;noiDung:string};
export type MinutesDraft={version:string|null;tongSoSv:number|null;soSvCoMat:number|null;soSvVangMat:number|null;noiDung:MinutesContent;kienNghiSinhVien:MinutesRecommendation[];kienNghiGvcn:MinutesRecommendation[]};
export type MinutesSnapshot={tenDot:string;maLop:string;tenLop:string;khoaHoc:string;tenKhoa:string;tenNganh:string;tenGiaoVien:string;tenLopTruong:string;tenHocKy:string;namHoc:string;ngayHop:string;tietDau:number;tietCuoi:number;hinhThuc:'ONLINE'|'OFFLINE';phongHienThi:string|null;maPhong:string|null};
export type MinutesItem={id:string|null;lichHopId:string;dotId:string;version:string|null;trangThai:MinutesStatus;tenDot:string;maLop:string;tenLop:string;maKhoa:string;tenKhoa:string;maGiaoVien:string;tenGiaoVien:string;ngayHop:string;duocSua:boolean;loaiHienThiGvcn:Exclude<ScheduleMode,'TAT_CA'>|null;cheDoBanGiao:boolean};
export type MinutesDetail=MinutesDraft&{id:string|null;lichHopId:string;dotId:string;maKhoa:string;trangThai:MinutesStatus;thongTinChot:MinutesSnapshot;mauBienBan:{id:string;tenMau:string;muc:TemplateSection[];cauHinhHanhChinh?:TemplateAdministration};duocSua:boolean;loaiHienThiGvcn:MinutesItem['loaiHienThiGvcn'];cheDoBanGiao:boolean};
export type MinutesPage={items:MinutesItem[];page:number;size:number;totalElements:number};
export type MinutesFilters={dotId?:string;trangThai?:MinutesStatus;cheDo?:ScheduleMode};
export type MinutesFile={id:string;tenTep:string;sha256:string;ready:boolean};
export type MinutesDossier={id:string;version:string;trangThai:MinutesStatus;sha256TapDuLieu:string|null;tepGoc:MinutesFile|null;tepSauBuoc1:MinutesFile|null;tepHoanTat:MinutesFile|null;yeuCauKyId:string|null;trangThaiKy:string|null;maLoi:string|null;choPhepKyLopTruong:boolean;choPhepKyGvcn:boolean;choPhepDoiSoat:boolean;buocKy:{thuTu:number;trangThai:string;tenNguoiKy:string|null;vungKy:{page:number;x:number;y:number;width:number;height:number}|null}[]};
export type MinutesSignBody=Omit<PdfGeometry,'page'>&{soTrang:number;version:string};
export type MinutesSigningState={dossier:MinutesDossier|null;reading:boolean;busy:boolean;blocked:boolean;error:string;errorStatus?:number};
