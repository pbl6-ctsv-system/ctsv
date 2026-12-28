import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import type { Round, RoundPage, RoundFilters, RoundResult, Semester } from '../types/rounds';
import { roundsApi } from '../api/rounds';
import { schedulesApi } from '../api/schedules';
import { roundStates, roundTone, roundDate, roundError } from '../model/round.mjs';
import { isRoundCreationBlocked, readRoundSemester, readRoundListContext } from '../model/round-list.mjs';
import { RoundEditor, semesterLabel } from '../components/rounds/RoundEditor';
import { AsyncChoice } from '../components/AsyncChoice';
import { DeleteRoundDialog } from '../components/rounds/DeleteRoundDialog';
import { Button, Badge, Banner, Card, FilterBar, Input, Select, Table, Pager, StateView } from '../ui';
import styles from './Rounds.module.css';
const allSemesters: Semester = {
  ma: '',
  ten: 'Tất cả học kỳ',
  namHoc: null,
  phanCongHieuLuc: null,
  coDotDangMo: false,
};

export function RoundsPage({ client }: FeaturePageProps) {
  const api = useMemo(() => roundsApi(client), [client]);
  const scheduleApi = useMemo(() => schedulesApi(client), [client]);
  const [data, setData] = useState<RoundPage | null>(null),
    [canPrepare, setCanPrepare] = useState(false),
    [filters, setFilters] = useState<RoundFilters>({}),
    [page, setPage] = useState(0),
    [q, setQ] = useState(''),
    [state, setState] = useState(''),
    [semester, setSemester] = useState<Semester | null>(null),
    [faculty, setFaculty] = useState(''),
    [faculties, setFaculties] = useState<{ maKhoa: string; tenKhoa: string }[]>([]),
    [lookupError, setLookupError] = useState('');
  const [id, setId] = useState(() => new URLSearchParams(location.search).get('dotId')),
    [detail, setDetail] = useState<Round | null>(null),
    [creating, setCreating] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [denied, setDenied] = useState(false),
    [retry, setRetry] = useState(0);
  const request = useRef(0),
    currentUrl = useRef(location.href);
  const [semesterReady, setSemesterReady] = useState(false),
    [semesterBusy, setSemesterBusy] = useState(false),
    [semesterError, setSemesterError] = useState(''),
    [semesterRetry, setSemesterRetry] = useState(0),
    [deleteTarget, setDeleteTarget] = useState<Round | null>(null);
  const initializedSemester = useRef(false),
    semesterRef = useRef(semester);
  semesterRef.current = semester;
  const [canUseLookups, setCanUseLookups] = useState(false);
  const loadSemesters = useCallback(
    async (query: string, p: number, s: AbortSignal) => {
      const result = await api.semesters(query, p, s);
      return { ...result, items: p === 0 ? [allSemesters, ...result.items] : result.items };
    },
    [api]
  );
  const lookupFailure = useCallback((e: unknown) => setLookupError(roundError(e)), []);
  const block = useCallback(() => {
    setDenied(true);
    setDetail(null);
    setData(null);
    setCanPrepare(false);
    setCreating(false);
    setError('Bạn không còn quyền truy cập đợt SHCN.');
  }, []);
  useEffect(() => {
    if (id || creating || denied) return;
    const controller = new AbortController();
    setSemesterBusy(true);
    setSemesterError('');
    const first = !initializedSemester.current,
      code = first ? undefined : (semesterRef.current?.ma ?? null);
    void readRoundListContext(api, code, controller.signal)
      .then(result => {
        if (controller.signal.aborted) return;
        const value: Semester | null = result.semester;
        setCanPrepare(result.canPrepare);
        setCanUseLookups(result.canUseLookups);
        setSemester(value);
        setSemesterReady(true);
        initializedSemester.current = true;
        if (first || !result.canUseLookups)
          setFilters(current => ({
            ...current,
            maHocKy: value?.ma,
            maKhoa: result.canUseLookups ? current.maKhoa : undefined,
          }));
      })
      .catch((failure: unknown) => {
        if (controller.signal.aborted) return;
        setSemesterError(roundError(failure));
        if ((failure as { status?: number }).status === 403) block();
      })
      .finally(() => {
        if (!controller.signal.aborted) setSemesterBusy(false);
      });
    return () => controller.abort();
  }, [api, id, creating, denied, semesterRetry, block]);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) {
        history.pushState(null, '', currentUrl.current);
        return;
      }
      currentUrl.current = location.href;
      setId(new URLSearchParams(location.search).get('dotId'));
      setDetail(null);
      setCreating(false);
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, []);
  useEffect(() => {
    if (creating || denied || (!id && !semesterReady)) return;
    const controller = new AbortController(),
      generation = ++request.current;
    setBusy(true);
    setError('');
    void (id ? api.detail(id, controller.signal) : api.list(filters, page, controller.signal))
      .then(result => {
        if (controller.signal.aborted || generation !== request.current) return;
        setCanPrepare(result.canPrepare);
        if (id) setDetail(result.value as Round);
        else setData(result.value as RoundPage);
      })
      .catch(e => {
        if (controller.signal.aborted) return;
        if (e.status === 403) block();
        else setError(roundError(e));
      })
      .finally(() => {
        if (!controller.signal.aborted) setBusy(false);
      });
    return () => controller.abort();
  }, [api, id, creating, filters, page, retry, denied, block, semesterReady]);
  useEffect(() => {
    const abort = new AbortController();
    setFaculties([]);
    setFaculty('');
    if (!canPrepare || !semester?.namHoc) return () => abort.abort();
    void api
      .faculties(semester.namHoc, abort.signal)
      .then(items => {
        if (!abort.signal.aborted) setFaculties(items);
      })
      .catch(e => {
        if (!abort.signal.aborted) setLookupError('Chưa tải được danh mục Khoa. ' + roundError(e));
      });
    return () => abort.abort();
  }, [api, semester?.namHoc, canPrepare]);
  function navigate(value: Round | null) {
    const url = new URL(location.href);
    if (value) url.searchParams.set('dotId', value.id);
    else url.searchParams.delete('dotId');
    history.pushState(null, '', url);
    currentUrl.current = location.href;
    setId(value?.id ?? null);
    setDetail(null);
    setCreating(false);
    setError('');
  }
  const saved = useCallback(
    (result: RoundResult<Round>) => {
      setCanPrepare(result.canPrepare);
      setDetail(result.value);
      setData(null);
      if (!id) {
        const url = new URL(location.href);
        url.searchParams.set('dotId', result.value.id);
        history.replaceState(null, '', url);
        currentUrl.current = location.href;
        setId(result.value.id);
        setCreating(false);
        setNotice('Đã tạo đợt nháp và đồng bộ lớp.');
      }
    },
    [id]
  );
  async function deletedFromList() {
    const [result, updatedSemester] = await Promise.all([
      api.list(filters, page),
      readRoundSemester(api.semesters, semesterRef.current?.ma ?? null),
    ]);
    const lastPage = Math.max(0, Math.ceil(result.value.totalElements / 25) - 1),
      nextPage = Math.min(page, lastPage);
    const finalResult = nextPage === page ? result : await api.list(filters, nextPage);
    setCanPrepare(finalResult.canPrepare);
    setData(finalResult.value);
    setPage(nextPage);
    setSemester(updatedSemester);
    setSemesterError('');
    setDeleteTarget(null);
    setNotice('Đã xóa đợt nháp cùng đối tượng, mẫu biên bản và lịch họp.');
  }
  const creationBlocked = isRoundCreationBlocked(semester, data?.items ?? []);
  if (denied)
    return (
      <div className="shcn-dut">
        <StateView state="forbidden" detail={error} />
      </div>
    );
  if (creating || (detail && id))
    return (
      <>
        <RoundEditor
          client={client}
          key={creating ? 'new' : id}
          api={api}
          scheduleApi={scheduleApi}
          initial={creating ? null : detail}
          canPrepare={canPrepare}
          back={() => navigate(null)}
          saved={saved}
          blocked={block}
        />
        {notice && (
          <div className="shcn-dut">
            <Banner tone="success" title={notice} />
          </div>
        )}
      </>
    );
  return (
    <div className={'shcn-dut page-stack ' + styles.roundPage}>
      <header className="page-heading">
        <div>
          <p className="eyebrow">SINH HOẠT CHỦ NHIỆM · QUẢN LÝ ĐỢT</p>
          <h1>Quản lý đợt SHCN</h1>
          <p>
            {canPrepare
              ? 'Chuẩn bị đối tượng, thời gian và mẫu biên bản cho từng học kỳ.'
              : 'Chọn đợt để thực hiện công việc được phân quyền.'}
          </p>
        </div>
        <Badge icon="calendar-range">Giờ Việt Nam · UTC+7</Badge>
      </header>
      {notice && <Banner tone="success" title={notice} />}
      <Card
        title="Danh sách đợt SHCN"
        action={
          canPrepare ? (
            <Button
              variant="primary"
              icon="plus"
              disabled={
                busy ||
                !!error ||
                semesterBusy ||
                !semesterReady ||
                !canUseLookups ||
                !!semesterError ||
                creationBlocked
              }
              title={
                creationBlocked
                  ? 'Đang có đợt Nháp/Bị trả lại — hãy mở đợt hiện có để chỉnh sửa hoặc xóa nháp trước khi tạo mới'
                  : undefined
              }
              onClick={() => {
                setCreating(true);
                setError('');
                setNotice('');
              }}
            >
              Tạo đợt SHCN
            </Button>
          ) : undefined
        }
      >
        <FilterBar
          className={styles.filters + (!canUseLookups ? ' ' + styles.readOnlyFilters : '')}
          onSubmit={e => {
            e.preventDefault();
            setPage(0);
            setFilters({
              q: q || undefined,
              trangThai: state || undefined,
              maHocKy: semester?.ma,
              maKhoa: faculty || undefined,
            });
          }}
        >
          <Input
            label="Tìm theo tên"
            type="search"
            maxLength={200}
            value={q}
            onChange={e => setQ(e.target.value)}
          />
          {canUseLookups && (
            <AsyncChoice
              className={styles.semesterFilter}
              label="Học kỳ"
              value={semester ? semesterLabel(semester) : 'Tất cả học kỳ'}
              load={loadSemesters}
              itemKey={s => s.ma || 'all'}
              itemLabel={s => (s.ma ? semesterLabel(s) : 'Tất cả học kỳ')}
              disabled={semesterBusy}
              onChoose={s => {
                setSemester(s.ma ? s : null);
                setSemesterError('');
                setSemesterReady(true);
                initializedSemester.current = true;
                setPage(0);
                setFilters(current => ({ ...current, maHocKy: s.ma || undefined, maKhoa: undefined }));
              }}
              onFailure={lookupFailure}
            />
          )}
          {canUseLookups && (
            <Select
              label="Khoa"
              value={faculty}
              disabled={!semester || !faculties.length}
              onChange={e => setFaculty(e.target.value)}
            >
              <option value="">{semester ? 'Tất cả Khoa' : 'Chọn học kỳ trước'}</option>
              {faculties.map(k => (
                <option key={k.maKhoa} value={k.maKhoa}>
                  {k.tenKhoa}
                </option>
              ))}
            </Select>
          )}
          <Select label="Trạng thái" value={state} onChange={e => setState(e.target.value)}>
            <option value="">Tất cả</option>
            {Object.entries(roundStates).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </Select>
          <Button type="submit" icon="filter" disabled={busy}>
            Lọc đợt
          </Button>
        </FilterBar>
        {lookupError && (
          <Banner tone="warning" title="Chưa tải đủ bộ lọc">
            {lookupError}
          </Banner>
        )}
        {semesterError && (
          <Banner
            tone="danger"
            title="Chưa tải được học kỳ"
            action={
              <Button disabled={semesterBusy} onClick={() => setSemesterRetry(v => v + 1)}>
                Thử lại học kỳ
              </Button>
            }
          >
            {semesterError}
          </Banner>
        )}
        {busy || (!semesterReady && !semesterError) ? (
          <StateView state="loading" />
        ) : error ? (
          <StateView state="error" detail={error} onRetry={() => setRetry(v => v + 1)} />
        ) : (
          data && (
            <>
              {data.items.length ? (
                <Table
                  caption="Danh sách đợt SHCN"
                  rows={data.items}
                  rowKey={d => d.id}
                  columns={[
                    {
                      key: 'name',
                      label: 'Đợt / Học kỳ',
                      render: d => (
                        <div className={styles.cell}>
                          <strong>{d.tenDot}</strong>
                          <span>
                            {d.tenHocKy ?? d.maHocKy} · {d.namHoc}
                          </span>
                        </div>
                      ),
                    },
                    {
                      key: 'date',
                      label: 'Khung ngày tổng quan',
                      render: d => (
                        <div className={styles.cell}>
                          <span>{roundDate(d.tuNgayTongQuan)}</span>
                          <span>đến {roundDate(d.denNgayTongQuan)}</span>
                        </div>
                      ),
                    },
                    ...(canPrepare
                      ? [
                          {
                            key: 'assignment',
                            label: 'Phân công BGH',
                            render: (d: Round) => 'Phiên bản ' + d.phienBanPhanCongApDung,
                          },
                        ]
                      : []),
                    {
                      key: 'progress',
                      label: 'Xếp lịch',
                      render: d => (
                        <div className={styles.cell}>
                          <span>
                            {d.soLopDaXepLich}/{d.tongSoLop} lớp
                          </span>
                          {canPrepare && (d.soLopLoiXepLich ?? 0) > 0 && (
                            <span>{d.soLopLoiXepLich} lớp lỗi</span>
                          )}
                        </div>
                      ),
                    },
                    {
                      key: 'state',
                      label: 'Trạng thái',
                      render: d => (
                        <Badge tone={roundTone(d.trangThai)}>
                          {roundStates[d.trangThai as keyof typeof roundStates] ?? d.trangThai}
                        </Badge>
                      ),
                    },
                    {
                      key: 'action',
                      label: 'Thao tác',
                      render: d => (
                        <div className={styles.rowActions}>
                          <Button size="sm" onClick={() => navigate(d)}>
                            Mở đợt
                          </Button>
                          {canPrepare && d.trangThai === 'NHAP' && (
                            <Button
                              size="sm"
                              variant="danger"
                              icon="trash-2"
                              onClick={() => setDeleteTarget(d)}
                            >
                              Xóa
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
                  title="Chưa có đợt phù hợp bộ lọc"
                  detail={
                    canPrepare
                      ? 'Thử bộ lọc khác hoặc tạo đợt khi đã có phân công BGH hiệu lực.'
                      : 'Thử bộ lọc khác hoặc kiểm tra lại trạng thái đợt.'
                  }
                />
              )}
              <Pager page={page} total={data.totalElements} onChange={setPage} label="đợt" />
            </>
          )
        )}
      </Card>
      {deleteTarget && (
        <DeleteRoundDialog
          api={api}
          target={deleteTarget}
          completed={deletedFromList}
          close={() => setDeleteTarget(null)}
          forbidden={() => {
            setDeleteTarget(null);
            block();
          }}
        />
      )}
    </div>
  );
}
