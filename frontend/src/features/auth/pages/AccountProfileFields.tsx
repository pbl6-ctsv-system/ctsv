import { useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles } from '../../../shared/ui/kit';
import styles from './AuthAccountForms.module.css';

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
  return [item.name, item.code].filter(Boolean).join(' · ') || 'Hồ sơ chưa có tên';
}

function SourceProfilePicker({ client, profileType, label, value, disabled, onSelect, invalid, errorId }: {
  client: AuthClient;
  profileType: string;
  label: string;
  value: string;
  disabled: boolean;
  onSelect: (item: SourceProfileItem | null) => void;
  invalid: boolean;
  errorId: string;
}) {
  const selectId = useId();
  const searchId = useId();
  const [query, setQuery] = useState('');
  const [term, setTerm] = useState('');
  const [items, setItems] = useState<SourceProfileItem[]>([]);
  const [selected, setSelected] = useState<SourceProfileItem>();
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const typing = term !== query.trim();
  const busy = typing || loading;

  useEffect(() => {
    if (!typing) return;
    const timer = window.setTimeout(() => setTerm(query.trim()), 300);
    return () => window.clearTimeout(timer);
  }, [query, typing]);

  useEffect(() => {
    if (typing) return;
    const controller = new AbortController();
    const { signal } = controller;
    setLoading(true);
    setError('');
    const params = new URLSearchParams({ profileType, page: String(page), size: '20' });
    if (term) params.set('q', term);
    queueMicrotask(() => {
      if (signal.aborted) return;
      void apiJson<{ items: SourceProfileItem[]; totalElements: number } | SourceProfileItem[]>(client,
        '/api/ctsv/nen-tang/ho-so-nguon?' + params, { signal }).then(({ data }) => {
        if (signal.aborted) return;
        const rows = Array.isArray(data) ? data : data.items;
        if (!Array.isArray(rows) || rows.some((row) => row.profileType !== profileType || !row.sourceId || !row.sourceSystem)) {
          throw new Error('Không xác minh được danh sách hồ sơ nguồn.');
        }
        setItems(rows);
        setTotal(Array.isArray(data) ? rows.length : data.totalElements ?? rows.length);
      }).catch((failure: unknown) => {
        if (signal.aborted) return;
        setError(errorMessage(failure));
        setItems([]);
        setTotal(0);
      }).finally(() => {
        if (!signal.aborted) setLoading(false);
      });
    });
    return () => controller.abort();
  }, [client, profileType, term, typing, page, attempt]);

  return (
    <div className={styles.field} aria-busy={busy}>
      <label htmlFor={selectId}>{label}</label>
      <select id={selectId} required disabled={disabled || busy || !!error} value={value}
        aria-invalid={invalid} aria-describedby={invalid ? errorId : undefined}
        onChange={(event) => {
          const item = items.find((option) => linkKey(option) === event.currentTarget.value);
          setSelected(item);
          onSelect(item ?? null);
        }}>
        <option value="">{busy ? 'Đang tải danh bạ…' : 'Chọn ' + label.toLocaleLowerCase('vi-VN')}</option>
        {value && !items.some((item) => linkKey(item) === value) && (
          <option value={value}>{selected && linkKey(selected) === value ? formatSourceOption(selected)
            : 'Hồ sơ đã lưu · đối chiếu danh bạ trước khi thay đổi'}</option>
        )}
        {items.map((item) => (
          <option key={linkKey(item)} value={linkKey(item)} translate="no">{formatSourceOption(item)}</option>
        ))}
      </select>
      <details>
        <summary className={styles.searchSummary}>
          Tìm trong danh bạ nguồn{total > 20 ? ' · ' + total.toLocaleString('vi-VN') + ' mục' : ''}
        </summary>
        <label htmlFor={searchId} className={kitStyles.srOnly}>Tìm {label.toLocaleLowerCase('vi-VN')}</label>
        <input id={searchId} type="search" maxLength={128} value={query} disabled={disabled}
          autoComplete="off" placeholder="Nhập tên hoặc mã…"
          onChange={(event) => { setPage(0); setQuery(event.currentTarget.value); }}
          onKeyDown={(event) => {
            if (event.key === 'Enter') {
              event.preventDefault();
              setTerm(query.trim());
            }
          }} />
        {!busy && !error && (
          <div className={styles.sourcePaging}>
            <span>{total.toLocaleString('vi-VN')} kết quả · trang {(page + 1).toLocaleString('vi-VN')}</span>
            {total > 20 && (
              <div className={styles.sourcePagingBtns}>
                <button type="button" className={kitStyles.btn + ' ' + kitStyles.btnSecondary}
                  disabled={disabled || page === 0} aria-label={'Trang trước ' + label.toLocaleLowerCase('vi-VN')}
                  onClick={() => setPage(page - 1)}>‹</button>
                <button type="button" className={kitStyles.btn + ' ' + kitStyles.btnSecondary}
                  disabled={disabled || (page + 1) * 20 >= total} aria-label={'Trang sau ' + label.toLocaleLowerCase('vi-VN')}
                  onClick={() => setPage(page + 1)}>›</button>
              </div>
            )}
          </div>
        )}
      </details>
      {error && (
        <div role="alert" className={styles.fieldError}>
          {error}
          <button type="button" className={kitStyles.rowTriggerBtn} disabled={disabled || busy}
            onClick={() => setAttempt((value) => value + 1)}>Thử lại</button>
        </div>
      )}
      {!busy && !error && items.length === 0 && <span role="status" className={styles.fieldHint}>
        Không tìm thấy hồ sơ nguồn phù hợp.
      </span>}
    </div>
  );
}

export function AccountProfileFields({
  client,
  value,
  disabled = false,
  verified = false,
  verifiedError,
  profileError,
  onVerifiedChange,
  onChange,
}: {
  client: AuthClient;
  value: VerifiedProfileLink[];
  disabled?: boolean;
  verified?: boolean;
  verifiedError?: string;
  profileError?: string;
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
        <h3 className={styles.formSectionTitle}>Liên kết hồ sơ nguồn</h3>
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
        Có thể bỏ qua nếu tài khoản chưa cần liên kết với hồ sơ sinh viên hoặc cán bộ.
      </span>

      {value.length > 0 && (
        <div className={styles.linkList}>
          {value.map((row, index) => {
            const duplicate = value.findIndex((item) => linkKey(item) === linkKey(row)) !== index;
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
                    key={row.profileType}
                    invalid={!!profileError && (!row.sourceId || !row.sourceSystem || duplicate)}
                    errorId={idPrefix + '-links'}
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

          {profileError && (
            <span id={idPrefix + '-links'} role="alert" className={styles.fieldError}>{profileError}</span>
          )}
          <label className={styles.inlineCheck}>
            <input
              key={JSON.stringify(value)}
              type="checkbox"
              checked={verified}
              aria-invalid={!!verifiedError}
              aria-describedby={verifiedError ? idPrefix + '-verified' : undefined}
              disabled={disabled}
              onChange={(e) => onVerifiedChange?.(e.currentTarget.checked)}
            />
            Tôi đã đối chiếu đúng người và hồ sơ nguồn trước khi gắn liên kết.
          </label>
          {verifiedError && (
            <span id={idPrefix + '-verified'} role="alert" className={styles.fieldError}>
              {verifiedError}
            </span>
          )}
        </div>
      )}
    </div>
  );
}
