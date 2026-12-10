import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import {
  ModalDialog,
  NoticeBanner,
  PaginationBar,
  StatePanel as KitStatePanel,
  StatusTag,
  type NoticeTone,
  type StatusTagTone,
} from '../../../shared/ui/kit';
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
  const tone: StatusTagTone =
    status === 'ACTIVE' ? 'ok' : status === 'SCHEDULED' ? 'warn' : 'muted';
  return <StatusTag tone={tone} label={GRANT_STATUS_LABELS[status] ?? status} />;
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
  const mappedTone: NoticeTone =
    tone === 'success' ? 'ok' : tone === 'warning' ? 'warn' : tone === 'danger' ? 'err' : 'info';
  return (
    <NoticeBanner tone={mappedTone} title={title} action={action}>
      {children}
    </NoticeBanner>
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
  return (
    <KitStatePanel
      loading={loading}
      error={error}
      empty={empty}
      emptyTitle={emptyTitle}
      emptyMessage={emptyMessage}
      emptyAction={emptyAction}
      onRetry={onRetry}
    />
  );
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
  return (
    <ModalDialog title={title} size={size} busy={busy} onClose={onClose} footer={footer}>
      {children}
    </ModalDialog>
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
  return <PaginationBar page={page} disabled={disabled} onPageChange={onPageChange} />;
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
              {(() => {
                const primaryName = displayIdentityName(
                  selected.fullName,
                  selected.email,
                  selected.userId,
                );
                const emailPrefix =
                  selected.email && selected.email.trim() !== primaryName
                    ? `${selected.email.trim()} · `
                    : '';
                return (
                  <>
                    <span className={styles.cellPrimary}>{primaryName}</span>
                    <span className={styles.cellSub}>
                      {emailPrefix}
                      {selected.active ? 'Đang hoạt động' : 'Đang khóa'}
                      {selected.staffId ? ` · Cán bộ #${selected.staffId}` : ''}
                      {selected.studentId ? ` · Sinh viên #${selected.studentId}` : ''}
                    </span>
                  </>
                );
              })()}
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
                {items.map((item) => {
                  const primaryName = displayIdentityName(item.fullName, item.email, item.userId);
                  const subEmail =
                    item.email && item.email.trim() !== primaryName ? item.email.trim() : null;
                  return (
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
                          <span className={styles.cellPrimary}>{primaryName}</span>
                          {subEmail && <span className={styles.cellSub}>{subEmail}</span>}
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
                  );
                })}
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
