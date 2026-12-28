import { useCallback, useEffect, useRef, useState } from 'react';
import type { FeaturePageProps } from '../../../../shared/types/module';
import { PdfViewer } from '../../../../shared/ui/pdf';
import { type RecommendationsApi } from '../../api/recommendations';
import type {
  FacultyReceipt,
  ProcessingUnit,
  Recommendation,
  RecommendationAccess,
  RecommendationFilters,
  RecommendationPage,
  ReceiptProgress,
} from '../../types/recommendations';
import {
  canAssign,
  canMerge,
  inlineAssignmentBody,
  recommendationError,
  recommendationSnapshot,
  recommendationStatuses,
  selectionRows,
} from '../../model/recommendations.mjs';
import { FacultyReportInboxTab } from './FacultyReportInboxTab';
import { RecommendationsTable } from './RecommendationsTable';
import { BulkAssignUnitsDialog } from './BulkAssignUnitsDialog';
import { MergeRecommendationsDialog } from './MergeRecommendationsDialog';
import { UnmergeRecommendationDialog } from './UnmergeRecommendationDialog';
import { ProcessingUnitFilter } from './ProcessingUnitFilter';
import { Banner, Button, Card, Input, Pager, Select, StateView, Tabs } from '../../ui';
import styles from '../../pages/Recommendations.module.css';

type Dialog = { kind: 'assign' | 'merge' | 'edit' | 'unmerge'; rows: Recommendation[]; snapshot: string };

export function RecommendationWorkspace({
  api,
  client,
  dot,
  units,
  access,
  onBusy,
  onAccessLost,
}: {
  api: RecommendationsApi;
  client: FeaturePageProps['client'];
  dot: string;
  units: ProcessingUnit[];
  access: RecommendationAccess;
  onBusy: (v: boolean) => void;
  onAccessLost: () => void;
}) {
  const [tab, setTab] = useState('receipts'),
    [filters, setFilters] = useState<RecommendationFilters>({}),
    [draft, setDraft] = useState<RecommendationFilters>({}),
    [catalog, setCatalog] = useState(units),
    [inlineId, setInlineId] = useState<string | null>(null),
    [page, setPage] = useState(0),
    [progress, setProgress] = useState<ReceiptProgress | null>(null),
    [data, setData] = useState<RecommendationPage | null>(null),
    [loading, setLoading] = useState(true),
    [loadError, setLoadError] = useState(''),
    [selected, setSelected] = useState<string[]>([]),
    [dialog, setDialog] = useState<Dialog | null>(null),
    [codes, setCodes] = useState<string[]>([]),
    [text, setText] = useState(''),
    [busy, setBusy] = useState(false),
    [operationError, setOperationError] = useState(''),
    [notice, setNotice] = useState(''),
    [pdf, setPdf] = useState<FacultyReceipt | null>(null),
    [revision, setRevision] = useState(0);
  const latch = useRef(false),
    alive = useRef(true),
    feedback = useRef<HTMLDivElement>(null),
    pdfRef = useRef<HTMLDivElement>(null),
    epoch = useRef(0);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      onBusy(false);
    };
  }, [onBusy]);
  const refresh = useCallback(() => setRevision(v => v + 1), []);
  async function readWorkspace(signal?: AbortSignal) {
    const current = ++epoch.current;
    setLoading(true);
    setLoadError('');
    try {
      const [receipt, list] = await Promise.all([
        api.progress(dot, signal),
        api.list(dot, filters, page, signal),
      ]);
      if (!alive.current || signal?.aborted || epoch.current !== current) throw new Error('Read superseded');
      setProgress(receipt);
      setData(list);
      if (page > 0 && !list.items.length && Number(list.totalElements) > 0)
        setPage(Math.max(0, list.totalPages - 1));
      return list.items;
    } catch (e) {
      if (alive.current && !signal?.aborted && epoch.current === current) {
        setLoadError(recommendationError(e));
        if ([401, 403].includes((e as { status: number }).status)) onAccessLost();
      }
      throw e;
    } finally {
      if (alive.current && !signal?.aborted && epoch.current === current) setLoading(false);
    }
  }
  useEffect(() => {
    const abort = new AbortController();
    setSelected([]);
    setPdf(null);
    void readWorkspace(abort.signal).catch(() => {});
    return () => abort.abort();
  }, [api, dot, filters, page, revision]);
  useEffect(() => {
    onBusy(busy);
    const guard = (e: Event) => e.preventDefault();
    if (busy || dialog || inlineId) window.addEventListener('shcn-leave', guard);
    return () => window.removeEventListener('shcn-leave', guard);
  }, [busy, dialog, inlineId, onBusy]);
  useEffect(() => {
    if (notice || operationError) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [notice, operationError]);
  useEffect(() => {
    if (pdf) pdfRef.current?.scrollIntoView({ block: 'start', behavior: 'instant' });
  }, [pdf]);
  const rows = data?.items ?? [],
    chosen = selectionRows(rows, selected),
    disabled = busy || loading || !!loadError,
    controlsDisabled = disabled || !!inlineId;
  const currentRows = dialog
    ? selectionRows(
        rows,
        dialog.rows.map(r => r.id)
      )
    : [];
  const valid =
    !!dialog &&
    !loading &&
    !loadError &&
    access.canManage &&
    recommendationSnapshot(currentRows) === dialog.snapshot;
  function open(kind: Dialog['kind'], items: Recommendation[]) {
    setInlineId(null);
    setOperationError('');
    setNotice('');
    setText(kind === 'edit' ? items[0].noiDung : '');
    setCodes(
      kind === 'assign'
        ? items[0].dsMaDonVi.filter(
            code => catalog.some(u => u.ma === code) && items.every(r => r.dsMaDonVi.includes(code))
          )
        : []
    );
    setDialog({ kind, rows: items, snapshot: recommendationSnapshot(items) });
  }
  async function assignInline(row: Recommendation, value: string[], snapshot: string) {
    if (latch.current) throw Object.assign(new Error('Operation pending'), { status: 409 });
    const current = rows.find(item => item.id === row.id),
      body = inlineAssignmentBody(current, value, catalog, access, snapshot);
    latch.current = true;
    setBusy(true);
    setNotice('');
    setOperationError('');
    let accepted = false;
    try {
      await api.assign(dot, body.kienNghiIds, body.dsMaDonVi);
      accepted = true;
      await readWorkspace();
      if (alive.current) setNotice(value.length ? 'Đã cập nhật đơn vị xử lý.' : 'Đã gỡ gán đơn vị.');
    } catch (error) {
      const status = (error as { status?: number }).status;
      if (status === 401 || status === 403) onAccessLost();
      // Keep the editing row/draft stable on a failed write. Unknown outcomes and conflicts
      // require the explicit read action; never replay the write or remove the row via filters.
      throw Object.assign(new Error('Assignment failed'), {
        status,
        code: (error as { code?: string }).code,
        accepted,
      });
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function readInline(id: string) {
    if (latch.current) throw Object.assign(new Error('Operation pending'), { status: 409 });
    latch.current = true;
    setBusy(true);
    try {
      const rights = await api.access();
      if (!rights.canManage) {
        onAccessLost();
        throw Object.assign(new Error('Access changed'), { status: 403 });
      }
      setCatalog(rights.units);
      const fresh = await readWorkspace(),
        row = fresh.find(item => item.id === id);
      if (!row)
        setOperationError(
          'Kiến nghị không còn trong danh sách đang lọc. Kiểm tra bộ lọc hoặc bản tổng hợp trước khi tiếp tục.'
        );
      return row ?? null;
    } catch (error) {
      if ([401, 403].includes((error as { status: number }).status)) onAccessLost();
      throw error;
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function save() {
    if (latch.current || !dialog || !valid) return;
    latch.current = true;
    setBusy(true);
    setOperationError('');
    const current = dialog;
    try {
      const ids = current.rows.map(r => r.id);
      if (current.kind === 'assign') await api.assign(dot, ids, codes);
      else if (current.kind === 'merge') await api.merge(dot, ids, text, codes);
      else if (current.kind === 'edit') await api.edit(dot, ids[0], text);
      else await api.unmerge(dot, ids[0]);
      await readWorkspace();
      if (!alive.current) return;
      setDialog(null);
      setSelected([]);
      setNotice(
        current.kind === 'assign'
          ? codes.length
            ? 'Đã gán đơn vị cho các kiến nghị đã chọn.'
            : 'Đã gỡ gán đơn vị.'
          : current.kind === 'merge'
            ? 'Đã gộp kiến nghị.'
            : current.kind === 'edit'
              ? 'Đã lưu nội dung tổng hợp.'
              : 'Đã tách gộp; kiến nghị gốc trở về Chưa phân loại.'
      );
    } catch (e) {
      if (!alive.current) return;
      const failure = e as { status?: number };
      setOperationError(recommendationError(e));
      refresh();
      if (failure.status === 401 || failure.status === 403) onAccessLost();
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function download() {
    if (latch.current || !access.canExport) return;
    latch.current = true;
    setBusy(true);
    setOperationError('');
    setNotice('');
    try {
      const blob = await api.export(dot, filters);
      if (!alive.current) return;
      const url = URL.createObjectURL(blob),
        link = document.createElement('a');
      link.href = url;
      link.download = `kien-nghi-dot-${dot}${filters.maDonVi ? '-don-vi-' + filters.maDonVi : ''}.xlsx`;
      document.body.append(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      setNotice('Đã tải file Excel kiến nghị.');
    } catch (e) {
      if (alive.current) {
        setOperationError(recommendationError(e));
        if ([401, 403].includes((e as { status: number }).status)) onAccessLost();
      }
    } finally {
      latch.current = false;
      if (alive.current) setBusy(false);
    }
  }
  const unitName = catalog.find(u => u.ma === filters.maDonVi)?.ten ?? filters.maDonVi;
  const classification = (
    <div className={styles.stack}>
      <form
        className={styles.filters}
        aria-label="Bộ lọc kiến nghị"
        onSubmit={e => {
          e.preventDefault();
          if (controlsDisabled) return;
          setSelected([]);
          setPage(0);
          setFilters({ ...draft, q: draft.q?.trim() });
        }}
      >
        <Select
          label="Trạng thái phân loại"
          value={draft.trangThaiPhanLoai ?? ''}
          disabled={controlsDisabled}
          onChange={e => setDraft({ ...draft, trangThaiPhanLoai: e.target.value })}
        >
          <option value="">Tất cả trạng thái</option>
          {Object.entries(recommendationStatuses).map(([key, label]) => (
            <option key={key} value={key}>
              {String(label)}
            </option>
          ))}
        </Select>
        <Select
          label="Khoa nguồn"
          value={draft.maKhoa ?? ''}
          disabled={controlsDisabled}
          onChange={e => setDraft({ ...draft, maKhoa: e.target.value })}
        >
          <option value="">Tất cả Khoa</option>
          {progress?.items.map(r => (
            <option key={r.maKhoa} value={r.maKhoa}>
              {r.tenKhoa}
            </option>
          ))}
        </Select>
        <ProcessingUnitFilter
          units={catalog}
          value={draft.maDonVi ?? ''}
          disabled={controlsDisabled}
          onChange={maDonVi => setDraft({ ...draft, maDonVi })}
        />
        <Input
          label="Từ khóa kiến nghị"
          maxLength={200}
          value={draft.q ?? ''}
          disabled={controlsDisabled}
          onChange={e => setDraft({ ...draft, q: e.target.value })}
        />
        <div className={`${styles.actions} ${styles.filterActions}`}>
          <Button type="submit" variant="primary" disabled={controlsDisabled}>
            Lọc kiến nghị
          </Button>
          <Button
            disabled={controlsDisabled}
            onClick={() => {
              setDraft({});
              setFilters({});
              setPage(0);
              setSelected([]);
            }}
          >
            Xóa bộ lọc
          </Button>
        </div>
      </form>
      <div className={styles.actions}>
        <Button
          icon="download"
          disabled={controlsDisabled || !access.canExport}
          onClick={() => void download()}
        >
          {filters.maDonVi ? 'Xuất Excel: ' + unitName : 'Xuất Excel toàn đợt'}
        </Button>
        {!access.canExport && <small>Bạn chưa có quyền xuất Excel.</small>}
        <small>Xuất theo đơn vị đang áp dụng; các bộ lọc khác chỉ dùng cho danh sách.</small>
      </div>
      {selected.length > 0 && (
        <div
          className={`${styles.selection} ${styles.actions}`}
          role="region"
          aria-label="Thao tác với kiến nghị đã chọn"
        >
          <strong>Đã chọn {chosen.length} kiến nghị</strong>
          <Button
            disabled={controlsDisabled || !canAssign(chosen, access)}
            onClick={() => open('assign', chosen)}
          >
            Gán đơn vị
          </Button>
          <span
            title={!canMerge(chosen, access) ? 'Chỉ chọn các kiến nghị gốc chưa gộp để gộp trùng' : undefined}
          >
            <Button
              disabled={controlsDisabled || !canMerge(chosen, access)}
              onClick={() => open('merge', chosen)}
            >
              Gộp kiến nghị
            </Button>
          </span>
          <Button disabled={controlsDisabled} onClick={() => setSelected([])}>
            Bỏ chọn
          </Button>
        </div>
      )}
      {!rows.length ? (
        <StateView
          state="empty"
          title="Chưa có kiến nghị phù hợp"
          detail="Kiến nghị được tiếp nhận sau khi Khoa ký gửi báo cáo. Thử thay đổi bộ lọc nếu cần."
        />
      ) : (
        <RecommendationsTable
          rows={rows}
          selected={selected}
          access={access}
          busy={disabled}
          assignmentBusy={busy || loading}
          units={catalog}
          activeAssignmentId={inlineId}
          onOpenAssignment={row => {
            setNotice('');
            setOperationError('');
            setInlineId(row.id);
          }}
          onCloseAssignment={() => setInlineId(null)}
          onAssign={assignInline}
          onReadAssignment={readInline}
          onSelect={setSelected}
          onEdit={row => open('edit', [row])}
          onUnmerge={row => open('unmerge', [row])}
        />
      )}
      {data && (
        <Pager
          page={page}
          total={Number(data.totalElements)}
          label="kiến nghị"
          disabled={controlsDisabled}
          onChange={value => {
            setSelected([]);
            setPage(value);
          }}
        />
      )}
    </div>
  );
  return (
    <Card>
      <div className={`${styles.body} ${styles.stack}`}>
        <div ref={feedback} className={styles.feedback}>
          {operationError && !dialog && (
            <Banner tone="danger" title="Chưa hoàn tất thao tác">
              {operationError}
            </Banner>
          )}
          {notice && <Banner title={notice} tone="success" />}
        </div>
        <div className={styles.actions}>
          <Button icon="refresh-cw" disabled={busy || !!inlineId} onClick={refresh}>
            Cập nhật dữ liệu
          </Button>
          {loading && progress && <span role="status">Đang cập nhật dữ liệu…</span>}
        </div>
        {loadError && progress && (
          <Banner tone="danger" title="Chưa đọc lại được dữ liệu">
            {loadError}{' '}
            <Button disabled={busy} onClick={refresh}>
              Tải lại dữ liệu
            </Button>
          </Banner>
        )}
        {!progress ? (
          loading ? (
            <StateView state="loading" />
          ) : (
            <StateView state="error" detail={loadError} onRetry={refresh} />
          )
        ) : (
          <Tabs
            label="Tiếp nhận và phân loại"
            value={tab}
            onChange={value => {
              if (!busy && !inlineId) setTab(value);
            }}
            items={[
              {
                id: 'receipts',
                label: 'Báo cáo tổng hợp các Khoa',
                content: (
                  <div className={styles.stack}>
                    <FacultyReportInboxTab progress={progress} onView={setPdf} />
                    {pdf?.tepPdfDaKyId && (
                      <div ref={pdfRef} className={styles.pdf}>
                        <h3>PDF báo cáo — {pdf.tenKhoa}</h3>
                        <Button onClick={() => setPdf(null)}>Đóng PDF</Button>
                        <PdfViewer
                          client={client}
                          fileId={pdf.tepPdfDaKyId}
                          title={'Báo cáo Khoa ' + pdf.tenKhoa}
                          fileName={'bao-cao-khoa-' + pdf.maKhoa + '.pdf'}
                        />
                      </div>
                    )}
                  </div>
                ),
              },
              { id: 'classification', label: 'Tổng hợp & Phân loại kiến nghị', content: classification },
            ]}
          />
        )}
        {dialog && (
          <>
            {!valid && !loading && (
              <Banner tone="warning" title="Dữ liệu đã thay đổi">
                Đóng hộp thoại và chọn lại kiến nghị từ danh sách mới nhất.
              </Banner>
            )}
            {dialog.kind === 'assign' ? (
              <BulkAssignUnitsDialog
                rows={dialog.rows}
                units={catalog}
                value={codes}
                onChange={setCodes}
                busy={busy}
                error={
                  operationError ||
                  (!valid && !loading ? 'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.' : '')
                }
                valid={valid}
                onClose={() => setDialog(null)}
                onSave={() => void save()}
              />
            ) : dialog.kind === 'unmerge' ? (
              <UnmergeRecommendationDialog
                row={dialog.rows[0]}
                busy={busy}
                error={
                  operationError ||
                  (!valid && !loading ? 'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.' : '')
                }
                valid={valid}
                onClose={() => setDialog(null)}
                onSave={() => void save()}
              />
            ) : (
              <MergeRecommendationsDialog
                rows={dialog.rows}
                units={catalog}
                value={codes}
                text={text}
                onChange={setCodes}
                onText={setText}
                busy={busy}
                error={
                  operationError ||
                  (!valid && !loading ? 'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.' : '')
                }
                valid={valid}
                onClose={() => setDialog(null)}
                onSave={() => void save()}
                edit={dialog.kind === 'edit'}
              />
            )}
          </>
        )}
      </div>
    </Card>
  );
}
