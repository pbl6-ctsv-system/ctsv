import { NoticeBanner, SplitWorkspace, kitStyles } from '../../../shared/ui/kit';
import edStyles from './AuthzAdminEditorial.module.css';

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
    <SplitWorkspace wide>
      <header className={edStyles.pageHeader}>
        <div className={edStyles.pageTitleRow}>
          <h1 className={edStyles.pageTitle}>{isAuthz ? 'Phân quyền CTSV' : 'Đồng bộ dữ liệu'}</h1>
        </div>
      </header>

      <NoticeBanner
        tone="info"
        title={isAuthz ? 'Phân quyền CTSV đang được tải' : 'Đồng bộ dữ liệu từ Đào tạo'}
        action={
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
            onClick={onBackHome}
          >
            Về tổng quan
          </button>
        }
      >
        <span>
          {isAuthz
            ? 'Chức năng quản trị phân quyền đang được khởi tạo.'
            : 'Chức năng vận hành đồng bộ dữ liệu từ hệ thống Đào tạo sẽ được mở trực tiếp tại đây trong khối SYNC.'}
          {authzRevision ? ` (Phiên bản quyền: ${authzRevision})` : ''}
        </span>
      </NoticeBanner>
    </SplitWorkspace>
  );
}
