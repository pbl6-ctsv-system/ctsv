import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Icon } from '../Icon';
import baseStyles from './EditorialBase.module.css';
import styles from './FilterBar.module.css';

export interface EditorialTabItem<T extends string = string> {
  readonly id: T;
  readonly label: string;
  readonly count?: number | null;
  readonly disabled?: boolean;
  readonly title?: string;
}

export interface SegmentedOption<T extends string = string> {
  readonly value: T;
  readonly label: string;
}

export function EditorialTabs<T extends string>({
  baseId,
  ariaLabel,
  tabs,
  activeTab,
  onSelect,
  scrollable = false,
  indicator,
}: {
  baseId: string;
  ariaLabel: string;
  tabs: readonly EditorialTabItem<T>[];
  activeTab: T;
  onSelect: (tabId: T) => void;
  scrollable?: boolean;
  indicator?: ReactNode;
}) {
  const tabRefs = useRef<Partial<Record<T, HTMLButtonElement | null>>>({});

  useEffect(() => {
    tabRefs.current[activeTab]?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }, [activeTab]);

  function findEnabledIndex(start: number, step: 1 | -1): number | null {
    for (let offset = 0; offset < tabs.length; offset++) {
      const candidate = (start + step * offset + tabs.length) % tabs.length;
      if (!tabs[candidate].disabled) {
        return candidate;
      }
    }
    return null;
  }

  function handleKeyDown(event: React.KeyboardEvent<HTMLButtonElement>, index: number) {
    let nextIndex: number | null = null;
    if (event.key === 'ArrowRight') {
      nextIndex = findEnabledIndex(index + 1, 1);
    } else if (event.key === 'ArrowLeft') {
      nextIndex = findEnabledIndex(index - 1, -1);
    } else if (event.key === 'Home') {
      nextIndex = findEnabledIndex(0, 1);
    } else if (event.key === 'End') {
      nextIndex = findEnabledIndex(tabs.length - 1, -1);
    }
    if (nextIndex !== null && nextIndex !== index) {
      event.preventDefault();
      const target = tabs[nextIndex].id;
      onSelect(target);
      tabRefs.current[target]?.focus();
    }
  }

  return (
    <div className={`${styles.tabList}${scrollable?` ${styles.tabListScrollable}`:''}`} role="tablist" aria-label={ariaLabel}>
      {indicator}
      {tabs.map((tab, index) => {
        const isSelected = activeTab === tab.id;
        return (
          <button
            key={tab.id}
            ref={(el) => {
              tabRefs.current[tab.id] = el;
            }}
            id={`${baseId}-tab-${tab.id}`}
            type="button"
            role="tab"
            aria-selected={isSelected}
            aria-controls={isSelected ? `${baseId}-panel-${tab.id}` : undefined}
            tabIndex={isSelected ? 0 : -1}
            disabled={tab.disabled}
            title={tab.title}
            className={`${styles.tabBtn}${isSelected ? ` ${styles.tabBtnActive}` : ''}`}
            onClick={() => {
              if (!tab.disabled) {
                onSelect(tab.id);
              }
            }}
            onKeyDown={(e) => handleKeyDown(e, index)}
          >
            <span>{tab.label}</span>
            {tab.disabled && <Icon name="lock" size={13} />}
            {tab.count != null && <span className={styles.tabCount}>{tab.count}</span>}
          </button>
        );
      })}
    </div>
  );
}

export function SearchBox({
  id,
  label,
  value,
  placeholder,
  maxLength,
  disabled = false,
  ariaInvalid,
  ariaDescribedBy,
  spellCheck,
  autoComplete,
  className,
  onFocus,
  onChange,
}: {
  id?: string;
  label: string;
  value: string;
  placeholder: string;
  maxLength?: number;
  disabled?: boolean;
  ariaInvalid?: boolean;
  ariaDescribedBy?: string;
  spellCheck?: boolean;
  autoComplete?: string;
  className?: string;
  onFocus?: () => void;
  onChange: (nextValue: string) => void;
}) {
  const fallbackId = useId();
  const inputId = id ?? fallbackId;

  return (
    <div className={`${styles.searchBox}${className ? ` ${className}` : ''}`}>
      <label htmlFor={inputId} className={baseStyles.srOnly}>
        {label}
      </label>
      <span className={styles.searchIcon} aria-hidden="true">
        <Icon name="search" size={15} />
      </span>
      <input
        id={inputId}
        type="search"
        className={styles.searchBoxInput}
        value={value}
        placeholder={placeholder}
        maxLength={maxLength}
        disabled={disabled}
        aria-invalid={ariaInvalid}
        aria-describedby={ariaDescribedBy}
        spellCheck={spellCheck}
        autoComplete={autoComplete}
        onFocus={onFocus}
        onChange={(e) => onChange(e.currentTarget.value)}
      />
      {value.length > 0 && !disabled && (
        <button
          type="button"
          className={styles.searchClearBtn}
          aria-label={`Xóa ${label.toLowerCase()}`}
          onClick={() => onChange('')}
        >
          <Icon name="close" size={13} />
        </button>
      )}
    </div>
  );
}

export function SegmentedControl<T extends string>({
  ariaLabel,
  options,
  value,
  onChange,
}: {
  ariaLabel: string;
  options: readonly SegmentedOption<T>[];
  value: T | null;
  onChange: (nextValue: T) => void;
}) {
  return (
    <div className={styles.segmented} role="group" aria-label={ariaLabel}>
      {options.map((opt) => {
        const isActive = value === opt.value;
        return (
          <button
            key={opt.value || '__all__'}
            type="button"
            className={`${styles.segmentedBtn}${isActive ? ` ${styles.segmentedBtnActive}` : ''}`}
            aria-pressed={isActive}
            onClick={() => onChange(opt.value)}
          >
            {opt.label}
          </button>
        );
      })}
    </div>
  );
}

export function FilterBar({
  children,
  end,
}: {
  children: ReactNode;
  end?: ReactNode;
}) {
  return (
    <div className={styles.filterRow}>
      <div className={styles.filterControls}>{children}</div>
      {end && <div className={styles.filterEnd}>{end}</div>}
    </div>
  );
}
