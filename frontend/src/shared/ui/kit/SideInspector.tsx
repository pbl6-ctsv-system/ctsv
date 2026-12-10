import { useEffect, useRef, useState, type ReactNode } from 'react';
import { errorMessage } from '../../api/error-message';
import { Icon } from '../Icon';
import baseStyles from './EditorialBase.module.css';
import stateStyles from './StatePanel.module.css';
import styles from './SideInspector.module.css';

const OVERLAY_MEDIA_QUERY = '(max-width: 1439px)';
const FOCUSABLE_SELECTOR =
  'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

function useIsOverlayViewport(): boolean {
  const [isOverlay, setIsOverlay] = useState<boolean>(() =>
    typeof window !== 'undefined' && typeof window.matchMedia === 'function'
      ? window.matchMedia(OVERLAY_MEDIA_QUERY).matches
      : false,
  );

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const mq = window.matchMedia(OVERLAY_MEDIA_QUERY);
    const onChange = () => setIsOverlay(mq.matches);
    onChange();
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  return isOverlay;
}

export function SplitWorkspace({
  inspector,
  inspectorOpen = false,
  wide = false,
  children,
}: {
  inspector?: ReactNode;
  inspectorOpen?: boolean;
  wide?: boolean;
  children: ReactNode;
}) {
  const isOverlay = useIsOverlayViewport();
  const mainScrollRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = mainScrollRef.current as (HTMLDivElement & { inert?: boolean }) | null;
    if (el) {
      el.inert = Boolean(inspectorOpen && isOverlay);
    }
  }, [inspectorOpen, isOverlay]);

  return (
    <div className={styles.splitRoot}>
      <div ref={mainScrollRef} className={styles.splitMainScroll}>
        <div
          className={`${styles.splitMainInner}${wide ? ` ${styles.splitMainInnerWide}` : ''}${
            inspectorOpen ? ` ${styles.splitMainInnerPushed}` : ''
          }`}
        >
          {children}
        </div>
      </div>
      {inspectorOpen ? inspector : null}
    </div>
  );
}

export function SideInspector({
  ariaLabel,
  focusKey,
  title,
  subtitle,
  statusBadge,
  loading = false,
  error,
  onRetry,
  onClose,
  footer,
  children,
}: {
  ariaLabel: string;
  focusKey?: string;
  title: string;
  subtitle?: string;
  statusBadge?: ReactNode;
  loading?: boolean;
  error?: unknown;
  onRetry?: () => void;
  onClose: () => void;
  footer?: ReactNode;
  children: ReactNode;
}) {
  const isOverlay = useIsOverlayViewport();
  const asideRef = useRef<HTMLElement>(null);
  const closeBtnRef = useRef<HTMLButtonElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  // Capture trigger element on open AND whenever switching rows (focusKey changes) from outside the inspector
  useEffect(() => {
    const active = document.activeElement;
    if (active instanceof HTMLElement && !asideRef.current?.contains(active)) {
      previousFocusRef.current = active;
    }
    if (isOverlay) {
      closeBtnRef.current?.focus();
    }
  }, [focusKey, isOverlay]);

  // Restore focus to the last active trigger when Inspector closes
  useEffect(() => {
    return () => {
      const prev = previousFocusRef.current;
      if (prev && prev.isConnected && !('disabled' in prev && (prev as HTMLButtonElement).disabled)) {
        prev.focus();
      }
    };
  }, []);

  // Esc closes Inspector (yielding to any open <dialog>) + Tab trap while in Overlay Drawer mode
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (document.querySelector('dialog[open]')) {
        return;
      }
      if (event.key === 'Escape') {
        event.stopPropagation();
        onClose();
        return;
      }
      if (event.key === 'Tab' && isOverlay && asideRef.current) {
        const focusables = Array.from(
          asideRef.current.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR),
        ).filter((el) => el.offsetParent !== null);
        if (focusables.length === 0) {
          event.preventDefault();
          return;
        }
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (event.shiftKey) {
          if (document.activeElement === first || !asideRef.current.contains(document.activeElement)) {
            event.preventDefault();
            last.focus();
          }
        } else if (document.activeElement === last || !asideRef.current.contains(document.activeElement)) {
          event.preventDefault();
          first.focus();
        }
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
  }, [onClose, isOverlay]);

  return (
    <>
      <div
        className={styles.inspectorBackdrop}
        aria-hidden="true"
        onClick={onClose}
      />
      <aside
        ref={asideRef}
        className={styles.inspector}
        role={isOverlay ? 'dialog' : undefined}
        aria-modal={isOverlay ? true : undefined}
        aria-label={ariaLabel}
      >
        <div className={styles.inspectorHeader}>
          <div className={styles.inspectorHeadMeta}>
            <h2 className={styles.inspectorTitle}>{title}</h2>
            {subtitle && (
              <div className={styles.inspectorSubtitle} translate="no">
                {subtitle}
              </div>
            )}
          </div>
          <div className={styles.inspectorHeadRight}>
            {statusBadge}
            <button
              ref={closeBtnRef}
              type="button"
              className={baseStyles.iconCloseBtn}
              aria-label="Đóng ngăn chi tiết"
              title="Đóng ngăn chi tiết (Esc)"
              onClick={onClose}
            >
              <Icon name="close" size={16} />
            </button>
          </div>
        </div>

        <div className={styles.inspectorBody}>
          {loading ? (
            <div className={stateStyles.skeletonList} role="status" aria-busy="true" aria-label="Đang tải chi tiết">
              <div className={stateStyles.skeletonLine} />
              <div className={stateStyles.skeletonLine} />
              <div className={stateStyles.skeletonLine} />
              <div className={stateStyles.skeletonRow} />
            </div>
          ) : error != null ? (
            <div className={stateStyles.statePanel} role="alert">
              <h3 className={stateStyles.statePanelTitle}>Không thể tải chi tiết</h3>
              <p className={stateStyles.statePanelMessage}>{errorMessage(error)}</p>
              {onRetry && (
                <div className={stateStyles.statePanelActions}>
                  <button
                    type="button"
                    className={`${baseStyles.btn} ${baseStyles.btnSecondary} ${baseStyles.btnCompact}`}
                    onClick={onRetry}
                  >
                    Thử lại
                  </button>
                </div>
              )}
            </div>
          ) : (
            children
          )}
        </div>

        {!loading && error == null && footer && (
          <div className={styles.inspectorFooter}>{footer}</div>
        )}
      </aside>
    </>
  );
}
