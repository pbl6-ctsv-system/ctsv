import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import {
  ModalDialog,
  NoticeBanner,
  PaginationBar,
  SearchBox,
  StatePanel as KitStatePanel,
  StatusTag,
  kitStyles,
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
  hintSuffix = '',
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
      <div className={styles.reasonMetaRow}>
        <label htmlFor={textareaId}>
          {label} (bắt buộc, {MIN_REASON_LENGTH}–{MAX_REASON_LENGTH} ký tự)
        </label>
        <span id={hintId} className={`${styles.fieldHint} ${kitStyles.tabular}`}>
          {trimmedLen}/{MAX_REASON_LENGTH}
          {hintSuffix}
        </span>
      </div>
      <textarea
        onKeyDown={(event) => {
          if (event.key !== 'Enter' || !(event.ctrlKey || event.metaKey) || event.defaultPrevented
            || event.repeat || event.nativeEvent.isComposing) return;
          const form = event.currentTarget.form;
          if (!form) return;
          const submit = Array.from(form.elements).find((element) =>
            element instanceof HTMLButtonElement && element.type === 'submit');
          if (!(submit instanceof HTMLButtonElement) || submit.disabled) return;
          event.preventDefault();
          form.requestSubmit(submit);
        }}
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
  const formRef = useRef<HTMLFormElement>(null);
  const confirmDiscard = useDirtyGuard(reason.length > 0);
  function dismiss() {
    if (!inFlightRef.current && confirmDiscard()) onClose();
  }

  useEffect(() => {
    if (reasonError && !busy) formRef.current?.querySelector('textarea')?.focus();
  }, [reasonError, busy]);

  const isEtagConflict =
    submitError instanceof ApiError &&
    (submitError.status === 412 || submitError.code === 'ETAG_MISMATCH');

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    if (inFlightRef.current || isEtagConflict) {
      return;
    }
    const validation = validateReason(reason);
    if (validation) {
      setReasonError(validation);
      formRef.current?.querySelector('textarea')?.focus();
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

  const confirmBtnClass =
    confirmVariant === 'danger'
      ? `${kitStyles.btn} ${kitStyles.btnDanger}`
      : `${kitStyles.btn} ${kitStyles.btnPrimary}`;

  return (
    <AdminDialog
      title={title}
      busy={busy}
      onClose={dismiss}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={busy}
            onClick={dismiss}
          >
            Hủy
          </button>
          <button type="submit" form={formId} className={confirmBtnClass} disabled={busy || isEtagConflict}>
            {busy ? 'Đang xử lý…' : confirmLabel}
          </button>
        </>
      }
    >
      <form ref={formRef} id={formId} className={styles.modalStack} noValidate onSubmit={handleSubmit}>
        <InlineBanner tone={confirmVariant === 'danger' ? 'warning' : 'info'}>
          {description}
        </InlineBanner>
        {submitError != null && (
          <InlineBanner
            tone="danger"
            title={isEtagConflict ? 'Xung đột phiên bản dữ liệu (412)' : 'Không thể thực hiện thao tác'}
            action={
              isEtagConflict && onReloadConflict ? (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => {
                    onReloadConflict();
                    onClose();
                  }}
                >
                  Tải lại bản mới nhất
                </button>
              ) : undefined
            }
          >
            <span>{extractConflictDetail(submitError) || errorMessage(submitError)}</span>
            {isEtagConflict && onReloadConflict && <span> Tải lại sẽ bỏ lý do vừa nhập.</span>}
          </InlineBanner>
        )}
        <ReasonField
          label="Lý do thực hiện"
          value={reason}
          disabled={busy}
          error={reasonError}
          placeholder="Nhập lý do nghiệp vụ để ghi nhật ký phân quyền…"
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

export function UserPicker({
  client,
  label,
  selected,
  onSelect,
  disabled = false,
  fixedSelection = false,
  profileType,
  grantRoleCode,
  grantModuleCode,
  activeOnly = false,
  compact = false,
  reloadTick = 0,
  error,
  onOpenIdentityDirectory,
}: {
  client: AuthClient;
  label: string;
  selected: Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null;
  onSelect: (user: IdentitySummaryResponse | null) => void;
  disabled?: boolean;
  fixedSelection?: boolean;
  profileType?: '' | 'staff' | 'student';
  grantRoleCode?: string;
  grantModuleCode?: string;
  activeOnly?: boolean;
  compact?: boolean;
  reloadTick?: number;
  error?: string;
  onOpenIdentityDirectory?: () => void;
}) {
  const inputId = useId();
  const errorId = useId();
  const [keyword, setKeyword] = useState('');
  const term = keyword.trim();
  const debouncedKeyword = useDebouncedValue(term, 300);
  const [retry, setRetry] = useState(0);
  const [expanded, setExpanded] = useState(!compact);
  const [page, setPage] = useState(0);
  const [items, setItems] = useState<IdentitySummaryResponse[]>([]);
  const [pageInfo, setPageInfo] = useState<OffsetPage>({
    number: 0,
    size: 8,
    totalElements: 0,
    totalPages: 1,
  });
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<unknown>(null);
  const pending = loading || term !== debouncedKeyword;
  const showResults = !compact || expanded || keyword.trim().length > 0;

  useEffect(() => {
    if (!showResults || selected || term !== debouncedKeyword) {
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    queueMicrotask(() => {
      if (controller.signal.aborted) return;
      void listIdentities(
        client,
        {
          keyword: debouncedKeyword.trim() || undefined,
          active: activeOnly ? 'true' : undefined,
          profileType: profileType || undefined,
          roleCode: grantRoleCode,
          moduleCode: grantModuleCode,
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
    });
    return () => controller.abort();
  }, [client, term, debouncedKeyword, retry, activeOnly, profileType, grantRoleCode, grantModuleCode, page, showResults, selected, reloadTick]);

  return (
    <div className={styles.filterField}>
      <span className={styles.fieldLabel}>{label}</span>
      <div className={styles.pickerFlat}>
        {selected ? (
          <div className={styles.pickerSelectedBar}>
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
                      Mã người dùng #{selected.userId} · {emailPrefix}
                      {selected.active ? 'Đang hoạt động' : 'Đang khóa'}
                      {selected.staffId ? ` · Cán bộ #${selected.staffId}` : ''}
                      {selected.studentId ? ` · Sinh viên #${selected.studentId}` : ''}
                    </span>
                  </>
                );
              })()}
            </div>
            {!fixedSelection && (
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                disabled={disabled}
                onClick={() => onSelect(null)}
              >
                Đổi người
              </button>
            )}
          </div>
        ) : (
          <>
            <div className={styles.pickerSearchRow}>
              <SearchBox
                id={inputId}
                label={label}
                value={keyword}
                placeholder="Tìm theo họ tên…"
                disabled={disabled}
                ariaInvalid={Boolean(error)}
                ariaDescribedBy={error ? errorId : undefined}
                className={styles.pickerSearchGrow}
                onFocus={() => {
                  if (compact) {
                    setExpanded(true);
                  }
                }}
                onChange={(nextValue) => {
                  setKeyword(nextValue);
                  setPage(0);
                  if (compact) {
                    setExpanded(true);
                  }
                }}
              />
              {compact && !expanded && (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => setExpanded(true)}
                >
                  Xem danh bạ
                </button>
              )}
              {compact && expanded && (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => {
                    setExpanded(false);
                    setKeyword('');
                  }}
                >
                  Thu gọn
                </button>
              )}
            </div>
            {showResults && pending && items.length === 0 && (
              <span role="status" aria-busy="true" className={styles.fieldHint}>
                Đang tra cứu danh bạ người dùng CTSV…
              </span>
            )}
            {showResults && !pending && loadError != null && (
              <span role="alert" className={styles.fieldError}>
                {errorMessage(loadError)}
                <button type="button" className={kitStyles.rowTriggerBtn}
                  onClick={() => setRetry((value) => value + 1)}>Thử lại</button>
              </span>
            )}
            {showResults && !loadError && items.length > 0 && (
              <ul className={styles.pickerFlatList} aria-label="Kết quả danh bạ người dùng" aria-busy={pending}>
                {items.map((item) => {
                  const primaryName = displayIdentityName(item.fullName, item.email, item.userId);
                  const subEmail =
                    item.email && item.email.trim() !== primaryName ? item.email.trim() : null;
                  return (
                    <li key={item.userId}>
                      <button
                        type="button"
                        className={styles.pickerFlatOption}
                        disabled={disabled || pending || (activeOnly && !item.active)}
                        onClick={() => {
                          onSelect(item);
                          if (compact) {
                            setExpanded(false);
                          }
                        }}
                      >
                        <span className={styles.cellStack}>
                          <span className={styles.cellPrimary}>{primaryName}</span>
                          <span className={styles.cellSub}>Mã người dùng #{item.userId}{subEmail && ' · '+subEmail}</span>
                        </span>
                        <span className={styles.pillRow}>
                          {!item.active && <StatusTag tone="err" label="Đã khóa" />}
                          {item.staffId && <StatusTag tone="info" label={`CB #${item.staffId}`} />}
                          {item.employmentConfirmationRequired && <StatusTag tone="warn" label="Cần xác nhận còn công tác" />}
                          {item.studentId && (
                            <StatusTag tone="muted" label={`SV #${item.studentId}`} />
                          )}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
            {showResults && !pending && !loadError && items.length === 0 && (
              <div className={styles.inlineSummaryRow}>
                <span className={styles.fieldHint}>
                  {grantRoleCode
                    ? 'Không có người dùng đủ điều kiện cho vai trò đã chọn.'
                    : 'Không tìm thấy người dùng phù hợp. Cần có danh tính CTSV đang hoạt động.'}
                </span>
                {onOpenIdentityDirectory && (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={onOpenIdentityDirectory}
                  >
                    Mở Quản lý người dùng
                  </button>
                )}
              </div>
            )}
            {showResults && pageInfo.totalPages > 1 && (
              <PaginationBar
                page={pageInfo}
                onPageChange={setPage}
                disabled={disabled || pending}
              />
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
