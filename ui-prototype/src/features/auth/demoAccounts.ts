export interface DemoAccount {
  userId: string;
  username: string;
  displayName: string;
  roleSummary: string;
  scopeSummary: string;
  staffId: string | null;
  studentId: string | null;
  active: boolean;
  hasCtsvAccess: boolean;
}

export const DEMO_PASSWORD = '@Ctsv123';

/**
 * Danh sách tài khoản mẫu chuẩn khớp đặc tả hiện hành:
 * - docs/authorization/api-contract.md §3.3 (4 ví dụ chuẩn)
 * - docs/authorization/subsystems/drl.md §1 (22 binding ĐRL, defaultDenied drl.signing.reconcile)
 * - docs/sync.md §3.3 (ctsv.sync.manage)
 */
export const DEMO_ACCOUNTS: readonly DemoAccount[] = [
  {
    userId: '100',
    username: 'dev.admin',
    displayName: 'Nguyễn Minh Quân',
    roleSummary: 'Quản trị CTSV (admin_ctsv)',
    scopeSummary: 'Phân quyền 3 cấp (ctsv.roles.manage) + Đồng bộ (ctsv.sync.manage)',
    staffId: '200',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '109',
    username: 'dev.admin2',
    displayName: 'Lê Hoàng Nam',
    roleSummary: 'Quản trị Phân quyền (admin_ctsv)',
    scopeSummary: 'Chỉ Phân quyền 3 cấp (bỏ tích ctsv.sync.manage, không cần staffId)',
    staffId: null,
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '101',
    username: 'dev.cba',
    displayName: 'Trần Thị Thu Hà (CB A)',
    roleSummary: 'Chuyên viên MGHP & ĐRL (cv_ctsv)',
    scopeSummary: 'MGHP đủ quyền · ĐRL bị DENY tạo đợt, upload và đối soát C9',
    staffId: '201',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '102',
    username: 'dev.ctsv',
    displayName: 'Phạm Quốc Bảo',
    roleSummary: 'Chuyên viên ĐRL toàn quyền (cv_ctsv)',
    scopeSummary: 'Đủ quyền ĐRL gồm cả Đối soát ký số C9 (drl.signing.reconcile)',
    staffId: '202',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '104',
    username: 'dev.ptp',
    displayName: 'TS. Võ Thanh Tùng',
    roleSummary: 'Phó Trưởng phòng CTSV (pho_truong_phong)',
    scopeSummary: 'ĐRL: xem đợt, xem gói duyệt, công bố toàn đợt (publish)',
    staffId: '204',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '103',
    username: 'dev.cbdv.a',
    displayName: 'TS. Đặng Văn Hùng (CB ĐV A)',
    roleSummary: 'Kiêm Đại diện Khoa & GVCN (khoa + gvcn)',
    scopeSummary: '/don-vi/drl & /lop/drl đều ACTIVE (mở song song theo URL)',
    staffId: '203',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '105',
    username: 'dev.cbdv.b',
    displayName: 'ThS. Ngô Minh Tâm (CB ĐV B)',
    roleSummary: 'Khoa (Lịch sử) & GVCN (Đang mở)',
    scopeSummary: '/don-vi/drl HISTORY_ONLY (chỉ đọc) · /lop/drl ACTIVE',
    staffId: '205',
    studentId: null,
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '107',
    username: 'dev.lt',
    displayName: 'Nguyễn Anh Khoa (LT 22T_DT1)',
    roleSummary: 'Sinh viên kiêm Lớp trưởng (sinh_vien + lop_truong)',
    scopeSummary: '/ca-nhan/drl & /lop/drl đều ACTIVE (ẩn nháp SV ngoài /ca-nhan)',
    staffId: null,
    studentId: '1002',
    active: true,
    hasCtsvAccess: true,
  },
  {
    userId: '106',
    username: 'dev.sve',
    displayName: 'Trần Bảo Ngọc (SV E)',
    roleSummary: 'Sinh viên & Cựu Lớp trưởng',
    scopeSummary: 'SV ACTIVE (ĐRL, MGHP), HISTORY_ONLY (Học bổng) · LT HISTORY_ONLY',
    staffId: null,
    studentId: '1001',
    active: true,
    hasCtsvAccess: true,
  },
] as const;

export interface LoginResult {
  ok: true;
  account: DemoAccount;
}

export interface LoginFailure {
  ok: false;
  errorCode: 'INVALID_CREDENTIALS' | 'ACCOUNT_DISABLED' | 'CTSV_ACCESS_DENIED';
  message: string;
}

export function authenticateDemoAccount(
  username: string,
  password: string,
): LoginResult | LoginFailure {
  const normalized = username.trim().toLowerCase();
  if (!normalized || !password) {
    return {
      ok: false,
      errorCode: 'INVALID_CREDENTIALS',
      message: 'Vui lòng nhập đầy đủ tài khoản và mật khẩu.',
    };
  }
  const account = DEMO_ACCOUNTS.find((a) => a.username.toLowerCase() === normalized);
  if (!account || password !== DEMO_PASSWORD) {
    return {
      ok: false,
      errorCode: 'INVALID_CREDENTIALS',
      message: `Tài khoản hoặc mật khẩu chưa đúng (mật khẩu mẫu: ${DEMO_PASSWORD}).`,
    };
  }
  if (!account.active) {
    return {
      ok: false,
      errorCode: 'ACCOUNT_DISABLED',
      message: 'Tài khoản đã bị vô hiệu hóa ở Lớp 1A.',
    };
  }
  if (!account.hasCtsvAccess) {
    return {
      ok: false,
      errorCode: 'CTSV_ACCESS_DENIED',
      message: 'Tài khoản chưa được cấp quyền cổng ctsv.access.',
    };
  }
  return { ok: true, account };
}
