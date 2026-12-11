import { useId, type MouseEvent } from 'react';
import {
  EditorialTabs,
  NoticeBanner,
  SplitWorkspace,
  StatusTag,
  kitStyles,
  type EditorialTabItem,
} from '../../../shared/ui/kit';
import type { DynamicScope, SubsystemAreaPageProps } from '../../../shared/authz/authzTypes';
import styles from './DrlAreaPage.module.css';

export type DrlAreaPageProps = SubsystemAreaPageProps;

const ROLE_LABELS: Record<string, string> = {
  sinh_vien: 'Sinh viên',
  lop_truong: 'Lớp trưởng',
  gvcn: 'Giảng viên chủ nhiệm',
  khoa: 'Đại diện Khoa',
};

const SCOPE_TITLES: Record<DynamicScope | 'QUAN_LY', string> = {
  CA_NHAN: 'Điểm rèn luyện của tôi',
  LOP: 'Quản lý Điểm rèn luyện cấp Lớp',
  DON_VI: 'Quản lý Điểm rèn luyện cấp Khoa',
  QUAN_LY: 'Quản lý Điểm rèn luyện toàn trường',
};

function readLifecycleFromUrl(currentUrl: string, historyOnly: boolean): 'ACTIVE' | 'HISTORY' {
  if (historyOnly) {
    return 'HISTORY';
  }
  try {
    const parsed = new URL(currentUrl, 'https://ctsv.local');
    return parsed.searchParams.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE';
  } catch {
    return 'ACTIVE';
  }
}

export function DrlAreaPage({
  scope,
  area,
  managementPermissions,
  managementSubMenus,
  activeSubMenu,
  subPath,
  currentUrl,
  degraded,
  onNavigate,
  onRetryDegraded,
}: DrlAreaPageProps) {
  const baseId = useId();
  const scopeTitle = SCOPE_TITLES[scope];
  const historyOnly = area?.mode === 'HISTORY_ONLY';
  const lifecycle = readLifecycleFromUrl(currentUrl, historyOnly);
  const basePathname = currentUrl.split('?')[0];

  function switchLifecycle(next: 'ACTIVE' | 'HISTORY') {
    onNavigate(basePathname + '?roundLifecycle=' + next);
  }

  function handleNav(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (
      event.defaultPrevented ||
      event.button !== 0 ||
      event.ctrlKey ||
      event.metaKey ||
      event.shiftKey ||
      event.altKey
    ) {
      return;
    }
    event.preventDefault();
    onNavigate(href);
  }

  const effectivePerms = scope === 'QUAN_LY' ? managementPermissions : area?.navPermissions ?? [];
  const permSet = new Set(managementPermissions);
  const allowedSubMenus = managementSubMenus.filter((sub) =>
    sub.requiredPermissions.some((code) => permSet.has(code)),
  );

  const lifecycleTabs: EditorialTabItem<'ACTIVE' | 'HISTORY'>[] = historyOnly
    ? [{ id: 'HISTORY', label: 'Lịch sử' }]
    : [
        { id: 'ACTIVE', label: 'Đang mở' },
        { id: 'HISTORY', label: 'Lịch sử' },
      ];

  const headingTitle = degraded ? 'Điểm rèn luyện' : activeSubMenu ? activeSubMenu.label : scopeTitle;

  return (
    <SplitWorkspace wide>
      <header className={styles.pageHeader}>
        <h1 className={styles.pageTitle}>{headingTitle}</h1>
        {degraded ? (
          <StatusTag tone="err" label="Gián đoạn" />
        ) : historyOnly ? (
          <StatusTag tone="warn" label="Chỉ xem lịch sử" />
        ) : (
          <StatusTag tone="ok" label={scope === 'QUAN_LY' ? 'Quyền quản lý' : 'Đang mở'} />
        )}
      </header>

      {degraded && (
        <NoticeBanner
          tone="warn"
          title="Phân hệ Điểm rèn luyện tạm thời gián đoạn"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={onRetryDegraded}
            >
              Thử lại
            </button>
          }
        >
          <span>
            Không thể tải thông tin phân công theo đợt vào lúc này. Vui lòng thử lại; các khu vực và
            chức năng khác vẫn hoạt động bình thường.
          </span>
        </NoticeBanner>
      )}

      {area && area.roleAccess.length > 0 && (
        <div className={styles.roleBadges} aria-label="Vai trò trong khu vực">
          {area.roleAccess.map((role) => (
            <StatusTag
              key={role.roleCode}
              tone={role.mode === 'HISTORY_ONLY' ? 'warn' : 'info'}
              label={`${ROLE_LABELS[role.roleCode] ?? role.roleCode} · ${
                role.mode === 'HISTORY_ONLY' ? 'Chỉ xem lịch sử' : 'Đang mở'
              }`}
            />
          ))}
        </div>
      )}

      {historyOnly && (
        <NoticeBanner tone="warn" title="Chế độ lịch sử · Chỉ đọc">
          <span>
            Hiện không có đợt đang mở cho phân công này. Bạn chỉ có thể tra cứu kết quả các đợt đã
            hoàn tất; mọi thao tác ghi và ký số đều bị tắt.
          </span>
        </NoticeBanner>
      )}

      {area && !degraded && (
        <EditorialTabs
          baseId={baseId}
          ariaLabel="Vòng đời đợt Điểm rèn luyện"
          tabs={lifecycleTabs}
          activeTab={lifecycle}
          onSelect={switchLifecycle}
        />
      )}

      {!degraded && (
        <section
          id={area ? `${baseId}-panel-${lifecycle}` : undefined}
          role={area ? 'tabpanel' : undefined}
          aria-labelledby={area ? `${baseId}-tab-${lifecycle}` : undefined}
          className={styles.panel}
        >
          <div className={styles.panelHead}>
            <h2>
              {scope === 'QUAN_LY'
                ? activeSubMenu
                  ? `Không gian tác nghiệp: ${activeSubMenu.label}`
                  : 'Không gian quản lý Điểm rèn luyện đã sẵn sàng'
                : lifecycle === 'HISTORY'
                  ? 'Danh sách đợt lịch sử (Chỉ đọc)'
                  : 'Danh sách đợt đang mở'}
            </h2>
            <p>
              Khung phân quyền và định tuyến khu vực đã được xác minh theo phiên hiện tại. Các màn
              nghiệp vụ chi tiết (biểu mẫu, chấm điểm, hồ sơ PDF và ký số) sẽ được nối trực tiếp vào
              khu vực này ở khối DRL.
            </p>
            {subPath && (
              <p className={styles.metaNote}>
                Đường dẫn chi tiết đang mở: <code translate="no">{subPath}</code> (kiểm phạm vi đối
                tượng do backend quyết định).
              </p>
            )}
          </div>

          {scope === 'QUAN_LY' && !activeSubMenu && allowedSubMenus.length > 0 && (
            <div className={styles.subMenuGrid} aria-label="Chức năng quản lý Điểm rèn luyện">
              {allowedSubMenus.map((sub) => {
                const href = '/quan-ly/drl/' + sub.slug;
                return (
                  <a
                    key={sub.id}
                    href={href}
                    className={styles.subMenuCard}
                    onClick={(event) => handleNav(event, href)}
                  >
                    <strong>{sub.label}</strong>
                    <small>{sub.description}</small>
                  </a>
                );
              })}
            </div>
          )}

          <div className={styles.permBlock}>
            <h3>Quyền hiệu lực đang áp dụng ({effectivePerms.length})</h3>
            {effectivePerms.length > 0 ? (
              <ul className={styles.permList}>
                {effectivePerms.map((code) => (
                  <li key={code}>
                    <code translate="no">{code}</code>
                  </li>
                ))}
              </ul>
            ) : (
              <p className={styles.muted}>Không có mã quyền hiệu lực nào trong khu vực này.</p>
            )}
          </div>

          <div className={styles.panelFooter}>
            <a href="/" className={styles.backLink} onClick={(event) => handleNav(event, '/')}>
              ← Về tổng quan
            </a>
          </div>
        </section>
      )}
    </SplitWorkspace>
  );
}
