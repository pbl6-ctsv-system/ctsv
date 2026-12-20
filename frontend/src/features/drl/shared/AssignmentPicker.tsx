import { useCallback, useEffect, useId, useRef, useState, type FocusEvent, type KeyboardEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { Icon } from '../../../shared/ui/Icon';
import { StatusTag, kitStyles as kit } from '../../../shared/ui/kit';
import type { AdvisorScope, AssignmentRole, OptionPage, RosterOption } from '../api/roster';
import { useDebouncedPageSearch } from './drlUi';
import { normalizeNetworkError, useDrlRead } from './useDrlRead';
import formStyles from './DrlForm.module.css';
import drl from './DrlChrome.module.css';
import styles from './AssignmentPicker.module.css';

export interface AssignmentPickerLoadParams {
  keyword?: string;
  advisorScope?: AdvisorScope;
  page: number;
  size: number;
}

export interface AssignmentPickerProps {
  role: AssignmentRole;
  label: string;
  fieldName: string;
  required: boolean;
  locked: boolean;
  value?: RosterOption;
  error?: string;
  advisorScope?: AdvisorScope;
  onAdvisorScopeChange?: (scope: AdvisorScope) => void;
  loadOptions: (params: AssignmentPickerLoadParams, signal: AbortSignal) => Promise<OptionPage>;
  loadKey?: string;
  formatError?: (error: unknown) => string;
  allowClear?: boolean;
  onSelect: (option: RosterOption | undefined) => void;
}

function defaultFormatError(error: unknown): string {
  if (error instanceof ApiError) {
    return errorMessage(error);
  }
  return normalizeNetworkError(error, 'Không thể tải danh sách lựa chọn. Vui lòng thử lại.').message;
}

export function AssignmentOptionsPager({
  page,
  onPage,
}: { page: OptionPage['page']; onPage: (index: number) => void }) {
  if (page.totalPages <= 1) return null;
  return (
    <div className={styles.pickerMeta}>
      <button type="button" className={kit.iconCloseBtn} disabled={page.number === 0}
        aria-label="Trang trước" onClick={() => onPage(page.number - 1)}>
        <Icon name="chevron-left" size={15} />
      </button>
      <span role="status">Trang {page.number + 1}/{page.totalPages} · {page.totalElements.toLocaleString('vi-VN')} kết quả</span>
      <button type="button" className={kit.iconCloseBtn} disabled={page.number + 1 >= page.totalPages}
        aria-label="Trang tiếp" onClick={() => onPage(page.number + 1)}>
        <Icon name="chevron" size={15} />
      </button>
    </div>
  );
}

function OptionContent({ option }: { option: RosterOption }) {
  const name = option.name?.trim();
  const code = option.code?.trim();
  return (
    <span>
      {name || (!code && 'Chưa có tên')}
      {code && <span className={`${kit.mono} ${kit.tabular}`} translate="no">{name ? ` (${code})` : code}</span>}
      {option.description && <span className={styles.pickerDescription}>{option.description}</span>}
    </span>
  );
}

export function AssignmentPicker({
  role,
  label,
  fieldName,
  required,
  locked,
  value,
  error,
  advisorScope,
  onAdvisorScopeChange,
  loadOptions,
  loadKey,
  formatError,
  allowClear = false,
  onSelect,
}: AssignmentPickerProps) {
  const uid = useId();
  const inputId = `${uid}-input`;
  const listboxId = `${uid}-listbox`;
  const errorId = `${uid}-err`;
  const containerRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const changeBtnRef = useRef<HTMLButtonElement>(null);
  const listboxRef = useRef<HTMLDivElement>(null);
  const restoreFocusRef = useRef<'input' | 'change' | null>(null);
  const pointerInsideRef = useRef(false);
  const loadOptionsRef = useRef(loadOptions);
  loadOptionsRef.current = loadOptions;

  const [open, setOpen] = useState(false);
  const { keyword: query, setKeyword: setQuery, debouncedKeyword: debouncedQuery, page, setPage } = useDebouncedPageSearch();
  const effectiveLoadKey = loadKey ?? fieldName;

  const loadChoices = useCallback(
    (signal: AbortSignal) => loadOptionsRef.current(
      {
        advisorScope: role === 'ADVISOR' ? advisorScope : undefined,
        keyword: debouncedQuery || undefined,
        page,
        size: 20,
      },
      signal,
    ),
    [role, advisorScope, debouncedQuery, effectiveLoadKey, page],
  );

  const searching = query.trim() !== debouncedQuery;
  const choices = useDrlRead(loadChoices, open && !locked && !value && !searching);
  const options = choices.data?.items ?? [];
  const fetchError = choices.error ? (formatError ?? defaultFormatError)(choices.error) : undefined;

  useEffect(() => {
    if (restoreFocusRef.current === 'change' && value) {
      restoreFocusRef.current = null;
      changeBtnRef.current?.focus();
    } else if (restoreFocusRef.current === 'input' && !value) {
      restoreFocusRef.current = null;
      inputRef.current?.focus();
    }
  }, [value]);

  useEffect(() => {
    if (!open) {
      pointerInsideRef.current = false;
      return;
    }
    function handlePointerDown(event: MouseEvent) {
      if (containerRef.current && !containerRef.current.contains(event.target as Node)) {
        pointerInsideRef.current = false;
        setOpen(false);
      }
    }
    function handlePointerUp() {
      pointerInsideRef.current = false;
    }
    document.addEventListener('mousedown', handlePointerDown);
    window.addEventListener('mouseup', handlePointerUp);
    window.addEventListener('pointerup', handlePointerUp);
    return () => {
      pointerInsideRef.current = false;
      document.removeEventListener('mousedown', handlePointerDown);
      window.removeEventListener('mouseup', handlePointerUp);
      window.removeEventListener('pointerup', handlePointerUp);
    };
  }, [open]);

  function handleContainerBlur(event: FocusEvent<HTMLDivElement>) {
    if (pointerInsideRef.current) {
      return;
    }
    const nextTarget = event.relatedTarget as Node | null;
    if (nextTarget && containerRef.current?.contains(nextTarget)) {
      return;
    }
    setOpen(false);
  }

  function handleInputKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Escape' && open) {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
      return;
    }
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      if (!open) {
        setOpen(true);
      } else {
        const first = listboxRef.current?.querySelector<HTMLButtonElement>('[role="option"]');
        first?.focus();
      }
    }
  }

  function handleOptionKeyDown(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
      inputRef.current?.focus();
      return;
    }
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      const buttons = listboxRef.current?.querySelectorAll<HTMLButtonElement>('[role="option"]');
      if (!buttons || buttons.length === 0) {
        return;
      }
      const nextIndex = event.key === 'ArrowDown'
        ? Math.min(index + 1, buttons.length - 1)
        : Math.max(index - 1, 0);
      buttons[nextIndex]?.focus();
    }
  }

  const placeholder = role === 'LEADER'
    ? 'Tìm MSSV hoặc họ tên lớp trưởng…'
    : role === 'ADVISOR'
      ? 'Tìm mã CB hoặc họ tên GVCN…'
      : 'Tìm Trưởng / Phó Trưởng Khoa…';

  return (
    <div
      ref={containerRef}
      className={formStyles.field}
      onPointerDownCapture={() => {
        pointerInsideRef.current = true;
      }}
      onMouseDownCapture={() => {
        pointerInsideRef.current = true;
      }}
      onBlur={handleContainerBlur}
    >
      <div className={`${styles.fieldTop} ${drl.segmentedFilters}`}>
        {value ? (
          <span className={formStyles.fieldLabel}>
            {label}
            {required && <span className={formStyles.requiredMark} aria-hidden="true"> *</span>}
          </span>
        ) : (
          <label htmlFor={inputId} className={formStyles.fieldLabel}>
            {label}
            {required && <span className={formStyles.requiredMark} aria-hidden="true"> *</span>}
          </label>
        )}
        {role === 'ADVISOR' && advisorScope && onAdvisorScopeChange && (
          <div className={styles.scopeToggle} role="group" aria-label="Phạm vi tìm kiếm GVCN">
            <button
              type="button"
              disabled={locked}
              className={styles.scopeToggleBtn}
              aria-pressed={advisorScope === 'MANAGING_FACULTY'}
              onClick={() => {
                setPage(0);
                onAdvisorScopeChange('MANAGING_FACULTY');
                if (!value) {
                  setOpen(true);
                }
              }}
            >
              Khoa quản lý
            </button>
            <button
              type="button"
              disabled={locked}
              className={styles.scopeToggleBtn}
              aria-pressed={advisorScope === 'ALL_FACULTIES'}
              onClick={() => {
                setPage(0);
                onAdvisorScopeChange('ALL_FACULTIES');
                if (!value) {
                  setOpen(true);
                }
              }}
            >
              Tất cả Khoa
            </button>
          </div>
        )}
      </div>

      <div className={styles.pickerBox}>
        {value ? (
          <div className={`${styles.pickerSelected}${error ? ` ${styles.pickerSelectedInvalid}` : ''}`}>
            <span className={styles.pickerSelectedText}>
              <OptionContent option={value} />
              {value.sourceAssigned && (
                <StatusTag tone="info" label="Theo phân công Đào tạo" />
              )}
            </span>
            <div className={styles.pickerSelectedActions}>
              <button
                ref={changeBtnRef}
                name={fieldName}
                type="button"
                className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
                disabled={locked}
                aria-label={`Đổi ${label}`}
                aria-invalid={Boolean(error) || undefined}
                aria-describedby={error ? errorId : undefined}
                onClick={() => {
                  restoreFocusRef.current = 'input';
                  onSelect(undefined);
                  setPage(0);
                  setQuery('');
                  setOpen(true);
                }}
              >
                Đổi
              </button>
              {allowClear && (
                <button
                  type="button"
                  className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
                  disabled={locked}
                  aria-label={`Bỏ chọn ${label}`}
                  onClick={() => {
                    restoreFocusRef.current = 'input';
                    onSelect(undefined);
                    setPage(0);
                    setQuery('');
                    setOpen(false);
                  }}
                >
                  Bỏ chọn
                </button>
              )}
            </div>
          </div>
        ) : (
          <>
            <div className={styles.pickerInputRow}>
              <input
                ref={inputRef}
                id={inputId}
                name={fieldName}
                type="search"
                role="combobox"
                aria-autocomplete="list"
                aria-expanded={open && !locked}
                aria-controls={open && !locked && options.length > 0 ? listboxId : undefined}
                maxLength={200}
                spellCheck={false}
                autoComplete="off"
                placeholder={placeholder}
                value={query}
                disabled={locked}
                className={`${styles.pickerInput}${error ? ` ${formStyles.fieldInvalid}` : ''}`}
                aria-invalid={Boolean(error) || undefined}
                aria-describedby={error ? errorId : undefined}
                onClick={() => setOpen(true)}
                onKeyDown={handleInputKeyDown}
                onChange={e => {
                  setQuery(e.currentTarget.value);
                  setOpen(true);
                }}
              />
              <button
                type="button"
                className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
                disabled={locked}
                aria-expanded={open && !locked}
                aria-label={`${open ? 'Ẩn' : 'Chọn'} ${label}`}
                onClick={() => {
                  setOpen(prev => {
                    const next = !prev;
                    if (next) {
                      inputRef.current?.focus();
                    }
                    return next;
                  });
                }}
              >
                {open ? 'Ẩn' : 'Chọn'}
              </button>
            </div>

            {open && !locked && (
              <>
                {choices.loading || searching ? (
                  <div className={styles.pickerStatus} role="status">Đang tải danh sách…</div>
                ) : fetchError ? (
                  <div className={styles.pickerErrorRow} role="alert">
                    <span>{fetchError}</span>
                    <button
                      type="button"
                      className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
                      onClick={choices.retry}
                    >
                      Thử lại
                    </button>
                  </div>
                ) : options.length === 0 ? (
                  <div className={styles.pickerStatus} role="status">Không tìm thấy người phù hợp.</div>
                ) : (
                  <>
                    <div
                      ref={listboxRef}
                      id={listboxId}
                      className={styles.pickerDropdown}
                      role="listbox"
                      aria-label={`Danh sách ${label}`}
                    >
                      {options.map((option, index) => (
                        <button
                          key={option.id}
                          type="button"
                          role="option"
                          aria-selected={false}
                          className={styles.pickerOption}
                          onKeyDown={e => handleOptionKeyDown(e, index)}
                          onClick={() => {
                            restoreFocusRef.current = 'change';
                            onSelect(option);
                            setOpen(false);
                            setQuery('');
                          }}
                        >
                          <OptionContent option={option} />
                          {option.sourceAssigned && (
                            <StatusTag tone="info" label="Theo phân công Đào tạo" />
                          )}
                        </button>
                      ))}
                    </div>
                    {choices.data && (
                      <AssignmentOptionsPager page={choices.data.page} onPage={next => {
                        inputRef.current?.focus({ preventScroll: true });
                        setPage(next);
                      }} />
                    )}
                  </>
                )}
              </>
            )}
          </>
        )}
      </div>

      {error && (
        <p id={errorId} className={formStyles.fieldError}>{error}</p>
      )}
    </div>
  );
}
