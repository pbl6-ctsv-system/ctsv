import type { ReactNode } from 'react';
import { ApiError } from '../../auth/auth-client.mjs';
import { errorMessage } from '../../api/error-message';
import baseStyles from './EditorialBase.module.css';
import styles from './StatePanel.module.css';

export type NoticeTone = 'info' | 'ok' | 'warn' | 'err';

const NOTICE_CLASS: Record<NoticeTone, string> = {
  info: styles.noticeInfo,
  ok: styles.noticeOk,
  warn: styles.noticeWarn,
  err: styles.noticeErr,
};

export function NoticeBanner({
  tone,
  title,
  action,
  children,
}: {
  tone: NoticeTone;
  title?: string;
  action?: ReactNode;
  children?: ReactNode;
}) {
  return (
    <div
      className={`${styles.noticeBanner} ${NOTICE_CLASS[tone]}`}
      role={tone === 'err' ? 'alert' : 'status'}
    >
      <div className={styles.noticeBody}>
        {title && <span className={styles.noticeTitle}>{title}</span>}
        {children}
      </div>
      {action && <div className={styles.noticeActions}>{action}</div>}
    </div>
  );
}

export function StatePanel({
  loading = false,
  error,
  empty = false,
  emptyTitle = 'Chưa có dữ liệu',
  emptyMessage,
  emptyAction,
  onRetry,
}: {
  loading?: boolean;
  error?: unknown;
  empty?: boolean;
  emptyTitle?: string;
  emptyMessage?: string;
  emptyAction?: ReactNode;
  onRetry?: () => void;
}) {
  if (loading) {
    return (
      <div className={styles.skeletonList} role="status" aria-busy="true" aria-label="Đang tải dữ liệu">
        <div className={styles.skeletonRow} />
        <div className={styles.skeletonRow} />
        <div className={styles.skeletonRow} />
        <div className={styles.skeletonRow} />
      </div>
    );
  }

  if (error != null) {
    const isNotFound = error instanceof ApiError && error.status === 404;
    const isForbidden = error instanceof ApiError && error.status === 403;
    return (
      <div className={styles.statePanel} role="alert">
        <h3 className={styles.statePanelTitle}>
          {isNotFound
            ? 'Không tìm thấy tài nguyên'
            : isForbidden
              ? 'Không đủ quyền truy cập'
              : 'Không thể tải dữ liệu'}
        </h3>
        <p className={styles.statePanelMessage}>{errorMessage(error)}</p>
        {onRetry && !isNotFound && !isForbidden && (
          <div className={styles.statePanelActions}>
            <button
              type="button"
              className={`${baseStyles.btn} ${baseStyles.btnSecondary}`}
              onClick={onRetry}
            >
              Thử lại
            </button>
          </div>
        )}
      </div>
    );
  }

  if (empty) {
    return (
      <div className={styles.statePanel}>
        <h3 className={styles.statePanelTitle}>{emptyTitle}</h3>
        {emptyMessage && <p className={styles.statePanelMessage}>{emptyMessage}</p>}
        {emptyAction && <div className={styles.statePanelActions}>{emptyAction}</div>}
      </div>
    );
  }

  return null;
}
