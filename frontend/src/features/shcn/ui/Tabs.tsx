import { useId, useRef, useState } from 'react';
import type { ReactNode } from 'react';
export interface TabItem {
  id: string;
  label: string;
  content: ReactNode;
}

export function Tabs({
  label,
  items,
  value,
  onChange,
}: {
  label: string;
  items: TabItem[];
  value?: string;
  onChange?: (id: string) => void;
}) {
  const prefix = useId();
  const [internal, setInternal] = useState(items[0]?.id);
  const buttons = useRef<(HTMLButtonElement | null)[]>([]);
  const selected = value ?? internal;
  const select = (id: string) => {
    setInternal(id);
    onChange?.(id);
  };
  return (
    <div className="ds-tabs">
      <div className="ds-tablist" role="tablist" aria-label={label}>
        {items.map((item, index) => (
          <button
            key={item.id}
            type="button"
            role="tab"
            ref={el => {
              buttons.current[index] = el;
            }}
            id={`${prefix}-tab-${item.id}`}
            aria-controls={`${prefix}-panel-${item.id}`}
            aria-selected={selected === item.id}
            tabIndex={selected === item.id ? 0 : -1}
            onClick={() => select(item.id)}
            onKeyDown={event => {
              const next =
                event.key === 'ArrowRight'
                  ? (index + 1) % items.length
                  : event.key === 'ArrowLeft'
                    ? (index - 1 + items.length) % items.length
                    : event.key === 'Home'
                      ? 0
                      : event.key === 'End'
                        ? items.length - 1
                        : -1;
              if (next < 0) return;
              event.preventDefault();
              select(items[next].id);
              buttons.current[next]?.focus();
            }}
          >
            {item.label}
          </button>
        ))}
      </div>
      {items.map(item => (
        <div
          key={item.id}
          id={`${prefix}-panel-${item.id}`}
          role="tabpanel"
          aria-labelledby={`${prefix}-tab-${item.id}`}
          tabIndex={0}
          hidden={selected !== item.id}
        >
          {item.content}
        </div>
      ))}
    </div>
  );
}
