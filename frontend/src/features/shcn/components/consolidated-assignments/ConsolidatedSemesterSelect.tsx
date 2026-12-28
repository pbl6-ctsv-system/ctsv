import { useEffect, useState } from 'react';
import type { ConsolidatedAssignmentsApi } from '../../api/consolidated-assignments';
import type { Page } from '../../types/assignments';
import type { Semester } from '../../types/rounds';
import { consolidatedError } from '../../model/consolidated-assignments.mjs';
import { Button, Input, Select } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

export function ConsolidatedSemesterSelect({
  api,
  year,
  value,
  onChange,
  disabled,
  error,
}: {
  api: ConsolidatedAssignmentsApi;
  year: string;
  value: string;
  onChange: (value: string) => void;
  disabled: boolean;
  error?: string;
}) {
  const [page, setPage] = useState(0),
    [query, setQuery] = useState(''),
    [search, setSearch] = useState(''),
    [data, setData] = useState<Page<Semester> | null>(null),
    [loading, setLoading] = useState(false),
    [failure, setFailure] = useState(''),
    [retry, setRetry] = useState(0),
    [expanded, setExpanded] = useState(false);
  useEffect(() => {
    if (!year) {
      setData(null);
      setLoading(false);
      setFailure('');
      return;
    }
    const abort = new AbortController();
    setLoading(true);
    setFailure('');
    setData(null);
    api
      .semesters(query, page, abort.signal)
      .then(result => {
        if (!abort.signal.aborted) setData(result);
      })
      .catch(e => {
        if (!abort.signal.aborted) setFailure(consolidatedError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, year, query, page, retry]);
  const options = data?.items.filter(item => item.namHoc === year) ?? [];
  return (
    <div className={styles.semester}>
      <Select
        label="Học kỳ (tùy chọn)"
        value={value}
        error={error}
        disabled={disabled || !year}
        onChange={e => onChange(e.target.value)}
        hint={
          loading
            ? 'Đang đọc danh mục học kỳ…'
            : 'Chỉ chọn học kỳ thuộc năm học đang tổng hợp; có thể không gắn học kỳ.'
        }
      >
        <option value="">Không gắn học kỳ</option>
        {value && !options.some(item => item.ma === value) && (
          <option value={value}>{value} · Học kỳ đang gắn</option>
        )}
        {options.map(item => (
          <option key={item.ma} value={item.ma}>
            {item.ten || item.ma}
          </option>
        ))}
      </Select>
      {failure && (
        <div className={styles.lookupWarning} role="status">
          <p>Chưa tải được danh mục học kỳ. {failure} Bạn vẫn có thể chọn không gắn học kỳ.</p>
          <Button size="sm" disabled={disabled} onClick={() => setRetry(v => v + 1)}>
            Đọc lại danh mục
          </Button>
        </div>
      )}
      {(expanded || (!!data && data.totalElements > data.size)) && (
        <div className={styles.lookupSearch}>
          <Input
            label="Tìm học kỳ theo tên hoặc mã"
            value={search}
            maxLength={100}
            disabled={disabled}
            onChange={e => setSearch(e.target.value)}
          />
          <Button
            disabled={disabled || loading}
            onClick={() => {
              setQuery(search);
              setPage(0);
            }}
          >
            Tìm học kỳ
          </Button>
          {data && (
            <div className={styles.lookupPages}>
              <Button
                size="sm"
                disabled={disabled || loading || page === 0}
                onClick={() => setPage(v => v - 1)}
              >
                Trước
              </Button>
              <span>Trang {page + 1} danh mục học kỳ</span>
              <Button
                size="sm"
                disabled={
                  disabled ||
                  loading ||
                  (page + 1) * data.size >= data.totalElements ||
                  (page + 1) * data.size > 100000
                }
                onClick={() => setPage(v => v + 1)}
              >
                Sau
              </Button>
            </div>
          )}
        </div>
      )}
      {!expanded && data && data.totalElements <= data.size && (
        <Button variant="ghost" size="sm" disabled={disabled} onClick={() => setExpanded(true)}>
          Tìm trong danh mục học kỳ
        </Button>
      )}
    </div>
  );
}
