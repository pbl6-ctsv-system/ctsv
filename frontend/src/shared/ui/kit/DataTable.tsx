import { useId, type ReactNode } from 'react';
import { Icon } from '../Icon';
import { buildPageRange, type PageRangeItem } from './paginationRange';
import styles from './DataTable.module.css';

export { buildPageRange, type PageRangeItem };

export interface OffsetPageInfo {
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export function DataTable({
  ariaLabel,
  responsiveCards = true,
  busy = false,
  children,
}: {
  ariaLabel?: string;
  responsiveCards?: boolean;
  busy?: boolean;
  children: ReactNode;
}) {
  return (
    <div
      className={`${styles.tableWrap}${busy ? ` ${styles.tableWrapBusy}` : ''}`}
      aria-busy={busy || undefined}
    >
      <table
        aria-label={ariaLabel}
        className={`${styles.table}${responsiveCards ? ` ${styles.tableResponsive}` : ''}`}
      >
        {children}
      </table>
    </div>
  );
}

export function PaginationBar({
  page,
  disabled = false,
  pageSizeOptions,
  onPageSizeChange,
  onPageChange,
}: {
  page: OffsetPageInfo;
  disabled?: boolean;
  pageSizeOptions?: readonly number[];
  onPageSizeChange?: (nextSize: number) => void;
  onPageChange: (nextPage: number) => void;
}) {
  const sizeSelectId = useId();
  const totalPages = Math.max(1, page.totalPages);
  const current = Math.min(Math.max(0, page.number), totalPages - 1);
  const start = page.totalElements === 0 ? 0 : current * page.size + 1;
  const end = Math.min(page.totalElements, (current + 1) * page.size);
  const pageItems = buildPageRange(current, totalPages);
  const showSizePicker = Boolean(onPageSizeChange && pageSizeOptions && pageSizeOptions.length > 0);

  return (
    <div className={styles.paginationBar}>
      <div className={styles.paginationSummary}>
        Hiển thị <strong>{start}–{end}</strong> / <strong>{page.totalElements}</strong> bản ghi
      </div>

      <div className={styles.paginationControls}>
        {showSizePicker && (
          <div className={styles.paginationSize}>
            <label htmlFor={sizeSelectId}>Số dòng</label>
            <select
              id={sizeSelectId}
              className={styles.paginationSizeSelect}
              aria-label="Số dòng mỗi trang"
              value={String(page.size)}
              disabled={disabled}
              onChange={(e) => onPageSizeChange?.(Number(e.currentTarget.value))}
            >
              {pageSizeOptions!.map((opt) => (
                <option key={opt} value={String(opt)}>
                  {opt} / trang
                </option>
              ))}
            </select>
          </div>
        )}

        {showSizePicker && <span className={styles.paginationDivider} aria-hidden="true" />}

        <nav className={styles.paginationNav} aria-label="Phân trang">
          <button
            type="button"
            className={styles.pageStepBtn}
            aria-label="Trang trước"
            title="Trang trước"
            disabled={disabled || current <= 0}
            onClick={() => onPageChange(current - 1)}
          >
            <Icon name="chevron-left" size={15} />
          </button>

          <div className={styles.pageNumList}>
            {pageItems.map((item) => {
              if (typeof item !== 'number') {
                return (
                  <span key={item} className={styles.pageEllipsis} aria-hidden="true">
                    …
                  </span>
                );
              }
              const isCurrent = item === current;
              return (
                <button
                  key={item}
                  type="button"
                  className={`${styles.pageNumBtn}${isCurrent ? ` ${styles.pageNumBtnActive}` : ''}`}
                  aria-current={isCurrent ? 'page' : undefined}
                  aria-label={`Trang ${item + 1}`}
                  disabled={disabled || isCurrent}
                  onClick={() => onPageChange(item)}
                >
                  {item + 1}
                </button>
              );
            })}
          </div>

          <span className={styles.pageMobileCompact} aria-live="polite">
            {current + 1} / {totalPages}
          </span>

          <button
            type="button"
            className={styles.pageStepBtn}
            aria-label="Trang sau"
            title="Trang sau"
            disabled={disabled || current + 1 >= totalPages}
            onClick={() => onPageChange(current + 1)}
          >
            <Icon name="chevron" size={15} />
          </button>
        </nav>
      </div>
    </div>
  );
}
