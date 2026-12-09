import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import { listIdentities } from './authzAdminApi';
import {
  GRANT_STATUS_LABELS,
  MAX_REASON_LENGTH,
  MIN_REASON_LENGTH,
  displayIdentityName,
  extractConflictDetail,
  extractFieldErrorMap,
  validateReason,
} from './authzAdminModel';
import type {
  GrantStatus,
  HasNextPage,
  IdentitySummaryResponse,
  OffsetPage,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function GrantStatusBadge({ status }: { status: GrantStatus }) {
  const toneClass =
    status === 'ACTIVE'
      ? styles.badgeActive
      : status === 'SCHEDULED'
        ? styles.badgeScheduled
        : styles.badgeEnded;
  const iconName = status === 'ACTIVE' ? 'check' : status === 'SCHEDULED' ? 'clock' : 'lock';
  return (
    <span className={`${styles.badgeInline} ${toneClass}`}>
      <Icon name={iconName} size={13} />
      {GRANT_STATUS_LABELS[status] ?? status}
    </span>
  );
}

export function InlineBanner({
  tone,
  title,
  children,
  action,
}: {
  tone: 'info' | 'success' | 'warning' | 'danger';
  title?: string;
  children?: ReactNode;
  action?: ReactNode;
}) {
  const toneClass =
    tone === 'success'
      ? styles.bannerSuccess
      : tone === 'warning'
        ? styles.bannerWarning
        : tone === 'danger'
          ? styles.bannerDanger
          : styles.bannerInfo;
  return (
    <div
      className={`${styles.banner} ${toneClass}`}
      role={tone === 'danger' ? 'alert' : 'status'}
    >
      <div className={styles.bannerBody}>
        {title && <span className={styles.bannerTitle}>{title}</span>}
        {children}
      </div>
      {action && <div className={styles.actionGroup}>{action}</div>}
    </div>
  );
}

export function StatePanel({
  loading,
  error,
  empty,
  emptyTitle,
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
      <div className={styles.stateBox} role="status" aria-busy="true">
        <p>Đang tải dữ liệu…</p>
      </div>
    );
  }
  if (error) {
    const isNotFound = error instanceof ApiError && error.status === 404;
    const isForbidden = error instanceof ApiError && error.status === 403;
    return (
      <div className={styles.stateBox} role="alert">
        <h3>
          {isNotFound
            ? 'Không tìm thấy tài nguyên'
            : isForbidden
              ? 'Không đủ quyền truy cập'
              : 'Không thể tải dữ liệu'}
        </h3>
        <p>{errorMessage(error)}</p>
        {onRetry && !isNotFound && !isForbidden && (
          <Button variant="secondary" onClick={onRetry}>
            Thử lại
          </Button>
        )}
      </div>
    );
  }
  if (empty) {
    return (
      <div className={styles.stateBox}>
        <h3>{emptyTitle ?? 'Chưa có dữ liệu'}</h3>
        {emptyMessage && <p>{emptyMessage}</p>}
        {emptyAction}
      </div>
    );
  }
  return null;
}

export function AdminDialog({
  title,
  size = 'md',
  busy = false,
  onClose,
  footer,
  children,
}: {
  title: string;
  size?: 'md' | 'lg';
  busy?: boolean;
  onClose: () => void;
  footer?: ReactNode;
  children: ReactNode;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const previousFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    previousFocusRef.current =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const dialog = dialogRef.current;
    if (dialog && !dialog.open) {
      dialog.showModal();
    }
    return () => {
      if (dialog?.open) {
        dialog.close();
      }
      const prev = previousFocusRef.current;
      const prevDisabled = Boolean(prev && 'disabled' in prev && (prev as HTMLButtonElement).disabled);
      if (prev && prev.isConnected && !prevDisabled) {
        prev.focus();
      } else {
        const remainingDialogs = document.querySelectorAll<HTMLDialogElement>('dialog[open]');
        const topDialog = remainingDialogs[remainingDialogs.length - 1];
        topDialog
          ?.querySelector<HTMLElement>('button:not([disabled]), input:not([disabled]), [tabindex="0"]')
          ?.focus();
      }
    };
  }, []);

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      className={`${styles.dialog} ${size === 'lg' ? styles.dialogLarge : ''}`}
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) {
          onClose();
        }
      }}
      onClick={(event) => {
        if (event.target === dialogRef.current && !busy) {
          onClose();
        }
      }}
    >
      <div className={styles.dialogFrame}>
        <div className={styles.dialogHeader}>
          <h2 id={titleId}>{title}</h2>
          <button
            type="button"
            className={styles.dialogClose}
            aria-label="Đóng hộp thoại"
            disabled={busy}
            onClick={onClose}
          >
            <Icon name="close" size={18} />
          </button>
        </div>
        <div className={styles.dialogBody}>{children}</div>
        {footer && <div className={styles.dialogFooter}>{footer}</div>}
      </div>
    </dialog>
  );
}

export function ReasonField({
  label,
  value,
  onChange,
  error,
  disabled = false,
  placeholder,
  hintSuffix = '.',
}: {
  label: string;
  value: string;
  onChange: (nextValue: string) => void;
  error?: string;
  disabled?: boolean;
  placeholder: string;
  hintSuffix?: string;
}) {
  const textareaId = useId();
  const hintId = useId();
  const errorId = useId();
  const trimmedLen = value.trim().length;
  return (
    <div className={styles.filterField}>
      <label htmlFor={textareaId}>
        {label} (bắt buộc, {MIN_REASON_LENGTH}–{MAX_REASON_LENGTH} ký tự)
      </label>
      <textarea
        id={textareaId}
        rows={3}
        maxLength={MAX_REASON_LENGTH}
        value={value}
        disabled={disabled}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${hintId} ${errorId}` : hintId}
        placeholder={placeholder}
        onChange={(e) => onChange(e.currentTarget.value)}
      />
      <span id={hintId} className={styles.fieldHint}>
        Đã nhập {trimmedLen}/{MAX_REASON_LENGTH} ký tự{hintSuffix}
      </span>
      {error && (
        <span id={errorId} role="alert" className={styles.fieldError}>
          {error}
        </span>
      )}
    </div>
  );
}

export function ConfirmReasonDialog({
  title,
  description,
  confirmLabel,
  confirmVariant = 'primary',
  onConfirm,
  onReloadConflict,
  onClose,
}: {
  title: string;
  description: ReactNode;
  confirmLabel: string;
  confirmVariant?: 'primary' | 'danger';
  onConfirm: (reason: string) => Promise<void>;
  onReloadConflict?: () => void;
  onClose: () => void;
}) {
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState('');
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);
  const formId = useId();
  const isEtagConflict =
    submitError instanceof ApiError &&
    (submitError.status === 412 || submitError.code === 'ETAG_MISMATCH');

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current) {
      return;
    }
    const validation = validateReason(reason);
    if (validation) {
      setReasonError(validation);
      return;
    }
    inFlightRef.current = true;
    setReasonError('');
    setSubmitError(null);
    setBusy(true);
    try {
      await onConfirm(reason.trim());
    } catch (err) {
      const fields = extractFieldErrorMap(err);
      if (fields.reason) {
        setReasonError(fields.reason);
      }
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <AdminDialog
      title={title}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          <Button
            type="submit"
            form={formId}
            variant={confirmVariant}
            disabled={busy}
          >
            {busy ? 'Đang xử lý…' : confirmLabel}
          </Button>
        </>
      }
    >
      <form id={formId} className={styles.formStack} noValidate onSubmit={handleSubmit}>
        <InlineBanner tone={confirmVariant === 'danger' ? 'warning' : 'info'}>
          {description}
        </InlineBanner>
        {submitError != null && (
          <InlineBanner
            tone="danger"
            title={isEtagConflict ? 'Xung đột phiên bản dữ liệu (412)' : 'Không thể thực hiện thao tác'}
            action={
              isEtagConflict && onReloadConflict ? (
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => {
                    onReloadConflict();
                    onClose();
                  }}
                >
                  Tải lại bản mới nhất
                </Button>
              ) : undefined
            }
          >
            <span>{extractConflictDetail(submitError) || errorMessage(submitError)}</span>
          </InlineBanner>
        )}
        <ReasonField
          label="Lý do thực hiện"
          value={reason}
          disabled={busy}
          error={reasonError}
          placeholder="Nhập lý do nghiệp vụ để ghi nhật ký phân quyền…"
          hintSuffix=" (sau khi bỏ khoảng trắng đầu/cuối)."
          onChange={(nextValue) => {
            setReason(nextValue);
            if (reasonError) {
              setReasonError('');
            }
          }}
        />
      </form>
    </AdminDialog>
  );
}

export function OffsetPaginationBar({
  page,
  onPageChange,
  disabled = false,
}: {
  page: OffsetPage;
  onPageChange: (nextPage: number) => void;
  disabled?: boolean;
}) {
  const totalPages = Math.max(1, page.totalPages);
  return (
    <div className={styles.pagination}>
      <span>
        Trang <strong>{page.number + 1}</strong> / {totalPages} · Tổng{' '}
        <strong>{page.totalElements}</strong> bản ghi
      </span>
      <div className={styles.actionGroup}>
        <Button
          variant="secondary"
          className={styles.compactBtn}
          disabled={disabled || page.number <= 0}
          onClick={() => onPageChange(page.number - 1)}
        >
          Trang trước
        </Button>
        <Button
          variant="secondary"
          className={styles.compactBtn}
          disabled={disabled || page.number + 1 >= totalPages}
          onClick={() => onPageChange(page.number + 1)}
        >
          Trang sau
        </Button>
      </div>
    </div>
  );
}

export function HasNextPaginationBar({
  page,
  itemCount,
  onPageChange,
  disabled = false,
}: {
  page: HasNextPage;
  itemCount: number;
  onPageChange: (nextPage: number) => void;
  disabled?: boolean;
}) {
  return (
    <div className={styles.pagination}>
      <span>
        Trang <strong>{page.number + 1}</strong> · Hiển thị {itemCount} tài khoản
        {page.hasNext ? ' (còn trang tiếp theo)' : ''}
      </span>
      <div className={styles.actionGroup}>
        <Button
          variant="secondary"
          className={styles.compactBtn}
          disabled={disabled || page.number <= 0}
          onClick={() => onPageChange(page.number - 1)}
        >
          Trang trước
        </Button>
        <Button
          variant="secondary"
          className={styles.compactBtn}
          disabled={disabled || !page.hasNext}
          onClick={() => onPageChange(page.number + 1)}
        >
          Trang sau
        </Button>
      </div>
    </div>
  );
}

export function UserPicker({
  client,
  label,
  selected,
  onSelect,
  disabled = false,
  profileType,
  activeOnly = false,
  compact = false,
  error,
  onOpenIdentityDirectory,
}: {
  client: AuthClient;
  label: string;
  selected: IdentitySummaryResponse | null;
  onSelect: (user: IdentitySummaryResponse | null) => void;
  disabled?: boolean;
  profileType?: '' | 'staff' | 'student';
  activeOnly?: boolean;
  compact?: boolean;
  error?: string;
  onOpenIdentityDirectory?: () => void;
}) {
  const inputId = useId();
  const errorId = useId();
  const [keyword, setKeyword] = useState('');
  const [expanded, setExpanded] = useState(!compact);
  const [page, setPage] = useState(0);
  const [items, setItems] = useState<IdentitySummaryResponse[]>([]);
  const [pageInfo, setPageInfo] = useState<OffsetPage>({ number: 0, size: 8, totalElements: 0, totalPages: 1 });
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<unknown>(null);
  const showResults = !compact || expanded || keyword.trim().length > 0;

  useEffect(() => {
    if (!showResults || selected) {
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    listIdentities(
      client,
      {
        keyword: keyword.trim() || undefined,
        active: activeOnly ? 'true' : undefined,
        profileType: profileType || undefined,
        page,
        size: 8,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          setItems(res.items);
          setPageInfo(res.page);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setLoadError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, keyword, activeOnly, profileType, page, showResults, selected]);

  return (
    <div className={styles.filterField}>
      {selected ? (
        <span className={styles.fieldLabel}>{label}</span>
      ) : (
        <label htmlFor={inputId}>{label}</label>
      )}
      <div className={styles.pickerBox}>
        {selected ? (
          <div className={styles.pickerSelected}>
            <div className={styles.cellStack}>
              <span className={styles.cellPrimary}>
                {displayIdentityName(selected.fullName, selected.email, selected.userId)}
              </span>
              <span className={styles.cellSub}>
                {selected.email ?? '—'} · {selected.active ? 'Đang hoạt động' : 'Đang khóa'}
                {selected.staffId ? ` · Cán bộ #${selected.staffId}` : ''}
                {selected.studentId ? ` · Sinh viên #${selected.studentId}` : ''}
              </span>
            </div>
            <Button
              variant="secondary"
              className={styles.compactBtn}
              disabled={disabled}
              onClick={() => onSelect(null)}
            >
              Đổi người
            </Button>
          </div>
        ) : (
          <>
            <div className={styles.toolbar}>
              <input
                id={inputId}
                type="search"
                value={keyword}
                disabled={disabled}
                aria-invalid={Boolean(error)}
                aria-describedby={error ? errorId : undefined}
                placeholder="Tìm theo họ tên, email, mã cán bộ hoặc MSSV…"
                onFocus={() => {
                  if (compact) {
                    setExpanded(true);
                  }
                }}
                onChange={(e) => {
                  setKeyword(e.currentTarget.value);
                  setPage(0);
                  if (compact) {
                    setExpanded(true);
                  }
                }}
              />
              {compact && expanded && (
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => {
                    setExpanded(false);
                    setKeyword('');
                  }}
                >
                  Thu gọn
                </Button>
              )}
            </div>
            {showResults && loading && (
              <span role="status" aria-busy="true" className={styles.fieldHint}>
                Đang tra cứu danh bạ người dùng CTSV…
              </span>
            )}
            {showResults && loadError != null && (
              <span role="alert" className={styles.fieldError}>
                {errorMessage(loadError)}
              </span>
            )}
            {showResults && !loading && !loadError && items.length > 0 && (
              <ul className={styles.pickerList} aria-label="Kết quả danh bạ người dùng">
                {items.map((item) => (
                  <li key={item.userId}>
                    <button
                      type="button"
                      className={styles.pickerOption}
                      disabled={disabled}
                      onClick={() => {
                        onSelect(item);
                        if (compact) {
                          setExpanded(false);
                        }
                      }}
                    >
                      <span className={styles.cellStack}>
                        <span className={styles.cellPrimary}>
                          {displayIdentityName(item.fullName, item.email, item.userId)}
                        </span>
                        <span className={styles.cellSub}>{item.email ?? '—'}</span>
                      </span>
                      <span className={styles.pillRow}>
                        {!item.active && (
                          <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>Đã khóa</span>
                        )}
                        {item.staffId && (
                          <span className={`${styles.badgeInline} ${styles.badgeActive}`}>
                            CB #{item.staffId}
                          </span>
                        )}
                        {item.studentId && (
                          <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                            SV #{item.studentId}
                          </span>
                        )}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
            {showResults && !loading && !loadError && items.length === 0 && (
              <div className={styles.fieldHint}>
                Không tìm thấy người dùng CTSV phù hợp.
                {onOpenIdentityDirectory && (
                  <>
                    {' '}
                    <Button
                      variant="secondary"
                      className={styles.compactBtn}
                      onClick={onOpenIdentityDirectory}
                    >
                      Mở kích hoạt danh tính L1A
                    </Button>
                  </>
                )}
              </div>
            )}
            {showResults && pageInfo.totalPages > 1 && (
              <OffsetPaginationBar page={pageInfo} onPageChange={setPage} disabled={disabled || loading} />
            )}
          </>
        )}
      </div>
      {error && (
        <span id={errorId} role="alert" className={styles.fieldError}>
          {error}
        </span>
      )}
    </div>
  );
}
