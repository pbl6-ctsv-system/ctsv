import type { KeyboardEvent, MouseEvent } from 'react';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import pageStyles from '../../../shared/ui/WorkspacePage.module.css';
import type { DynamicScope, SubsystemAreaPageProps } from '../../../shared/authz/authzTypes';
import styles from './DrlAreaPage.module.css';

export type DrlAreaPageProps = SubsystemAreaPageProps;

const ROLE_LABELS: Record<string, string> = {
  sinh_vien: 'Sinh viên',
  lop_truong: 'Lớp trưởng',
  gvcn: 'Giảng viên chủ nhiệm',
  khoa: 'Đại diện Khoa',
};

const SCOPE_META: Record<DynamicScope | 'QUAN_LY', { eyebrow: string; title: string; summary: string }> = {
  CA_NHAN: {
    eyebrow: 'KHU VỰC CÁ NHÂN · ĐIỂM RÈN LUYỆN',
    title: 'Điểm rèn luyện của tôi',
    summary: 'Tự đánh giá phiếu điểm rèn luyện trong đợt đang mở và tra cứu kết quả các học kỳ đã hoàn tất.',
  },
  LOP: {
    eyebrow: 'KHU VỰC LỚP · ĐIỂM RÈN LUYỆN',
    title: 'Quản lý Điểm rèn luyện cấp Lớp',
    summary: 'Chấm điểm lớp, lập hồ sơ họp lớp và xác nhận theo phân công lớp–đợt hiện hành.',
  },
  DON_VI: {
    eyebrow: 'KHU VỰC ĐƠN VỊ · ĐIỂM RÈN LUYỆN',
    title: 'Quản lý Điểm rèn luyện cấp Khoa',
    summary: 'Rà soát, ký số biên bản cấp Khoa và bàn giao kết quả điểm rèn luyện về Phòng CTSV.',
  },
  QUAN_LY: {
    eyebrow: 'KHU VỰC QUẢN LÝ · ĐIỂM RÈN LUYỆN',
    title: 'Quản lý Điểm rèn luyện toàn trường',
    summary: 'Tổ chức đợt, quản lý biểu mẫu tiêu chí, rà soát công bố và đối soát ký số theo quyền được cấp.',
  },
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
  const meta = SCOPE_META[scope];
  const historyOnly = area?.mode === 'HISTORY_ONLY';
  const lifecycle = readLifecycleFromUrl(currentUrl, historyOnly);
  const basePathname = currentUrl.split('?')[0];

  function switchLifecycle(next: 'ACTIVE' | 'HISTORY') {
    onNavigate(basePathname + '?roundLifecycle=' + next);
  }

  function handleNav(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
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

  function handleTabKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    if (historyOnly) {
      return;
    }
    let next: 'ACTIVE' | 'HISTORY' | null = null;
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      next = lifecycle === 'ACTIVE' ? 'HISTORY' : 'ACTIVE';
    } else if (event.key === 'Home') {
      next = 'ACTIVE';
    } else if (event.key === 'End') {
      next = 'HISTORY';
    }
    if (next) {
      event.preventDefault();
      switchLifecycle(next);
      document.getElementById(next === 'ACTIVE' ? 'drl-tab-active' : 'drl-tab-history')?.focus();
    }
  }

  const headingEyebrow = degraded ? 'PHÂN HỆ ĐIỂM RÈN LUYỆN' : meta.eyebrow;
  const headingTitle = degraded ? 'Điểm rèn luyện' : activeSubMenu ? activeSubMenu.label : meta.title;
  const headingSummary = degraded
    ? 'Hệ thống chưa đọc được thông tin phân công Điểm rèn luyện trong đợt này.'
    : activeSubMenu
      ? activeSubMenu.description
      : meta.summary;

  return (
    <div className={pageStyles.page}>
      <header className={pageStyles.heading}>
        <div>
          <p className={pageStyles.eyebrow}>{headingEyebrow}</p>
          <h1>{headingTitle}</h1>
          <p className={pageStyles.summary}>{headingSummary}</p>
        </div>
        {degraded ? (
          <span className={`${pageStyles.badge} ${pageStyles.badgeDanger}`}>Gián đoạn</span>
        ) : historyOnly ? (
          <span className={`${pageStyles.badge} ${pageStyles.badgeHistory}`}>Chỉ xem lịch sử</span>
        ) : (
          <span className={`${pageStyles.badge} ${pageStyles.badgeSuccess}`}>
            {scope === 'QUAN_LY' ? 'Quyền quản lý' : 'Đang mở'}
          </span>
        )}
      </header>

      {degraded && (
        <div className={styles.warningBanner} role="alert">
          <div>
            <strong>Phân hệ Điểm rèn luyện tạm thời gián đoạn</strong>
            <p>
              Không thể tải thông tin phân công theo đợt vào lúc này. Vui lòng thử lại; các khu vực và chức năng khác vẫn hoạt động bình thường.
            </p>
          </div>
          <Button variant="secondary" onClick={onRetryDegraded}>
            Thử lại
          </Button>
        </div>
      )}

      {area && area.roleAccess.length > 0 && (
        <div className={styles.roleBadges} aria-label="Vai trò trong khu vực">
          {area.roleAccess.map((role) => (
            <span
              key={role.roleCode}
              className={`${pageStyles.badge} ${role.mode === 'HISTORY_ONLY' ? pageStyles.badgeHistory : pageStyles.badgeNeutral}`}
            >
              {ROLE_LABELS[role.roleCode] ?? role.roleCode} ·{' '}
              {role.mode === 'HISTORY_ONLY' ? 'Chỉ xem lịch sử' : 'Đang mở'}
            </span>
          ))}
        </div>
      )}

      {historyOnly && (
        <div className={styles.historyBanner} role="status">
          <Icon name="clock" size={18} />
          <div>
            <strong>Chế độ lịch sử · Chỉ đọc</strong>
            <p>
              Hiện không có đợt đang mở cho phân công này. Bạn chỉ có thể tra cứu kết quả các đợt đã hoàn tất; mọi thao tác ghi và ký số đều bị tắt.
            </p>
          </div>
        </div>
      )}

      {area && !degraded && (
        <div className={styles.tabs} role="tablist" aria-label="Vòng đời đợt Điểm rèn luyện">
          {!historyOnly && (
            <button
              id="drl-tab-active"
              type="button"
              role="tab"
              aria-selected={lifecycle === 'ACTIVE'}
              aria-controls="drl-lifecycle-panel"
              tabIndex={lifecycle === 'ACTIVE' ? 0 : -1}
              className={`${styles.tab}${lifecycle === 'ACTIVE' ? ` ${styles.tabActive}` : ''}`}
              onClick={() => switchLifecycle('ACTIVE')}
              onKeyDown={handleTabKeyDown}
            >
              Đang mở
            </button>
          )}
          <button
            id="drl-tab-history"
            type="button"
            role="tab"
            aria-selected={lifecycle === 'HISTORY'}
            aria-controls="drl-lifecycle-panel"
            tabIndex={lifecycle === 'HISTORY' ? 0 : -1}
            className={`${styles.tab}${lifecycle === 'HISTORY' ? ` ${styles.tabActive}` : ''}`}
            onClick={() => switchLifecycle('HISTORY')}
            onKeyDown={handleTabKeyDown}
          >
            Lịch sử
          </button>
        </div>
      )}

      {!degraded && (
        <section
          id={area ? 'drl-lifecycle-panel' : undefined}
          role={area ? 'tabpanel' : undefined}
          aria-labelledby={area ? (lifecycle === 'HISTORY' ? 'drl-tab-history' : 'drl-tab-active') : undefined}
          className={pageStyles.card}
        >
          <div className={pageStyles.cardTop}>
            <span className={pageStyles.cardIcon} aria-hidden="true">
              <Icon name="check" size={20} />
            </span>
            <div>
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
                Khung phân quyền và định tuyến khu vực đã được xác minh theo phiên hiện tại. Các màn nghiệp vụ chi tiết (biểu mẫu, chấm điểm, hồ sơ PDF và ký số) sẽ được nối trực tiếp vào khu vực này ở khối DRL.
              </p>
              {subPath && (
                <p className={pageStyles.metaNote}>
                  Đường dẫn chi tiết đang mở: <code>{subPath}</code> (kiểm phạm vi đối tượng do backend quyết định).
                </p>
              )}
            </div>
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
                    <code>{code}</code>
                  </li>
                ))}
              </ul>
            ) : (
              <p className={styles.muted}>Không có mã quyền hiệu lực nào trong khu vực này.</p>
            )}
          </div>

          <div className={pageStyles.cardFooter}>
            <a
              href="/"
              className={styles.backLink}
              onClick={(event) => handleNav(event, '/')}
            >
              ← Về không gian làm việc
            </a>
          </div>
        </section>
      )}
    </div>
  );
}
