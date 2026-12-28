import { useEffect, useId, useRef, useState } from 'react';
import type { ProcessingUnit } from '../../types/recommendations';
import { unitGroups } from '../../model/recommendations.mjs';
import { Input, Icon } from '../../ui';
import { UnitPopover } from './UnitPopover';
import styles from '../../pages/Recommendations.module.css';

export function ProcessingUnitFilter({
  units,
  value,
  onChange,
  disabled = false,
}: {
  units: ProcessingUnit[];
  value: string;
  onChange: (code: string) => void;
  disabled?: boolean;
}) {
  const [open, setOpen] = useState(false),
    [query, setQuery] = useState('');
  const anchor = useRef<HTMLButtonElement>(null),
    id = useId();
  useEffect(() => {
    if (disabled) setOpen(false);
  }, [disabled]);
  const groups: { id: string; label: string; items: ProcessingUnit[] }[] = unitGroups(units, query),
    choose = (code: string) => {
      onChange(code);
      setOpen(false);
      anchor.current?.focus();
    };
  return (
    <div className={styles.unitFilter}>
      <label id={id + '-label'} htmlFor={id}>
        Đơn vị xử lý
      </label>
      <button
        id={id}
        ref={anchor}
        type="button"
        className={`ds-input ${styles.unitFilterTrigger}`}
        aria-labelledby={id + '-label'}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={open ? id + '-panel' : undefined}
        disabled={disabled}
        onClick={() => {
          setQuery('');
          setOpen(v => !v);
        }}
      >
        <span>{units.find(u => u.ma === value)?.ten ?? (value || 'Tất cả đơn vị')}</span>
        <Icon name="chevron-right" />
      </button>
      {open && (
        <UnitPopover
          id={id + '-panel'}
          label="Lọc theo đơn vị xử lý"
          anchor={anchor}
          onClose={() => setOpen(false)}
        >
          <div
            className={styles.filterOptions}
            onKeyDown={event => {
              const options = [
                ...event.currentTarget.querySelectorAll<HTMLButtonElement>('[data-unit-option]'),
              ];
              const index = options.indexOf(document.activeElement as HTMLButtonElement);
              if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                event.preventDefault();
                options[
                  (index + (event.key === 'ArrowDown' ? 1 : -1) + options.length) % options.length
                ]?.focus();
              } else if (index >= 0 && (event.key === 'Home' || event.key === 'End')) {
                event.preventDefault();
                (event.key === 'Home' ? options[0] : options.at(-1))?.focus();
              } else if (event.key === 'Enter' && event.target instanceof HTMLInputElement) {
                event.preventDefault();
                options[0]?.click();
              }
            }}
          >
            <Input
              label="Tìm đơn vị xử lý"
              value={query}
              placeholder="Tên hoặc mã đơn vị"
              onChange={event => setQuery(event.target.value)}
            />
            <div className={styles.unitOptions} role="listbox" aria-label="Đơn vị để lọc">
              {!query && (
                <button
                  type="button"
                  data-unit-option
                  role="option"
                  aria-selected={!value}
                  tabIndex={!value ? 0 : -1}
                  className={styles.filterOption}
                  onClick={() => choose('')}
                >
                  Tất cả đơn vị
                </button>
              )}
              {groups.map(group => (
                <section key={group.id} role="group" aria-label={group.label}>
                  <h4>{group.label}</h4>
                  {group.items.map(unit => (
                    <button
                      key={unit.ma}
                      type="button"
                      data-unit-option
                      role="option"
                      aria-selected={value === unit.ma}
                      tabIndex={value === unit.ma ? 0 : -1}
                      className={styles.filterOption}
                      onClick={() => choose(unit.ma)}
                    >
                      {unit.ten}
                    </button>
                  ))}
                </section>
              ))}
              {groups.every(g => !g.items.length) && <p>Không tìm thấy đơn vị phù hợp.</p>}
            </div>
          </div>
        </UnitPopover>
      )}
    </div>
  );
}
