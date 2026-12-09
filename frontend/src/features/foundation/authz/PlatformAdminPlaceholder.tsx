import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import pageStyles from '../../../shared/ui/WorkspacePage.module.css';

export interface PlatformAdminPlaceholderProps {
  page: 'authz' | 'sync';
  authzRevision: string | null;
  onBackHome: () => void;
}

export function PlatformAdminPlaceholder({
  page,
  authzRevision,
  onBackHome,
}: PlatformAdminPlaceholderProps) {
  const isAuthz = page === 'authz';
  return (
    <div className={pageStyles.page}>
      <header className={pageStyles.heading}>
        <div>
          <p className={pageStyles.eyebrow}>QUẢN TRỊ HỆ THỐNG · NỀN TẢNG CTSV</p>
          <h1>{isAuthz ? 'Quản trị phân quyền 3 cấp' : 'Quản trị đồng bộ dữ liệu'}</h1>
          <p className={pageStyles.summary}>
            {isAuthz
              ? 'Quản lý bản cấp quyền, bỏ tích ngoại lệ chặn (DENY), ma trận vai trò, tắt khẩn cấp, nhật ký và danh tính L1A.'
              : 'Điều phối gói đồng bộ dữ liệu nguồn từ Đào tạo và theo dõi trạng thái vận hành.'}
          </p>
        </div>
        <span className={`${pageStyles.badge} ${pageStyles.badgeSuccess}`}>
          {isAuthz ? 'ctsv.roles.manage' : 'ctsv.sync.manage'}
        </span>
      </header>

      <section className={pageStyles.card}>
        <div className={pageStyles.cardTop}>
          <span className={pageStyles.cardIcon} aria-hidden="true">
            <Icon name="shield" size={20} />
          </span>
          <div>
            <h2>
              {isAuthz
                ? 'Khung định tuyến /quan-tri/phan-quyen đã sẵn sàng cho AUTHZ-07'
                : 'Khung định tuyến /quan-tri/dong-bo đã sẵn sàng cho SYNC-08'}
            </h2>
            <p>
              {isAuthz
                ? 'Giao diện 4 tab quản trị phân quyền và luồng User Picker / kích hoạt danh tính L1A sẽ được gắn trực tiếp vào trang này trong task AUTHZ-07.'
                : 'Màn hình vận hành đồng bộ tập trung sẽ được hoàn thiện tại khối SYNC-08. Khi quyền ctsv.sync.manage bị bỏ tích (DENY), mục này sẽ tự ẩn khỏi thanh điều hướng.'}
            </p>
            {authzRevision && (
              <p className={pageStyles.metaNote}>
                Phiên bản phân quyền hiện hành: <code>{authzRevision}</code>
              </p>
            )}
          </div>
        </div>

        <div className={pageStyles.cardFooter}>
          <Button variant="secondary" onClick={onBackHome}>
            Về không gian làm việc
          </Button>
        </div>
      </section>
    </div>
  );
}
