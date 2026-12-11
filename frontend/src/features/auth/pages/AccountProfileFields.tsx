import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles } from '../../../shared/ui/kit';
import styles from './AuthAdminPage.module.css';

export interface VerifiedProfileLink {
  sourceSystem: string;
  profileType: string;
  sourceId: string;
}

interface SourceProfileItem {
  sourceSystem: string;
  profileType: string;
  sourceId: string;
  name?: string;
  code?: string;
}

const linkKey = (link: { sourceSystem: string; profileType: string; sourceId: string }) =>
  JSON.stringify([link.sourceSystem, link.profileType, link.sourceId]);

function formatSourceOption(item: SourceProfileItem): string {
  return [item.name, item.code, item.sourceSystem].filter(Boolean).join(' · ') || item.sourceId;
}

function SourceProfilePicker({
  client,
  profileType,
  label,
  value,
  disabled,
  onSelect,
}: {
  client: AuthClient;
  profileType: string;
  label: string;
  value: string;
  disabled: boolean;
  onSelect: (item: SourceProfileItem | null) => void;
}) {
  const selectId = useId();
  const searchId = useId();
  const [query, setQuery] = useState('');
  const [items, setItems] = useState<SourceProfileItem[]>([]);
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const abortRef = useRef<AbortController | null>(null);
  const cacheRef = useRef<Map<string, SourceProfileItem>>(new Map());

  const load = useCallback(
    async (q: string, p: number) => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      setBusy(true);
      setError('');
      try {
        const params = new URLSearchParams({
          profileType,
          q,
          page: String(p),
          size: '20',
        });
        const response = await client.request('/api/ctsv/nen-tang/ho-so-nguon?' + params.toString(), {
          signal: controller.signal,
        });
        const data = await response.json();
        if (controller.signal.aborted) {
          return;
        }
        const rows: SourceProfileItem[] = Array.isArray(data) ? data : data?.items;
        if (!Array.isArray(rows)) {
          throw new Error('Danh mục hồ sơ nguồn chưa trả về dữ liệu hợp lệ.');
        }
        setItems(rows);
        rows.forEach((item) => cacheRef.current.set(linkKey(item), item));
        setTotal(Array.isArray(data) ? data.length : (data?.totalElements ?? rows.length));
        setPage(p);
      } catch (err) {
        if (!controller.signal.aborted) {
          setItems([]);
          setError(errorMessage(err));
        }
      } finally {
        if (!controller.signal.aborted) {
          setBusy(false);
        }
      }
    },
    [client, profileType],
  );

  useEffect(() => {
    cacheRef.current.clear();
    setItems([]);
    setQuery('');
    void load('', 0);
    return () => {
      abortRef.current?.abort();
    };
  }, [load]);

  const selected = cacheRef.current.get(value);

  return (
    <div className={styles.field} aria-busy={busy}>
      <label htmlFor={selectId}>{label}</label>
      <select
        id={selectId}
        required
        disabled={disabled || busy}
        value={value}
        onChange={(e) => onSelect(cacheRef.current.get(e.currentTarget.value) ?? null)}
      >
        <option value="">{busy ? 'Đang tải danh bạ…' : `Chọn ${label.toLowerCase()}`}</option>
        {value && !items.some((item) => linkKey(item) === value) && (
          <option value={value}>
            {selected
              ? formatSourceOption(selected)
              : 'Hồ sơ đã lưu · đối chiếu danh bạ trước khi thay đổi'}
          </option>
        )}
        {items.map((item) => (
          <option key={linkKey(item)} value={linkKey(item)}>
            {formatSourceOption(item)}
          </option>
        ))}
      </select>

      {!disabled && (
        <details>
          <summary className={styles.fieldHint}>
            Tìm trong danh bạ nguồn{total > 20 ? ` · ${total} mục` : ''}
          </summary>
          <div className={styles.sourceSearchRow}>
            <label htmlFor={searchId} className={kitStyles.srOnly}>
              Tìm {label.toLowerCase()}
            </label>
            <input
              id={searchId}
              type="search"
              className={styles.sourceSearchInput}
              maxLength={128}
              value={query}
              placeholder="Nhập tên hoặc mã…"
              onChange={(e) => setQuery(e.currentTarget.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  void load(query, 0);
                }
              }}
            />
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              disabled={busy}
              onClick={() => void load(query, 0)}
            >
              Tìm
            </button>
          </div>
          <div className={styles.sourcePaging}>
            <span>
              {total} kết quả · trang {page + 1}
            </span>
            <div className={styles.sourcePagingBtns}>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                disabled={busy || page === 0}
                aria-label={`Trang trước ${label.toLowerCase()}`}
                onClick={() => void load(query, page - 1)}
              >
                ‹
              </button>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                disabled={busy || (page + 1) * 20 >= total}
                aria-label={`Trang sau ${label.toLowerCase()}`}
                onClick={() => void load(query, page + 1)}
              >
                ›
              </button>
            </div>
          </div>
        </details>
      )}

      {error && (
        <span role="alert" className={styles.fieldError}>
          {error}
        </span>
      )}
      {!busy && !error && items.length === 0 && (
        <span className={styles.fieldHint}>Không tìm thấy hồ sơ nguồn phù hợp.</span>
      )}
    </div>
  );
}

export function AccountProfileFields({
  client,
  value,
  disabled = false,
  verified = false,
  verifiedError,
  onVerifiedChange,
  onChange,
}: {
  client: AuthClient;
  value: VerifiedProfileLink[];
  disabled?: boolean;
  verified?: boolean;
  verifiedError?: string;
  onVerifiedChange?: (checked: boolean) => void;
  onChange: (next: VerifiedProfileLink[]) => void;
}) {
  const idPrefix = useId();
  const nextRowKeyRef = useRef(value.length + 1);
  const [rowKeys, setRowKeys] = useState<string[]>(() =>
    value.map((_, i) => `link-init-${i + 1}`),
  );

  // Keep rowKeys synchronized if parent replaces value externally
  useEffect(() => {
    setRowKeys((prev) => {
      if (prev.length === value.length) {
        return prev;
      }
      if (prev.length > value.length) {
        return prev.slice(0, value.length);
      }
      const added: string[] = [];
      for (let i = prev.length; i < value.length; i += 1) {
        added.push(`link-${nextRowKeyRef.current++}`);
      }
      return [...prev, ...added];
    });
  }, [value.length]);

  function change(index: number, next: VerifiedProfileLink) {
    onChange(value.map((row, i) => (i === index ? next : row)));
  }

  function addRow() {
    setRowKeys((prev) => [...prev, `link-${nextRowKeyRef.current++}`]);
    onChange([...value, { sourceSystem: '', profileType: 'student', sourceId: '' }]);
  }

  function removeRow(index: number) {
    setRowKeys((prev) => prev.filter((_, i) => i !== index));
    onChange(value.filter((_, i) => i !== index));
  }

  return (
    <div className={styles.formSection}>
      <div className={styles.formSectionHead}>
        <h3 className={styles.formSectionTitle}>Hồ sơ nguồn đã xác minh</h3>
        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
          disabled={disabled}
          onClick={addRow}
        >
          <Icon name="plus" size={14} /> Thêm liên kết hồ sơ
        </button>
      </div>
      <span className={styles.fieldHint}>
        Tùy chọn. Chọn đúng người từ danh bạ nguồn, không dùng email hoặc MSSV thay định danh nguồn.
      </span>

      {value.length > 0 && (
        <div className={styles.linkList}>
          {value.map((row, index) => {
            const stableKey = rowKeys[index] ?? `fallback-${index}`;
            const typeSelectId = `${idPrefix}-profile-type-${stableKey}`;
            return (
              <div key={stableKey} className={styles.linkItem}>
                <div className={styles.linkItemHead}>
                  <span className={styles.linkItemTitle}>Liên kết {index + 1}</span>
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    disabled={disabled}
                    onClick={() => removeRow(index)}
                  >
                    Bỏ liên kết {index + 1}
                  </button>
                </div>
                <div className={styles.linkRowGrid}>
                  <div className={styles.field}>
                    <label htmlFor={typeSelectId}>Loại hồ sơ liên kết {index + 1}</label>
                    <select
                      id={typeSelectId}
                      value={row.profileType}
                      disabled={disabled}
                      onChange={(e) =>
                        change(index, {
                          sourceSystem: '',
                          profileType: e.currentTarget.value,
                          sourceId: '',
                        })
                      }
                    >
                      <option value="student">Sinh viên</option>
                      <option value="staff">Cán bộ</option>
                    </select>
                  </div>

                  <SourceProfilePicker
                    client={client}
                    profileType={row.profileType}
                    label={`Người liên kết ${index + 1}`}
                    value={row.sourceId ? linkKey(row) : ''}
                    disabled={disabled}
                    onSelect={(item) =>
                      change(
                        index,
                        item
                          ? {
                              sourceSystem: item.sourceSystem,
                              profileType: item.profileType,
                              sourceId: item.sourceId,
                            }
                          : { sourceSystem: '', profileType: row.profileType, sourceId: '' },
                      )
                    }
                  />
                </div>
              </div>
            );
          })}

          <label className={styles.inlineCheck}>
            <input
              key={JSON.stringify(value)}
              type="checkbox"
              checked={verified}
              disabled={disabled}
              onChange={(e) => onVerifiedChange?.(e.currentTarget.checked)}
            />
            Tôi đã đối chiếu đúng người và hồ sơ nguồn trước khi gắn liên kết.
          </label>
          {verifiedError && (
            <span role="alert" className={styles.fieldError}>
              {verifiedError}
            </span>
          )}
        </div>
      )}
    </div>
  );
}
