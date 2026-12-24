import type { SubsystemModuleDescriptor } from '../../shared/authz/authzTypes';

/**
 * Pure DRL module descriptor aligned with V61/V66/V99 catalogue (docs/permissions.md).
 * Kept free of JSX/CSS imports so Node unit tests exercise the real production menu matrix.
 */
export const drlModuleDescriptor: SubsystemModuleDescriptor = {
  code: 'DRL',
  slug: 'drl',
  label: 'Điểm rèn luyện',
  description: 'Tổ chức đợt, đánh giá điểm rèn luyện, lập hồ sơ PDF và ký số',
  releasedNavigation: { dynamicScopes: ['CA_NHAN', 'LOP', 'DON_VI'], managementSubMenuIds: ['drl-rounds', 'drl-results', 'drl-config', 'drl-reconcile'] },
  managementSubMenus: [
    {
      id: 'drl-rounds',
      slug: 'dot',
      label: 'Đợt đánh giá ĐRL',
      description: 'Tra cứu đợt, lập đợt và quản lý lịch, hạn tự đánh giá theo quyền',
      requiredPermissions: [
        'drl.round.read',
        'drl.round.manage',
        'drl.record.review',
        'drl.record.adjust',
        'drl.round.approve',
      ],
    },
    {
      id: 'drl-results',
      slug: 'ket-qua',
      label: 'Kết quả & Thống kê',
      description: 'Tra cứu kết quả chính thức theo học kỳ đã công bố và phân bố xếp loại',
      requiredPermissions: ['drl.round.read'],
    },
    {
      id: 'drl-config',
      slug: 'bieu-mau',
      label: 'Biểu mẫu tiêu chí',
      description: 'Tạo mới hoặc điều chỉnh phiên bản biểu mẫu tiêu chí bất biến',
      requiredPermissions: ['drl.round.manage'],
    },
    {
      id: 'drl-reconcile',
      slug: 'doi-soat',
      label: 'Đối soát ký số',
      description: 'Theo dõi và đối soát các lượt ký số bị gián đoạn với CA_DUT',
      requiredPermissions: ['drl.signing.reconcile'],
    },
  ],
};
