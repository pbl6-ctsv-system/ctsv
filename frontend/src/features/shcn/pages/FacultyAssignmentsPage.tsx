import { useShcnInitialAccess } from '../initialAccess';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import { assignmentsApi } from '../api/assignments';
import { assignmentError } from '../api/errors';
import type { Draft, Faculty, Summary, VersionPage } from '../types/assignments';
import { listActionLabel, statusLabels, statusTones, yearOptions } from '../model/draft.mjs';
import { Badge, Banner, Button, Card, FilterBar, Modal, Pager, Select, StateView, Table } from '../ui';
import type { Tone } from '../ui';
import { YearCombobox } from '../components/assignments/YearCombobox';
import { CreateDraft } from '../components/assignments/CreateDraft';
import { DraftEditor } from '../components/assignments/DraftEditor';
import { formatTime } from '../components/Controls';
import styles from './Assignments.module.css';
const allowed = (k: Faculty) => k.coTheChon && (k.duocDoc || k.duocLapNhap || k.duocGuiChuyenVien);
export function FacultyAssignmentsPage({ client }: FeaturePageProps) {
  const takeInitial = useShcnInitialAccess();
  const api = useMemo(() => assignmentsApi(client), [client]);
  const [faculties, setFaculties] = useState<Faculty[] | null>(null),
    [faculty, setFaculty] = useState(''),
    [years, setYears] = useState<string[]>([]),
    [year, setYear] = useState('');
  const [scopeUnavailable, setScopeUnavailable] = useState(false);
  const [bootError, setBootError] = useState(''),
    [yearError, setYearError] = useState(''),
    [scopeRevision, setScopeRevision] = useState(0);
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [data, setData] = useState<VersionPage | null>(null),
    [draftSummary, setDraftSummary] = useState<Summary | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [create, setCreate] = useState(false);
  const [id, setId] = useState(() => new URLSearchParams(location.search).get('danhSachId')),
    [detail, setDetail] = useState<Draft | null>(null),
    [detailRevision, setDetailRevision] = useState(0);
  const [removeTarget, setRemoveTarget] = useState<Draft | null>(null),
    [deleting, setDeleting] = useState(false),
    [deleteUnknown, setDeleteUnknown] = useState(false),
    [deleteError, setDeleteError] = useState('');
  const [inheritSource, setInheritSource] = useState<Draft | null>(null),
    [canInheritDetail, setCanInheritDetail] = useState(false);
  const detailSeed = useRef<{ value: Draft; revision: number } | null>(null);
  const selected = faculties?.find(k => k.maKhoa === faculty);
  const locationRef = useRef(location.href);
  useEffect(() => {
    let abort = new AbortController();
    async function load() {
      abort.abort();
      abort = new AbortController();
      const signal = abort.signal;
      setBootError('');
      try {
        const scope = await (takeInitial()?.faculty ?? api.scope(signal));
        if (signal.aborted) return;
        const eligible = scope.khoa.filter(allowed);
        setScopeUnavailable(false);
        setFaculties(eligible);
        setFaculty(current =>
          eligible.some(k => k.maKhoa === current) ? current : eligible.length === 1 ? eligible[0].maKhoa : ''
        );
        if (eligible.length)
          try {
            const response = await api.years(signal);
            if (!signal.aborted) {
              const values = yearOptions(response.items);
              setYears(values);
              setYear(current => current || (values[0] ?? ''));
              setYearError(
                values.length
                  ? ''
                  : 'Nguồn dữ liệu chưa có năm học đang hoạt động. Cần bổ sung danh mục học kỳ trước khi tạo phân công.'
              );
            }
          } catch (e) {
            if (!signal.aborted) {
              setYears([]);
              setYearError(assignmentError(e));
            }
          }
      } catch (e) {
        if (!signal.aborted) {
          setFaculties([]);
          setScopeUnavailable(![401, 403, 404].includes((e as { status: number }).status));
          setBootError(assignmentError(e));
        }
      }
    }
    void load();
    const visible = () => {
      if (document.visibilityState === 'visible') void load();
    };
    document.addEventListener('visibilitychange', visible);
    return () => {
      abort.abort();
      document.removeEventListener('visibilitychange', visible);
    };
  }, [api, takeInitial, scopeRevision]);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) {
        history.pushState(null, '', locationRef.current);
        return;
      }
      locationRef.current = location.href;
      setId(new URLSearchParams(location.search).get('danhSachId'));
      setError('');
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, []);
  useEffect(() => {
    if (!id) {
      setDetail(null);
      return;
    }
    const seed = detailSeed.current;
    if (seed?.value.id === id && seed.revision === detailRevision) {
      detailSeed.current = null;
      setDetail(seed.value);
      setFaculty(seed.value.maKhoa);
      setYear(seed.value.namHoc);
      setBusy(false);
      return;
    }
    const abort = new AbortController();
    setBusy(true);
    setError('');
    setDetail(null);
    api
      .detail(id, abort.signal)
      .then(d => {
        if (!abort.signal.aborted) {
          setDetail(d);
          setFaculty(d.maKhoa);
          setYear(d.namHoc);
        }
      })
      .catch(e => {
        if (!abort.signal.aborted) setError(assignmentError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [api, id, detailRevision]);
  useEffect(() => {
    if (id || !faculty || !year) return;
    const abort = new AbortController();
    setBusy(true);
    setError('');
    setData(null);
    setDraftSummary(null);
    api
      .versions(faculty, year, page, undefined, abort.signal)
      .then(async result => {
        let draft = result.items.find(r => r.trangThai === 'NHAP') ?? null;
        if (result.coBanNhap && !draft) {
          const all = await api.versions(faculty, year, 0, undefined, abort.signal);
          draft = all.items.find(r => r.trangThai === 'NHAP') ?? null;
        }
        if (!abort.signal.aborted) {
          setData(result);
          setDraftSummary(draft);
        }
      })
      .catch(e => {
        if (!abort.signal.aborted) setError(assignmentError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [api, id, faculty, year, page, revision]);
  useEffect(() => {
    setCanInheritDetail(false);
    if (!detail || detail.trangThai === 'NHAP' || !selected?.duocLapNhap) return;
    const abort = new AbortController();
    api
      .versions(detail.maKhoa, detail.namHoc, 0, undefined, abort.signal)
      .then(result => {
        if (!abort.signal.aborted) setCanInheritDetail(!result.coBanNhap);
      })
      .catch(() => {});
    return () => abort.abort();
  }, [api, detail, selected?.duocLapNhap]);
  function navigate(value: Draft | null) {
    detailSeed.current = value ? { value, revision: detailRevision } : null;
    const url = new URL(location.href);
    if (value) url.searchParams.set('danhSachId', value.id);
    else url.searchParams.delete('danhSachId');
    history.pushState(null, '', url);
    locationRef.current = url.href;
    setId(value?.id ?? null);
    setDetail(value);
    setCreate(false);
    setError('');
    setRevision(v => v + 1);
  }
  async function open(row: Summary) {
    setBusy(true);
    setError('');
    try {
      navigate(await api.detail(row.id));
    } catch (e) {
      setError(assignmentError(e));
    } finally {
      setBusy(false);
    }
  }
  async function askDelete(row: Summary) {
    setBusy(true);
    setError('');
    setDeleteError('');
    setDeleteUnknown(false);
    try {
      const latest = await api.detail(row.id);
      if (latest.trangThai !== 'NHAP')
        throw new Error('Danh sách không còn là bản nháp. Hãy tải lại danh sách.');
      setRemoveTarget(latest);
    } catch (e) {
      setError(assignmentError(e));
    } finally {
      setBusy(false);
    }
  }
  async function remove() {
    if (!removeTarget || !selected?.duocLapNhap) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await api.remove(removeTarget.id, removeTarget.version);
      setRemoveTarget(null);
      setData(null);
      setNotice('Đã xóa vĩnh viễn bản nháp và các dòng phân công.');
      setPage(0);
      setRevision(v => v + 1);
    } catch (e) {
      const failure = e as { status?: number };
      setDeleteError(assignmentError(e));
      if (!failure.status || failure.status >= 500 || [403, 404, 409].includes(failure.status))
        setDeleteUnknown(true);
    } finally {
      setDeleting(false);
    }
  }
  const recheck = () => {
    setScopeRevision(v => v + 1);
    setDetailRevision(v => v + 1);
  };
  if (faculties === null)
    return (
      <div className="shcn-dut page-stack">
        <StateView state="loading" />
      </div>
    );
  if (!faculties.length)
    return (
      <div className="shcn-dut page-stack">
        <StateView
          state={scopeUnavailable ? 'error' : 'forbidden'}
          detail={bootError || 'Tài khoản chưa có quyền phân công GVCN tại Khoa nào.'}
          onRetry={recheck}
        />
      </div>
    );
  const inheritanceModal = inheritSource && (
    <CreateDraft
      api={api}
      faculty={inheritSource.maKhoa}
      year={inheritSource.namHoc}
      years={years}
      initialSource={inheritSource}
      canPrepare={!!selected?.duocLapNhap}
      recheck={recheck}
      close={() => setInheritSource(null)}
      created={draft => {
        setInheritSource(null);
        navigate(draft);
      }}
    />
  );
  if (id)
    return (
      <div className="shcn-dut page-stack">
        {busy && !detail ? (
          <StateView state="loading" />
        ) : detail && selected ? (
          <DraftEditor
            key={id + '-' + detailRevision}
            api={api}
            initial={detail}
            faculty={selected}
            back={() => navigate(null)}
            saved={d => {
              setDetail(d);
              setRevision(v => v + 1);
            }}
            recheck={recheck}
            onInherit={canInheritDetail ? () => setInheritSource(detail) : undefined}
          />
        ) : (
          <StateView
            state="not_found"
            detail={error || 'Danh sách nằm ngoài phạm vi hiện tại.'}
            onRetry={recheck}
            action={<Button onClick={() => navigate(null)}>Về danh sách</Button>}
          />
        )}
        {inheritanceModal}
      </div>
    );
  return (
    <div className="shcn-dut page-stack">
      <header className="page-heading">
        <div>
          <p className="eyebrow">SINH HOẠT CHỦ NHIỆM · CẤP KHOA</p>
          <h1>Phân công GVCN</h1>
          <p>Lập nháp → Gửi Chuyên viên CTSV → Theo dõi các bản đã thay thế.</p>
        </div>
        {selected && <Badge icon="building-2">{selected.tenKhoa}</Badge>}
      </header>
      {notice && <Banner tone="success" title={notice} />}
      {yearError && (
        <Banner
          tone="danger"
          title="Danh mục năm học chưa sẵn sàng"
          action={<Button onClick={() => setScopeRevision(v => v + 1)}>Thử lại</Button>}
        >
          {yearError}
        </Banner>
      )}
      <Card
        title="Danh sách phiên bản phân công"
        description="Chọn Khoa và năm học để tiếp tục bản nháp hoặc xem lịch sử."
        action={
          selected?.duocLapNhap ? (
            <Button
              variant="primary"
              icon="plus"
              disabled={busy || deleting || !data || data.coBanNhap || !years.includes(year)}
              onClick={() => setCreate(true)}
            >
              Tạo phân công GVCN
            </Button>
          ) : undefined
        }
      >
        <FilterBar onSubmit={e => e.preventDefault()}>
          {faculties.length > 1 && (
            <Select
              label="Khoa"
              value={faculty}
              disabled={deleting}
              onChange={e => {
                setFaculty(e.target.value);
                setPage(0);
                setData(null);
              }}
            >
              <option value="">Chọn Khoa</option>
              {faculties.map(k => (
                <option key={k.id} value={k.maKhoa}>
                  {k.tenKhoa}
                </option>
              ))}
            </Select>
          )}
          <YearCombobox
            label="Năm học"
            value={year}
            known={years}
            required
            disabled={deleting || !years.length}
            onChange={v => {
              setYear(v);
              setPage(0);
              setData(null);
              setNotice('');
            }}
          />
        </FilterBar>
        {data?.coBanNhap && (
          <div className={styles.cardBody}>
            <Banner
              title={`Năm học này đang có bản Nháp${draftSummary ? ` (Phiên bản ${draftSummary.phienBan})` : ''}`}
              action={
                draftSummary ? (
                  <Button disabled={busy} onClick={() => void open(draftSummary)}>
                    Mở bản nháp
                  </Button>
                ) : undefined
              }
            >
              Hãy mở chỉnh sửa tiếp hoặc xóa bản nháp trước khi tạo mới.
            </Banner>
          </div>
        )}
        {busy ? (
          <StateView state="loading" />
        ) : error ? (
          <StateView state="error" detail={error} onRetry={() => setRevision(v => v + 1)} />
        ) : !faculty || !year ? (
          <StateView
            state="empty"
            title="Chọn Khoa và năm học"
            detail="Năm học được lấy từ nguồn dữ liệu đang hoạt động của hệ thống."
          />
        ) : (
          data && (
            <>
              {data.items.length ? (
                <Table
                  caption="Danh sách phiên bản phân công"
                  rows={data.items}
                  rowKey={r => r.id}
                  columns={[
                    {
                      key: 'version',
                      label: 'Phiên bản',
                      numeric: true,
                      render: r => `Phiên bản ${r.phienBan}`,
                    },
                    { key: 'year', label: 'Năm học', render: r => r.namHoc },
                    {
                      key: 'status',
                      label: 'Trạng thái',
                      render: r => (
                        <Badge tone={statusTones[r.trangThai] as Tone}>{statusLabels[r.trangThai]}</Badge>
                      ),
                    },
                    {
                      key: 'progress',
                      label: 'Tiến độ phân công',
                      numeric: true,
                      render: r =>
                        r.trangThai === 'NHAP'
                          ? `${r.soLop} / ${data?.soLopHoatDong ?? '—'} lớp`
                          : `${r.soLop} lớp`,
                    },
                    {
                      key: 'sent',
                      label: 'Thời điểm gửi CTSV',
                      render: r =>
                        r.ngayGuiChuyenVien
                          ? formatTime(r.ngayGuiChuyenVien)
                          : r.trangThai === 'NHAP'
                            ? 'Chưa gửi'
                            : '—',
                    },
                    { key: 'updated', label: 'Cập nhật', render: r => formatTime(r.ngayCapNhat) },
                    {
                      key: 'actions',
                      label: 'Thao tác',
                      render: r => (
                        <div className={styles.rowActions}>
                          <Button size="sm" disabled={deleting} onClick={() => void open(r)}>
                            {listActionLabel(r, selected)}
                          </Button>
                          {r.trangThai === 'NHAP' && selected?.duocLapNhap && (
                            <Button
                              size="sm"
                              variant="danger"
                              icon="trash-2"
                              disabled={deleting}
                              onClick={() => void askDelete(r)}
                            >
                              Xóa nháp
                            </Button>
                          )}
                        </div>
                      ),
                    },
                  ]}
                />
              ) : (
                <StateView
                  state="empty"
                  title="Chưa có phiên bản khớp bộ lọc"
                  detail="Bạn có thể đổi bộ lọc hoặc tạo bản nháp khi năm học chưa có nháp."
                />
              )}
              <Pager
                page={data.page}
                total={data.totalElements}
                size={data.size}
                disabled={deleting}
                onChange={setPage}
              />
            </>
          )
        )}
      </Card>
      {create && (
        <CreateDraft
          api={api}
          faculty={faculty}
          year={year}
          years={years}
          canPrepare={!!selected?.duocLapNhap}
          recheck={() => setScopeRevision(v => v + 1)}
          close={() => setCreate(false)}
          created={navigate}
        />
      )}
      {removeTarget && (
        <Modal
          open
          size="md"
          title="Xóa vĩnh viễn bản nháp?"
          busy={deleting}
          onClose={() => setRemoveTarget(null)}
          footer={
            <>
              <Button disabled={deleting} onClick={() => setRemoveTarget(null)}>
                Hủy
              </Button>
              {deleteUnknown ? (
                <Button
                  onClick={() => {
                    setRemoveTarget(null);
                    setRevision(v => v + 1);
                  }}
                >
                  Đọc lại danh sách
                </Button>
              ) : (
                <Button
                  variant="danger"
                  icon="trash-2"
                  loading={deleting}
                  disabled={!selected?.duocLapNhap}
                  onClick={() => void remove()}
                >
                  Xóa vĩnh viễn
                </Button>
              )}
            </>
          }
        >
          <p>
            Xóa vĩnh viễn bản nháp <strong>Phiên bản {removeTarget.phienBan}</strong> (Năm học {removeTarget.namHoc}) và {removeTarget.soLop} dòng phân công khỏi hệ thống? Thao tác này không
            thể hoàn tác.
          </p>
          {deleteError && (
            <Banner tone="danger" title="Chưa xác nhận được kết quả xóa">
              {deleteError}
            </Banner>
          )}
        </Modal>
      )}
    </div>
  );
}
