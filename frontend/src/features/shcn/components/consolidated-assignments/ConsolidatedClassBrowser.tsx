import { useEffect, useState } from 'react';
import type { ConsolidatedAssignmentsApi } from '../../api/consolidated-assignments';
import type {
  ConsolidatedClass,
  ConsolidatedCoverage,
  ConsolidatedDetail,
} from '../../types/consolidated-assignments';
import type { Page } from '../../types/assignments';
import { consolidatedError } from '../../model/consolidated-assignments.mjs';
import { Button, FilterBar, Input, Pager, StateView, Table } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

export function ConsolidatedClassTable({ items }: { items: ConsolidatedClass[] }) {
  return (
    <div className={styles.classTable}>
      <Table
        caption="Lớp–GVCN của bản tổng hợp"
        rows={items}
        rowKey={row => row.id}
        columns={[
          { key: 'faculty', label: 'Khoa', render: row => row.tenKhoa || row.maKhoa },
          {
            key: 'class',
            label: 'Lớp',
            render: row => (
              <div className={styles.classIdentity}>
                <strong>{row.maLop}</strong>
                {row.tenLop && row.tenLop !== row.maLop && (
                  <small className={styles.secondary}>{row.tenLop}</small>
                )}
              </div>
            ),
          },
          {
            key: 'teacher',
            label: 'Giáo viên chủ nhiệm',
            render: row => row.hoTenGvcn || 'Chưa có tên GVCN trong nguồn dữ liệu',
          },
          {
            key: 'note',
            label: 'Ghi chú',
            render: row =>
              !row.ghiChu?.trim() ? (
                '—'
              ) : row.ghiChu.length > 120 ? (
                <details className={styles.noteDisclosure} aria-label={'Ghi chú lớp ' + row.maLop}>
                  <summary>Xem ghi chú</summary>
                  <p>{row.ghiChu}</p>
                </details>
              ) : (
                <span className={styles.classNote}>{row.ghiChu}</span>
              ),
          },
        ]}
      />
    </div>
  );
}

export function ConsolidatedClassBrowser({
  api,
  detail,
  coverage,
  active,
  disabled,
  onDenied,
}: {
  api: ConsolidatedAssignmentsApi;
  detail: ConsolidatedDetail;
  coverage: ConsolidatedCoverage;
  active: boolean;
  disabled: boolean;
  onDenied: () => void;
}) {
  const [faculty, setFaculty] = useState(''),
    [facultySearch, setFacultySearch] = useState(''),
    [search, setSearch] = useState(''),
    [query, setQuery] = useState(''),
    [page, setPage] = useState(0);
  const [data, setData] = useState<Page<ConsolidatedClass> | null>(null),
    [loading, setLoading] = useState(false),
    [error, setError] = useState(''),
    [status, setStatus] = useState<number>(),
    [retry, setRetry] = useState(0);
  useEffect(() => {
    if (!active) return;
    const abort = new AbortController();
    setLoading(true);
    setData(null);
    setError('');
    setStatus(undefined);
    api
      .classes(detail.id, { maKhoa: faculty || undefined, q: query, page }, abort.signal)
      .then(value => {
        if (!abort.signal.aborted) setData(value);
      })
      .catch(e => {
        if (!abort.signal.aborted) {
          const failure = e as { status?: number };
          setError(consolidatedError(e));
          setStatus(failure.status);
          if (failure.status === 401 || failure.status === 403) onDenied();
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, detail.id, detail.version, active, faculty, query, page, retry, onDenied]);
  const facultyQuery = facultySearch.toLocaleLowerCase('vi');
  const faculties = detail.nguonKhoa.filter(row =>
    `${row.maKhoa} ${row.tenKhoa ?? ''}`
      .toLocaleLowerCase('vi')
      .includes(facultyQuery)
  );
  const selectedFaculty = detail.nguonKhoa.find(row => row.maKhoa === faculty);
  return (
    <>
      <p className={styles.note}>
        Tra cứu phân công theo khoa, lớp hoặc giáo viên chủ nhiệm. Danh sách chỉ đọc.
      </p>
      <div className={styles.facultyLayout}>
        <aside className={styles.facultyNav}>
          <h2>Danh sách Khoa</h2>
          {detail.nguonKhoa.length > 4 && (
            <Input
              label="Tìm Khoa"
              type="search"
              placeholder="Tên hoặc mã khoa"
              value={facultySearch}
              onChange={e => setFacultySearch(e.target.value)}
            />
          )}
          <nav aria-label="Chọn Khoa để tra cứu lớp">
            <Button
              className={styles.facultyOption}
              aria-pressed={!faculty}
              disabled={disabled}
              onClick={() => {
                setFaculty('');
                setPage(0);
              }}
            >
              Tất cả Khoa
            </Button>
            {faculties.map(row => {
              const activeCount = coverage.cacKhoa.find(k => k.maKhoa === row.maKhoa)?.soLopHoatDong;
              return (
                <Button
                  key={row.maKhoa}
                  className={styles.facultyOption}
                  aria-pressed={faculty === row.maKhoa}
                  disabled={disabled}
                  onClick={() => {
                    setFaculty(row.maKhoa);
                    setPage(0);
                  }}
                >
                  <strong>{row.tenKhoa || row.maKhoa}</strong>
                  {activeCount !== undefined && <small>{activeCount} lớp</small>}
                </Button>
              );
            })}
            {!faculties.length && (
              <p className={styles.note} role="status">
                Không tìm thấy khoa phù hợp.
              </p>
            )}
          </nav>
          <p className={styles.note}>
            Danh sách lớp và số liệu được giới hạn theo học kỳ của bản tổng hợp; nếu không gắn học kỳ thì tính
            trong năm học đã chọn.
          </p>
        </aside>
        <section className={styles.classResults} aria-label="Toàn bộ lớp và GVCN">
          <FilterBar
            onSubmit={e => {
              e.preventDefault();
              setQuery(search);
              setPage(0);
              setRetry(v => v + 1);
            }}
          >
            <Input
              label="Tìm lớp hoặc GVCN"
              type="search"
              placeholder="Mã lớp, tên lớp hoặc họ tên GVCN"
              value={search}
              maxLength={100}
              disabled={disabled}
              onChange={e => setSearch(e.target.value)}
            />
            <Button type="submit" icon="search" disabled={disabled || loading}>
              Tìm kiếm
            </Button>
          </FilterBar>
          <div className={styles.classSummary}>
            <strong>{selectedFaculty?.tenKhoa || selectedFaculty?.maKhoa || 'Tất cả Khoa'}</strong>
            {data && !loading && (
              <span>
                {data.totalElements} lớp{query ? ' khớp tìm kiếm' : ''}
              </span>
            )}
          </div>
          {loading ? (
            <StateView state="loading" />
          ) : error ? (
            <StateView
              state={status === 403 ? 'forbidden' : status === 404 ? 'not_found' : 'error'}
              detail={error}
              onRetry={() => setRetry(v => v + 1)}
            />
          ) : (
            data && (
              <>
                {data.items.length ? (
                  <ConsolidatedClassTable items={data.items} />
                ) : (
                  <StateView
                    state="empty"
                    title="Không có lớp khớp bộ lọc"
                    detail="Hãy chọn Khoa khác hoặc đổi từ khóa để tiếp tục tra cứu."
                  />
                )}
                <Pager
                  page={data.page}
                  size={data.size}
                  total={data.totalElements}
                  onChange={setPage}
                  disabled={disabled}
                  label="lớp"
                />
              </>
            )
          )}
        </section>
      </div>
    </>
  );
}
