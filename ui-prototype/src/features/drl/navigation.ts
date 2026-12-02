export const DRL_PAGES = [
  { slug: 'bieu-mau', label: 'Biểu mẫu đánh giá', icon: 'list-checks', permission: 'drl.config.manage' },
  { slug: 'quan-ly-dot', label: 'Quản lý đợt', icon: 'calendar-range', permission: 'drl.round.manage' },
  { slug: 'tien-do', label: 'Theo dõi tiến độ', icon: 'chart-no-axes-column', permission: 'drl.round.read' },
  { slug: 'xet-duyet', label: 'Xét duyệt hồ sơ', icon: 'folders', permission: 'drl.record.review' },
  { slug: 'dieu-chinh', label: 'Điều chỉnh điểm', icon: 'notebook-pen', permission: 'drl.record.adjust' },
  { slug: 'goi-duyet', label: 'Gói hồ sơ duyệt', icon: 'package-check', permission: 'drl.approval.read' },
  { slug: 'duyet-cong-bo', label: 'Duyệt & công bố', icon: 'circle-check', permission: 'drl.round.approve' },
  { slug: 'doi-soat-ky-so', label: 'Đối soát ký số · C9', icon: 'file-signature', permission: 'drl.signing.reconcile' },
];
