import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import type { AuthClient } from '../../../shared/types/api';
import type { ClassMinutesApi } from '../api/class-minutes';
import type {
  MinutesDetail,
  MinutesDraft,
  MinutesFilters,
  MinutesItem,
  MinutesPage,
  MinutesStatus,
} from '../types/class-minutes';
import type { ScheduleMode } from '../types/my-schedules';
import { classMinutesApi } from '../api/class-minutes';
import { mySchedulesApi } from '../api/my-schedules';
import {
  canEditMinutes,
  initialMinutesTab,
  minutesDraft,
  minutesError,
  minutesFieldErrors,
  minutesStatuses,
  validateMinutes,
} from '../model/class-minutes.mjs';
import { handoverLabel, scheduleModes } from '../model/my-schedule.mjs';
import { roundDate } from '../model/round.mjs';
import { MinutesFormPanel } from '../components/class-minutes/MinutesFormPanel';
import { MinutesSigningPanel } from '../components/class-minutes/MinutesSigningPanel';
import { MinutesRoundPicker } from '../components/class-minutes/MinutesRoundPicker';
import { Badge, Banner, Button, Card, FilterBar, Pager, Select, StateView, Table, Tabs } from '../ui';
import styles from './ClassMinutes.module.css';

function context() {
  const query = new URLSearchParams(location.search);
  return {
    lichHop: query.get('lichHop'),
    filters: {
      dotId: query.get('dotId') || query.get('dot') || undefined,
      trangThai: (query.get('trangThai') || undefined) as MinutesStatus | undefined,
      cheDo: 'TAT_CA' as ScheduleMode,
    },
  };
}

export function ClassMinutesTable({ items, onOpen }: { items: MinutesItem[]; onOpen: (id: string) => void }) {
  return (
    <Table
      caption="Biên bản sinh hoạt cấp lớp"
      rows={items}
      rowKey={row => row.lichHopId}
      columns={[
        {
          key: 'class',
          label: 'Đợt / Lớp',
          render: row => (
            <div className={styles.cell}>
              <strong>{row.tenLop || row.maLop}</strong>
              <span>{row.tenDot}</span>
              <small>{row.tenKhoa}</small>
            </div>
          ),
        },
        { key: 'time', label: 'Ngày sinh hoạt', render: row => roundDate(row.ngayHop) },
        {
          key: 'teacher',
          label: 'GVCN / Phạm vi',
          render: row => (
            <div className={styles.cell}>
              <strong>{row.tenGiaoVien}</strong>
              {handoverLabel(row) && (
                <Badge tone={row.loaiHienThiGvcn === 'DANG_PHU_TRACH' ? 'neutral' : 'history'}>
                  {handoverLabel(row)}
                </Badge>
              )}
            </div>
          ),
        },
        {
          key: 'status',
          label: 'Trạng thái',
          render: row => (
            <Badge
              tone={
                row.trangThai === 'HOAN_TAT'
                  ? 'success'
                  : row.trangThai === 'CHUA_LAP'
                    ? 'neutral'
                    : 'warning'
              }
            >
              {minutesStatuses[row.trangThai]}
            </Badge>
          ),
        },
        {
          key: 'open',
          label: 'Biên bản',
          render: row => (
            <Button size="sm" onClick={() => onOpen(row.lichHopId)}>
              {row.duocSua ? 'Soạn biên bản' : 'Xem biên bản'}
            </Button>
          ),
        },
      ]}
    />
  );
}

export function ClassMinutesPage({ client }: FeaturePageProps) {
  const api = useMemo(() => classMinutesApi(client), [client]),
    initial = useRef(context());
  const [id, setId] = useState(initial.current.lichHop),
    [filters, setFilters] = useState<MinutesFilters>(initial.current.filters),
    [page, setPage] = useState(0),
    [data, setData] = useState<MinutesPage | null>(null),
    [rounds, setRounds] = useState<Record<string, string>>({}),
    [busy, setBusy] = useState(true),
    [error, setError] = useState(''),
    [denied, setDenied] = useState(false),
    [teacher, setTeacher] = useState(false),
    [retry, setRetry] = useState(0);
  const sequence = useRef(0),
    currentUrl = useRef(location.href);
  const [pickingRound, setPickingRound] = useState(false);
  const load = useCallback(
    async (signal?: AbortSignal) => {
      const seq = ++sequence.current;
      try {
        const result = await api.list(filters, page, signal);
        if (seq === sequence.current && !signal?.aborted) {
          setData(result);
          setDenied(false);
          setRounds(previous => ({
            ...previous,
            ...Object.fromEntries(result.items.map(row => [row.dotId, row.tenDot])),
          }));
          return result;
        }
        return null;
      } catch (failure) {
        if (seq === sequence.current && !signal?.aborted) {
          const status = (failure as { status?: number }).status;
          if (status === 401 || status === 403) {
            setData(null);
            setRounds({});
            setDenied(true);
          }
          setError(minutesError(failure));
        }
        throw failure;
      }
    },
    [api, filters, page]
  );
  useEffect(() => {
    const abort = new AbortController();
    setBusy(true);
    setData(null);
    setError('');
    void load(abort.signal)
      .catch(() => {})
      .finally(() => {
        if (!abort.signal.aborted) setBusy(false);
      });
    return () => abort.abort();
  }, [load, retry]);
  useEffect(() => {
    const abort = new AbortController();
    void mySchedulesApi(client)
      .permissions(abort.signal)
      .then(rights => {
        if (!abort.signal.aborted) setTeacher(rights.vaiTro === 'GVCN');
      })
      .catch(() => {});
    return () => abort.abort();
  }, [client]);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) {
        history.pushState(null, '', currentUrl.current);
        return;
      }
      currentUrl.current = location.href;
      const next = context();
      setId(next.lichHop);
      setFilters(next.filters);
      setPage(0);
    };
    window.addEventListener('popstate', pop, true);
    return () => window.removeEventListener('popstate', pop, true);
  }, []);
  function open(next: string | null) {
    if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) return;
    const url = new URL(location.href);
    if (next) url.searchParams.set('lichHop', next);
    else url.searchParams.delete('lichHop');
    history.pushState(null, '', url);
    currentUrl.current = url.href;
    setId(next);
  }
  function filter(next: MinutesFilters) {
    setFilters(next);
    setPage(0);
  }
  return (
    <div className={'shcn-dut page-stack ' + styles.page}>
      <header className="page-heading">
        <div>
          <p className="eyebrow">SINH HOẠT CHỦ NHIỆM</p>
          <h1>Biên bản cấp lớp</h1>
          <p>
            {id
              ? 'Xem nội dung, PDF và tiến độ ký của lớp.'
              : 'Lập và theo dõi biên bản các đợt sinh hoạt đã phát hành.'}
          </p>
        </div>
        {id && <Button onClick={() => open(null)}>Về danh sách biên bản</Button>}
      </header>
      {denied ? (
        <StateView state="forbidden" />
      ) : busy && !data ? (
        <StateView state="loading" />
      ) : id ? (
        <ClassMinutesEditor key={id} client={client} api={api} lichHopId={id} onRefreshList={load} />
      ) : (
        <Card title="Danh sách biên bản">
          <FilterBar className={styles.filters} onSubmit={event => event.preventDefault()}>
            <Select
              label="Đợt SHCN"
              value={filters.dotId ?? ''}
              disabled={busy}
              onChange={event => {
                if (event.target.value === 'browse') setPickingRound(true);
                else filter({ ...filters, dotId: event.target.value || undefined });
              }}
            >
              <option value="">Tất cả đợt</option>
              {filters.dotId && !rounds[filters.dotId] && (
                <option value={filters.dotId}>Đợt đang chọn</option>
              )}
              {Object.entries(rounds).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
              <option value="browse">Chọn đợt khác…</option>
            </Select>
            <Select
              label="Trạng thái"
              value={filters.trangThai ?? ''}
              disabled={busy}
              onChange={event =>
                filter({
                  ...filters,
                  trangThai: (event.target.value || undefined) as MinutesStatus | undefined,
                })
              }
            >
              <option value="">Tất cả trạng thái</option>
              {Object.entries(minutesStatuses).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </Select>
            <Button icon="refresh-cw" disabled={busy} onClick={() => setRetry(value => value + 1)}>
              Cập nhật danh sách
            </Button>
          </FilterBar>
          {(teacher || data?.items.some(row => !!row.loaiHienThiGvcn)) && (
            <div className={styles.chips} role="group" aria-label="Phạm vi biên bản GVCN">
              {Object.entries(scheduleModes).map(([key, label]) => (
                <Button
                  key={key}
                  size="sm"
                  variant={(filters.cheDo ?? 'TAT_CA') === key ? 'primary' : 'secondary'}
                  aria-pressed={(filters.cheDo ?? 'TAT_CA') === key}
                  disabled={busy}
                  onClick={() => filter({ ...filters, cheDo: key as ScheduleMode })}
                >
                  {label}
                </Button>
              ))}
            </div>
          )}
          {busy ? (
            <StateView state="loading" />
          ) : error ? (
            <StateView state="error" detail={error} onRetry={() => setRetry(value => value + 1)} />
          ) : (
            data && (
              <>
                {data.items.length ? (
                  <ClassMinutesTable items={data.items} onOpen={open} />
                ) : (
                  <StateView
                    state="empty"
                    title="Chưa có biên bản phù hợp"
                    detail="Thử chọn đợt hoặc trạng thái khác. Các lớp xuất hiện sau khi đợt được phát hành."
                  />
                )}
                <Pager
                  page={data.page}
                  size={data.size}
                  total={data.totalElements}
                  label="lớp"
                  onChange={setPage}
                />
              </>
            )
          )}
        </Card>
      )}
      <MinutesRoundPicker
        api={api}
        open={pickingRound}
        onClose={() => setPickingRound(false)}
        onChoose={(dotId, name) => {
          setRounds(previous => ({ ...previous, [dotId]: name }));
          filter({ ...filters, dotId });
          setPickingRound(false);
        }}
      />
    </div>
  );
}

export function MinutesDetailTabs({
  detail,
  value,
  onChange,
  content,
  pdf,
}: {
  detail: MinutesDetail;
  value?: string;
  onChange: (tab: string) => void;
  content: ReactNode;
  pdf: ReactNode;
}) {
  return (
    <Tabs
      label="Chi tiết biên bản cấp lớp"
      value={value ?? initialMinutesTab(detail)}
      onChange={onChange}
      items={[
        { id: 'content', label: 'Nội dung biên bản', content },
        { id: 'pdf', label: 'Xem PDF & Ký số', content: pdf },
      ]}
    />
  );
}

function ClassMinutesEditor({
  client,
  api,
  lichHopId,
  onRefreshList,
}: {
  client: AuthClient;
  api: ClassMinutesApi;
  lichHopId: string;
  onRefreshList: () => Promise<unknown>;
}) {
  const [detail, setDetail] = useState<MinutesDetail | null>(null),
    [draft, setDraft] = useState<MinutesDraft | null>(null),
    [reading, setReading] = useState(true),
    [writing, setWriting] = useState(false),
    [signingBusy, setSigningBusy] = useState(false),
    [dirty, setDirty] = useState(false),
    [pdfOutdated, setPdfOutdated] = useState(false),
    [error, setError] = useState(''),
    [message, setMessage] = useState(''),
    [errors, setErrors] = useState<Record<string, string>>({}),
    [blocked, setBlocked] = useState(false),
    [status, setStatus] = useState<number | undefined>(),
    [revision, setRevision] = useState(0);
  const [signingLocksForm, setSigningLocksForm] = useState(false);
  const [hasPdf, setHasPdf] = useState(false);
  const [tab, setTab] = useState('content'),
    [submitted, setSubmitted] = useState(false),
    initializedTab = useRef(false);
  const alive = useRef(true),
    latch = useRef(false),
    feedback = useRef<HTMLDivElement>(null),
    tabs = useRef<HTMLDivElement>(null),
    draftRef = useRef(draft),
    dirtyRef = useRef(false);
  draftRef.current = draft;
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  const accept = useCallback((value: MinutesDetail) => {
    setDetail(value);
    setDraft(minutesDraft(value));
    setDirty(false);
    setSubmitted(false);
    dirtyRef.current = false;
    if (!initializedTab.current) {
      setTab(initialMinutesTab(value));
      initializedTab.current = true;
    }
  }, []);
  const accessLost = useCallback((code: number) => {
    setStatus(code);
    setDetail(null);
    setDraft(null);
    setBlocked(true);
  }, []);
  const refresh = useCallback(async () => {
    const [value] = await Promise.all([api.detail(lichHopId), onRefreshList()]);
    if (alive.current) accept(value);
  }, [api, lichHopId, onRefreshList, accept]);
  useEffect(() => {
    const abort = new AbortController();
    setReading(true);
    setError('');
    setStatus(undefined);
    void api
      .detail(lichHopId, abort.signal)
      .then(value => {
        if (!abort.signal.aborted) {
          accept(value);
          setBlocked(false);
          setErrors({});
        }
      })
      .catch(failure => {
        if (!abort.signal.aborted) {
          setError(minutesError(failure));
          setStatus(failure.status);
          if ([401, 403, 404].includes(failure.status)) {
            setDetail(null);
            setDraft(null);
          }
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setReading(false);
      });
    return () => abort.abort();
  }, [api, lichHopId, revision, accept]);
  useEffect(() => {
    if (!dirty && !writing && !signingBusy) return;
    const leave = (event: Event) => {
      if (
        writing ||
        signingBusy ||
        !window.confirm('Biên bản có thay đổi chưa lưu. Rời trang và bỏ các thay đổi này?')
      )
        event.preventDefault();
    };
    const unload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('shcn-leave', leave);
    window.addEventListener('beforeunload', unload);
    return () => {
      window.removeEventListener('shcn-leave', leave);
      window.removeEventListener('beforeunload', unload);
    };
  }, [dirty, writing, signingBusy]);
  function change(value: MinutesDraft) {
    setDraft(value);
    setDirty(true);
    dirtyRef.current = true;
    setPdfOutdated(hasPdf);
    setMessage('');
    setErrors({});
  }
  function beforeRead() {
    if (dirtyRef.current && !window.confirm('Tải lại sẽ bỏ các thay đổi chưa lưu. Tiếp tục?')) return false;
    setPdfOutdated(false);
    return true;
  }
  function reload() {
    if (latch.current || signingBusy || !beforeRead()) return;
    setRevision(value => value + 1);
    setPdfOutdated(false);
    setMessage('');
  }
  async function save(preview: boolean) {
    if (
      latch.current ||
      signingBusy ||
      signingLocksForm ||
      blocked ||
      !detail ||
      !draftRef.current ||
      !canEditMinutes(detail)
    )
      return;
    const body = minutesDraft({ ...detail, ...draftRef.current }),
      validation = validateMinutes(detail, body, preview);
    setSubmitted(true);
    setErrors(validation);
    if (Object.keys(validation).length) {
      setError('Kiểm tra các trường được đánh dấu trước khi tiếp tục.');
      requestAnimationFrame(() => feedback.current?.scrollIntoView({ block: 'center', behavior: 'auto' }));
      return;
    }
    latch.current = true;
    setWriting(true);
    setError('');
    setMessage('');
    let saved = detail,
      accepted = false;
    try {
      if (dirty || !detail.id) {
        saved = await api.save(lichHopId, body);
        accepted = true;
        if (!alive.current) return;
        accept(saved);
      }
      if (preview) {
        if (!saved.id || !saved.version) throw new Error('Lưu biên bản trước khi tạo PDF.');
        await api.preview(saved.id, saved.version);
        accepted = true;
      }
      await refresh();
      if (!alive.current) return;
      if (preview) {
        setHasPdf(true);
        setPdfOutdated(false);
        setTab('pdf');
        setRevision(value => value + 1);
        requestAnimationFrame(() => {
          const button = tabs.current?.querySelector<HTMLButtonElement>('[role="tab"][aria-selected="true"]');
          button?.focus({ preventScroll: true });
          tabs.current?.scrollIntoView({ block: 'start', behavior: 'auto' });
        });
      }
      setMessage(
        preview ? 'Đã tạo PDF theo nội dung vừa lưu. Xem PDF rồi chọn vùng ký.' : 'Đã lưu nháp biên bản.'
      );
    } catch (failure) {
      if (!alive.current) return;
      const value = failure as { status?: number; code?: string };
      setErrors(minutesFieldErrors(failure));
      setError(
        accepted
          ? 'Yêu cầu đã được tiếp nhận. Tải lại trạng thái mới nhất để đối chiếu trước khi tiếp tục.'
          : minutesError(failure)
      );
      setStatus(value.status);
      setBlocked(
        accepted || !value.status || value.status >= 500 || [401, 403, 404, 409].includes(value.status)
      );
      if ([401, 403, 404].includes(value.status ?? 0)) {
        setDetail(null);
        setDraft(null);
      }
      requestAnimationFrame(() => feedback.current?.scrollIntoView({ block: 'center', behavior: 'auto' }));
    } finally {
      latch.current = false;
      if (alive.current) setWriting(false);
    }
  }
  if (status === 403 || status === 401) return <StateView state="forbidden" />;
  if (status === 404) return <StateView state="not_found" />;
  if (reading && !detail) return <StateView state="loading" />;
  if (!detail || !draft) return <StateView state="error" detail={error} onRetry={reload} />;
  const editable = canEditMinutes(detail),
    label = handoverLabel({ ...detail, tenGiaoVien: detail.thongTinChot.tenGiaoVien }),
    disabled = reading || writing || blocked || signingBusy;
  return (
    <div className={styles.stack}>
      <div className={styles.actions}>
        <Badge tone={detail.trangThai === 'HOAN_TAT' ? 'success' : 'neutral'}>
          {minutesStatuses[detail.trangThai]}
        </Badge>
        {dirty && <span>Chưa lưu thay đổi</span>}
      </div>
      {label && (
        <Banner tone={detail.loaiHienThiGvcn === 'DANG_PHU_TRACH' ? 'neutral' : 'history'} title={label} />
      )}
      <div ref={feedback} className={styles.feedback}>
        {error && (
          <Banner
            tone="danger"
            title="Chưa hoàn tất thao tác"
            action={
              <Button disabled={reading || writing || signingBusy} onClick={reload}>
                Tải lại trạng thái mới nhất
              </Button>
            }
          >
            {error}
          </Banner>
        )}
        {message && <Banner tone="success" title={message} />}
      </div>
      <div ref={tabs} className={styles.tabs}>
        <MinutesDetailTabs
          detail={detail}
          value={tab}
          onChange={setTab}
          content={
            <div className={styles.stack}>
              <MinutesFormPanel
                detail={detail}
                draft={draft}
                disabled={disabled || signingLocksForm}
                errors={errors}
                submitted={submitted}
                onChange={change}
              />
              {editable && (
                <div className={styles.actions}>
                  <Button
                    disabled={disabled || signingLocksForm}
                    loading={writing}
                    onClick={() => void save(false)}
                  >
                    Lưu nháp
                  </Button>
                  <Button
                    variant="primary"
                    disabled={disabled || signingLocksForm}
                    onClick={() => void save(true)}
                  >
                    {hasPdf && (pdfOutdated || dirty) ? 'Lưu & Tạo lại PDF' : 'Tạo & Xem trước PDF'}
                  </Button>
                </div>
              )}
            </div>
          }
          pdf={
            detail.id ? (
              <MinutesSigningPanel
                client={client}
                api={api}
                detail={detail}
                pdfOutdated={hasPdf && (pdfOutdated || dirty)}
                disabled={reading || writing || blocked}
                onRefresh={refresh}
                onBusyChange={setSigningBusy}
                onEditLockChange={setSigningLocksForm}
                onBeforeRead={beforeRead}
                onAccessLost={accessLost}
                onPdfAvailable={setHasPdf}
                onBackToContent={() => setTab('content')}
              />
            ) : (
              <Card title="PDF biên bản">
                <div className={styles.emptyPdf}>
                  <p>Hoàn tất nội dung rồi chọn Tạo &amp; Xem trước PDF để chuẩn bị ký số.</p>
                  <Button onClick={() => setTab('content')}>Về tab Nội dung biên bản</Button>
                </div>
              </Card>
            )
          }
        />
      </div>
    </div>
  );
}
