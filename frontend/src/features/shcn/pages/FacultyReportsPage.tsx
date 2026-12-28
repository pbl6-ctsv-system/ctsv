import { useShcnInitialAccess } from '../initialAccess';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import { facultyReportsApi, type FacultyReportsApi } from '../api/faculty-reports';
import type {
  CopySection,
  FacultyProgress,
  ReportAccess,
  ReportContent,
  ReportContext,
  ReportDetail,
  ReportOriginals,
  ReportRecommendation,
} from '../types/faculty-reports';
import {
  canCreateFacultyReport,
  copyReportRecommendation,
  reportDraft,
  reportError,
  reportPdfOutdated,
  reportPresented,
  reportRefreshConflict,
  reportStatuses,
  validateReportDraft,
} from '../model/faculty-reports.mjs';
import { FacultyProgressCard } from '../components/faculty-reports/FacultyProgressCard';
import {
  FacultyReportContextPicker,
  FacultyReportReadView,
  FacultyReportSelectionState,
} from '../components/faculty-reports/FacultyReportViews';
import { FacultyReportEditor } from '../components/faculty-reports/FacultyReportEditor';
import { FacultyRecommendationsPicker } from '../components/faculty-reports/FacultyRecommendationsPicker';
import { FacultyReportSigningPanel } from '../components/faculty-reports/FacultyReportSigningPanel';
import { Badge, Banner, Button, Card, StateView, Tabs } from '../ui';
import styles from './FacultyReports.module.css';

export { FacultyReportContextPicker, FacultyReportReadView, FacultyReportSelectionState };

export function FacultyReportsPage({ client }: FeaturePageProps) {
  const takeInitial = useShcnInitialAccess();
  const api = useMemo(() => facultyReportsApi(client), [client]);
  const [access, setAccess] = useState<ReportAccess | null>(null),
    [contexts, setContexts] = useState<ReportContext[]>([]),
    [faculty, setFaculty] = useState(''),
    [dotId, setDotId] = useState(''),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [status, setStatus] = useState<number | undefined>(),
    [revision, setRevision] = useState(0);
  const locationRef = useRef(typeof location === 'undefined' ? '' : location.href);
  useEffect(() => {
    const abort = new AbortController();
    setLoading(true);
    setError('');
    setStatus(undefined);
    setAccess(null);
    setContexts([]);
    void (async () => {
      const rights = await api.access(abort.signal, takeInitial()?.reports);
      if (abort.signal.aborted) return;
      setAccess(rights);
      if (!rights.read) return;
      const choices = await api.contexts(abort.signal);
      if (abort.signal.aborted) return;
      const params = new URLSearchParams(location.search),
        id = params.get('id');
      let selected: ReportContext | undefined;
      if (id) selected = await api.findContext(id, choices, abort.signal);
      if (abort.signal.aborted) return;
      setContexts(choices);
      const faculties = [...new Set(choices.map(c => c.maKhoa))];
      const nextFaculty =
        selected?.maKhoa ??
        (faculties.includes(params.get('maKhoa') ?? '')
          ? params.get('maKhoa')!
          : faculties.length === 1
            ? faculties[0]
            : '');
      const rounds = choices.filter(c => c.maKhoa === nextFaculty),
        requested = params.get('dotId');
      setFaculty(nextFaculty);
      setDotId(
        selected?.dotId ??
          (rounds.some(c => c.dotId === requested) ? requested! : rounds.length === 1 ? rounds[0].dotId : '')
      );
    })()
      .catch(failure => {
        if (!abort.signal.aborted) {
          setError(reportError(failure));
          setStatus(failure.status);
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, takeInitial, revision]);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) {
        history.pushState(null, '', locationRef.current);
        return;
      }
      locationRef.current = location.href;
      setRevision(v => v + 1);
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, []);
  function choose(nextFaculty: string, nextDot: string) {
    if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) return;
    setFaculty(nextFaculty);
    setDotId(nextDot);
    const url = new URL(location.href);
    url.searchParams.delete('id');
    if (nextFaculty) url.searchParams.set('maKhoa', nextFaculty);
    else url.searchParams.delete('maKhoa');
    if (nextDot) url.searchParams.set('dotId', nextDot);
    else url.searchParams.delete('dotId');
    history.pushState(null, '', url);
    locationRef.current = url.href;
  }
  const context = contexts.find(c => c.maKhoa === faculty && c.dotId === dotId);
  return (
    <div className="shcn-dut page-stack">
      <header className={styles.heading}>
        <div>
          <h1>Báo cáo tổng hợp Khoa</h1>
          <p>
            {access && !access.canPrepare && !access.canSignTruongKhoa
              ? 'Xem PDF báo cáo các Khoa đã gửi về Phòng Công tác Sinh viên.'
              : 'Theo dõi biên bản lớp, tổng hợp nội dung và ký gửi CTSV.'}
          </p>
        </div>
      </header>
      {loading ? (
        <StateView state="loading" />
      ) : error ? (
        <StateView
          state={status === 401 || status === 403 ? 'forbidden' : status === 404 ? 'not_found' : 'error'}
          detail={error}
          onRetry={() => setRevision(v => v + 1)}
        />
      ) : !access?.read ? (
        <StateView state="forbidden" />
      ) : !contexts.length ? (
        access.canPrepare ? (
          <StateView
            state="empty"
            title="Chưa có đợt SHCN trong phạm vi Khoa"
            detail="Đợt sẽ xuất hiện khi đã phát hành lịch đến các lớp của Khoa."
          />
        ) : (
          <FacultyReportReadView detail={null} pdf={null} />
        )
      ) : (
        <>
          <Card aria-label="Đợt báo cáo">
            <div className={styles.body}>
              <FacultyReportContextPicker
                contexts={contexts}
                faculty={faculty}
                dotId={dotId}
                onChange={choose}
              />
            </div>
          </Card>
          {context ? (
            <FacultyReportWorkspace
              key={JSON.stringify([context.dotId, context.maKhoa])}
              client={client}
              api={api}
              context={context}
              access={access}
            />
          ) : (
            <FacultyReportSelectionState faculty={faculty} />
          )}
        </>
      )}
    </div>
  );
}

type Snapshot = {
  progress: FacultyProgress | null;
  detail: ReportDetail | null;
  originals: ReportOriginals | null;
};
export function facultyReportWorkspaceAccess(
  access: ReportAccess,
  progress: FacultyProgress | null,
  detail: ReportDetail | null
): ReportAccess {
  // Progress without a report is readable only by its preparer. Existing drafts also carry backend duocSua evidence.
  const canPrepare =
    access.canPrepare &&
    progress !== null &&
    (!detail || detail.duocSua === true || detail.trangThai === 'CHO_THU_KY_KHOA_KY');
  return { ...access, canPrepare };
}
function FacultyReportWorkspace({
  client,
  api,
  context,
  access,
}: {
  client: FeaturePageProps['client'];
  api: FacultyReportsApi;
  context: ReportContext;
  access: ReportAccess;
}) {
  const [progress, setProgress] = useState<FacultyProgress | null>(null),
    [detail, setDetail] = useState<ReportDetail | null>(null),
    [draft, setDraft] = useState<ReportContent | null>(null),
    [originals, setOriginals] = useState<ReportOriginals | null>(null),
    [copiedIds, setCopiedIds] = useState<Set<string>>(() => new Set());
  const [reading, setReading] = useState(true),
    [writing, setWriting] = useState(false),
    [signingBusy, setSigningBusy] = useState(false),
    [signingLocks, setSigningLocks] = useState(false),
    [blocked, setBlocked] = useState(false),
    [status, setStatus] = useState<number | undefined>(),
    [error, setError] = useState(''),
    [message, setMessage] = useState(''),
    [errors, setErrors] = useState<Record<string, string>>({}),
    [outdated, setOutdated] = useState(false),
    [hasPdf, setHasPdf] = useState(false),
    [tab, setTab] = useState(access.canPrepare ? 'content' : 'pdf');
  const [signingRevision, setSigningRevision] = useState(0);
  const feedback = useRef<HTMLDivElement>(null),
    alive = useRef(true),
    latch = useRef(false),
    reader = useRef<AbortController | null>(null),
    firstTab = useRef(true);
  const textDirty = !!detail && !!draft && reportPdfOutdated(detail.mucIiNoiDung, draft);
  const scopedAccess = facultyReportWorkspaceAccess(access, progress, detail);
  const latest = useRef({ detail, draft, textDirty });
  latest.current = { detail, draft, textDirty };
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      reader.current?.abort();
    };
  }, []);
  const readSnapshot = useCallback(
    async (signal?: AbortSignal): Promise<Snapshot> => {
      const [p, loaded] = await Promise.all([
        access.canPrepare
          ? api.progress(context.dotId, context.maKhoa, signal).catch(failure => {
              if (failure.status === 404) return null;
              throw failure;
            })
          : Promise.resolve(null),
        api.detail(context.dotId, context.maKhoa, signal).catch(failure => {
          if (failure.status === 404) return null;
          throw failure;
        }),
      ]);
      const row = !access.canPrepare && !reportPresented(loaded) ? null : loaded;
      const recommendations = row ? await api.originals(row.id, signal) : null;
      if (row && recommendations?.version !== row.version)
        throw Object.assign(new Error(), { status: 409, code: 'VERSION_CONFLICT' });
      return { progress: p, detail: row, originals: recommendations };
    },
    [api, context, access.canPrepare]
  );
  const apply = useCallback(
    (value: Snapshot, preserve: boolean) => {
      setProgress(value.progress);
      setDetail(value.detail);
      setOriginals(value.originals);
      if (!preserve || !latest.current.textDirty)
        setDraft(value.detail ? (reportDraft(value.detail) as ReportContent) : null);
      if (!preserve) setCopiedIds(new Set());
      if (firstTab.current && value.detail) {
        setTab(
          access.canPrepare && value.detail.duocSua && value.detail.trangThai === 'DANG_SOAN'
            ? 'content'
            : 'pdf'
        );
        firstTab.current = false;
      }
    },
    [access.canPrepare]
  );
  const refresh = useCallback(async () => {
    const value = await readSnapshot();
    if (!alive.current) return;
    const old = latest.current;
    if (reportRefreshConflict(old, value)) {
      const failure = Object.assign(new Error(), { status: 409, code: 'VERSION_CONFLICT' });
      setBlocked(true);
      setStatus(409);
      setError(reportError(failure));
      throw failure;
    }
    apply(value, true);
  }, [readSnapshot, apply]);
  useEffect(() => {
    const abort = new AbortController();
    reader.current = abort;
    void readSnapshot(abort.signal)
      .then(value => {
        if (!abort.signal.aborted) apply(value, false);
      })
      .catch(failure => {
        if (!abort.signal.aborted) {
          setError(reportError(failure));
          setStatus(failure.status);
          setBlocked(true);
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setReading(false);
      });
    return () => abort.abort();
  }, [readSnapshot, apply]);
  useEffect(() => {
    if (!textDirty && !writing && !signingBusy) return;
    const leave = (event: Event) => {
      if (
        writing ||
        signingBusy ||
        !window.confirm('Báo cáo có thay đổi chưa lưu. Rời trang và bỏ các thay đổi này?')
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
  }, [textDirty, writing, signingBusy]);
  useEffect(() => {
    if (error)
      requestAnimationFrame(() => feedback.current?.scrollIntoView({ block: 'center', behavior: 'auto' }));
  }, [error]);
  function rootSaved(row: ReportDetail) {
    latest.current = {
      ...latest.current,
      detail: row,
      draft: reportDraft(row) as ReportContent,
      textDirty: false,
    };
    setDetail(row);
    setDraft(reportDraft(row) as ReportContent);
  }
  async function reload() {
    if (latch.current || signingBusy) return;
    if (textDirty && !window.confirm('Tải lại sẽ bỏ các thay đổi chưa lưu. Tiếp tục?')) return;
    reader.current?.abort();
    const abort = new AbortController();
    reader.current = abort;
    setReading(true);
    setError('');
    try {
      const value = await readSnapshot(abort.signal);
      if (alive.current && !abort.signal.aborted) {
        latest.current = {
          detail: value.detail,
          draft: value.detail ? (reportDraft(value.detail) as ReportContent) : null,
          textDirty: false,
        };
        apply(value, false);
        setBlocked(false);
        setStatus(undefined);
        setOutdated(false);
        setSigningRevision(v => v + 1);
        setMessage('Đã đọc lại trạng thái mới nhất.');
      }
    } catch (failure) {
      if (alive.current && !abort.signal.aborted) {
        setError(reportError(failure));
        setStatus((failure as { status?: number }).status);
      }
    } finally {
      if (alive.current && !abort.signal.aborted) setReading(false);
    }
  }
  async function command(action: () => Promise<void>) {
    if (latch.current || signingBusy || blocked) return;
    latch.current = true;
    setWriting(true);
    setError('');
    setMessage('');
    try {
      await action();
    } catch (failure) {
      if (alive.current) {
        const e = failure as { status?: number };
        setError(reportError(failure));
        setStatus(e.status);
        setBlocked(!e.status || e.status >= 500 || [401, 403, 404, 409].includes(e.status));
      }
    } finally {
      latch.current = false;
      if (alive.current) setWriting(false);
    }
  }
  async function create() {
    if (!progress || !canCreateFacultyReport(progress, scopedAccess)) return;
    await command(async () => {
      const row = await api.create(context.dotId, context.maKhoa);
      if (!alive.current) return;
      rootSaved(row);
      try {
        await refresh();
      } catch {
        setBlocked(true);
        throw new Error('Yêu cầu đã được tiếp nhận. Tải lại trạng thái mới nhất trước khi tiếp tục.');
      }
      setMessage('Đã khởi tạo báo cáo tổng hợp Khoa.');
    });
  }
  function change(value: ReportContent, clearMessage = true) {
    if (writing || signingBusy || blocked || signingLocks) return;
    setDraft(value);
    setOutdated(true);
    setErrors({});
    if (clearMessage) setMessage('');
  }
  function copy(row: ReportRecommendation, target: CopySection) {
    if (
      !draft ||
      !detail?.duocSua ||
      !scopedAccess.canPrepare ||
      writing ||
      signingBusy ||
      blocked ||
      signingLocks
    )
      return;
    change(copyReportRecommendation(draft, row, target), false);
    setCopiedIds(current => new Set(current).add(row.kienNghiId));
  }
  async function save(preview: boolean) {
    if (!detail || !draft || !detail.duocSua || !scopedAccess.canPrepare || signingLocks) return;
    if (preview) {
      const validation = validateReportDraft(draft);
      setErrors(validation);
      if (Object.keys(validation).length) {
        setError('Nhập nội dung bắt buộc ở tiểu mục 1 và 6 trước khi tạo PDF.');
        setTab('content');
        return;
      }
    }
    await command(async () => {
      let row = detail;
      if (textDirty) {
        row = await api.save(row.id, row.version, draft);
        if (!alive.current) return;
        rootSaved(row);
      }
      if (preview) {
        const result = await api.preview(row.id, row.version);
        if (!alive.current) return;
        row = { ...row, version: result.version };
        rootSaved(row);
        setHasPdf(true);
        setOutdated(false);
        setTab('pdf');
      }
      try {
        await refresh();
      } catch {
        setBlocked(true);
        throw new Error('Yêu cầu đã được tiếp nhận. Tải lại trạng thái mới nhất để đối chiếu.');
      }
      if (alive.current)
        setMessage(
          preview ? 'Đã tạo PDF theo nội dung vừa lưu. Xem PDF rồi chọn vùng ký.' : 'Đã lưu nháp báo cáo.'
        );
    });
  }
  const accessLost = useCallback((code: number) => {
    setStatus(code);
    setBlocked(true);
    setDetail(null);
    setDraft(null);
  }, []);
  if (status === 401 || status === 403) return <StateView state="forbidden" detail={error} />;
  if (status === 404)
    return scopedAccess.canPrepare ? (
      <StateView state="not_found" detail={error} onRetry={() => void reload()} />
    ) : (
      <FacultyReportReadView detail={null} pdf={null} />
    );
  if (reading && !progress) return <StateView state="loading" />;
  const editable = !!detail && scopedAccess.canPrepare && detail.duocSua && detail.trangThai === 'DANG_SOAN',
    disabled = reading || writing || signingBusy || blocked;
  const rows = originals?.items ?? [];
  if (!scopedAccess.canPrepare)
    return (
      <div className={styles.stack}>
        <div ref={feedback} className={styles.feedback}>
          {error && (
            <Banner
              tone="danger"
              title="Chưa hoàn tất thao tác"
              action={
                <Button disabled={reading || signingBusy} onClick={() => void reload()}>
                  Tải lại trạng thái mới nhất
                </Button>
              }
            >
              {error}
            </Banner>
          )}
        </div>
        <FacultyReportReadView
          detail={detail}
          pdf={
            detail && (
              <FacultyReportSigningPanel
                client={client}
                api={api}
                detail={detail}
                access={scopedAccess}
                pdfOutdated={false}
                pendingChanges={false}
                disabled={reading || blocked}
                resetRevision={signingRevision}
                totalCount={rows.length}
                onRefresh={refresh}
                onBusyChange={setSigningBusy}
                onEditLockChange={setSigningLocks}
                onAccessLost={accessLost}
                onPdfAvailable={setHasPdf}
                onBackToContent={() => {}}
              />
            )
          }
        />
      </div>
    );
  return (
    <div className={styles.stack}>
      <div ref={feedback} className={styles.feedback}>
        {error && (
          <Banner
            tone="danger"
            title="Chưa hoàn tất thao tác"
            action={
              <Button disabled={reading || writing || signingBusy} onClick={() => void reload()}>
                Tải lại trạng thái mới nhất
              </Button>
            }
          >
            {error}
          </Banner>
        )}
        {message && <Banner tone="success" title={message} />}
      </div>
      {progress && !detail && (
        <FacultyProgressCard
          progress={progress}
          access={scopedAccess}
          busy={writing}
          disabled={disabled}
          onCreate={() => void create()}
        />
      )}
      {detail && draft && originals && (
        <>
          <div className={styles.actions}>
            <Badge tone={detail.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? 'success' : 'neutral'}>
              {reportStatuses[detail.trangThai]}
            </Badge>
            {progress && (
              <FacultyProgressCard progress={progress} access={scopedAccess} hasReport onCreate={() => {}} />
            )}
            {textDirty && <span>Chưa lưu thay đổi</span>}
            {detail.ngayGuiCtsv && (
              <span>
                Gửi CTSV lúc {new Date(detail.ngayGuiCtsv).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}
              </span>
            )}
          </div>
          <div className={styles.tabs}>
            <Tabs
              label="Báo cáo tổng hợp Khoa"
              value={tab}
              onChange={setTab}
              items={[
                {
                  id: 'content',
                  label: 'Nội dung báo cáo',
                  content: (
                    <div className={styles.stack}>
                      <FacultyReportEditor
                        detail={detail}
                        draft={draft}
                        readOnly={!editable}
                        disabled={disabled || signingLocks}
                        errors={errors}
                        onChange={change}
                        recommendations={
                          <FacultyRecommendationsPicker
                            items={rows}
                            readOnly={!editable}
                            disabled={disabled || signingLocks}
                            copiedIds={copiedIds}
                            onCopy={copy}
                          />
                        }
                      />
                      {editable && (
                        <div className={styles.actions}>
                          <Button
                            disabled={disabled || signingLocks || !textDirty}
                            loading={writing}
                            onClick={() => void save(false)}
                          >
                            Lưu nháp
                          </Button>
                          {scopedAccess.canSignThuKy && (
                            <Button
                              variant="primary"
                              disabled={disabled || signingLocks}
                              onClick={() => void save(true)}
                            >
                              {hasPdf && outdated ? 'Lưu & Tạo lại PDF' : 'Tạo & Xem trước PDF'}
                            </Button>
                          )}
                        </div>
                      )}
                    </div>
                  ),
                },
                {
                  id: 'pdf',
                  label: 'PDF & Ký số',
                  content: (
                    <FacultyReportSigningPanel
                      client={client}
                      api={api}
                      detail={detail}
                      access={scopedAccess}
                      pdfOutdated={hasPdf && outdated}
                      pendingChanges={
                        textDirty || Object.keys(validateReportDraft(detail.mucIiNoiDung)).length > 0
                      }
                      disabled={reading || writing || blocked}
                      resetRevision={signingRevision}
                      totalCount={rows.length}
                      onRefresh={refresh}
                      onBusyChange={setSigningBusy}
                      onEditLockChange={setSigningLocks}
                      onAccessLost={accessLost}
                      onPdfAvailable={setHasPdf}
                      onBackToContent={() => setTab('content')}
                    />
                  ),
                },
              ]}
            />
          </div>
        </>
      )}
    </div>
  );
}
