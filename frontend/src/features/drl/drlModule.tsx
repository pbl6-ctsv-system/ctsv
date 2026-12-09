import type { SubsystemModulePlugin } from '../../shared/authz/authzTypes';
import { DrlAreaPage } from './pages/DrlAreaPage';

/**
 * Standard plug-in definition for Điểm rèn luyện (DRL) aligned with V61/V66 catalogue (subsystems/drl.md).
 * Other subsystems (MGHP, SHCN, Học bổng) follow this exact shape and register 1 line in areaRegistry.tsx.
 */
export const drlModule: SubsystemModulePlugin = {
  code: 'DRL',
  slug: 'drl',
  label: 'Điểm rèn luyện',
  description: 'Tổ chức đợt, đánh giá điểm rèn luyện, lập hồ sơ PDF và ký số',
  managementSubMenus: [
    {
      id: 'drl-rounds',
      slug: 'dot',
      label: 'Đợt đánh giá ĐRL',
      description: 'Theo dõi danh sách đợt và tiến độ đánh giá toàn trường',
      requiredPermissions: ['drl.round.read'],
    },
    {
      id: 'drl-manage',
      slug: 'quan-ly-dot',
      label: 'Thiết lập & quản lý đợt',
      description: 'Lập đợt, chọn danh sách xét, phân công và mở đợt đánh giá',
      requiredPermissions: ['drl.round.manage'],
    },
    {
      id: 'drl-config',
      slug: 'bieu-mau',
      label: 'Biểu mẫu tiêu chí',
      description: 'Tạo mới hoặc điều chỉnh phiên bản biểu mẫu tiêu chí bất biến',
      requiredPermissions: ['drl.config.manage'],
    },
    {
      id: 'drl-records',
      slug: 'ket-qua',
      label: 'Tiếp nhận & điều chỉnh kết quả',
      description: 'Xác nhận bàn giao từng lớp và điều chỉnh tổng điểm CTSV kèm tờ trình',
      requiredPermissions: ['drl.record.review', 'drl.record.adjust'],
    },
    {
      id: 'drl-approve',
      slug: 'phe-duyet',
      label: 'Rà soát & Công bố',
      description: 'Phó trưởng phòng rà soát toàn đợt, phê duyệt và công bố kết quả',
      requiredPermissions: ['drl.approval.read', 'drl.round.approve'],
    },
    {
      id: 'drl-reconcile',
      slug: 'doi-soat',
      label: 'Đối soát ký số',
      description: 'Theo dõi và đối soát các lượt ký số bị gián đoạn với CA_DUT',
      requiredPermissions: ['drl.signing.reconcile'],
    },
  ],
  AreaPage: DrlAreaPage,
};
