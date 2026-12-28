import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import { consolidatedAssignmentsApi } from '../api/consolidated-assignments';
import { useConsolidatedWorkspace } from '../hooks/useConsolidatedWorkspace';
import type { ConsolidatedDetail, ConsolidatedSummary } from '../types/consolidated-assignments';
import { consolidatedError, withConsolidatedCapabilities } from '../model/consolidated-assignments.mjs';
import { ConsolidatedVersionList } from '../components/consolidated-assignments/ConsolidatedVersionList';
import { ConsolidatedDetailPanel } from '../components/consolidated-assignments/ConsolidatedDetailPanel';
import { DeputyApprovalActions } from '../components/consolidated-assignments/DeputyApprovalActions';
import { CreateConsolidatedDialog } from '../components/consolidated-assignments/CreateConsolidatedDialog';
import { Banner, Button, Modal, StateView } from '../ui';
import type { ViewState } from '../ui';
import styles from './ConsolidatedAssignments.module.css';

export function ConsolidatedAccessState({
  state = 'forbidden',
  onRetry,
}: {
  state?: 'forbidden' | 'error';
  onRetry?: () => void;
}) {
  return (
    <div className="shcn-dut page-stack">
      <StateView
        state={state}
        title={state === 'forbidden' ? 'Bạn chưa có quyền xem phân công tổng hợp' : undefined}
        detail={
          state === 'forbidden'
            ? 'Khu vực này dành cho tài khoản được cấp quyền xem phân công GVCN toàn trường.'
            : undefined
        }
        onRetry={onRetry}
      />
    </div>
  );
}

export function ConsolidatedAssignmentsPage({ client }: FeaturePageProps) {
  const api = useMemo(() => consolidatedAssignmentsApi(client), [client]);
  const w = useConsolidatedWorkspace(api);
  const [create, setCreate] = useState<{ source?: ConsolidatedSummary } | null>(null),
    [remove, setRemove] = useState<ConsolidatedDetail | null>(null),
    [confirmSubmit, setConfirmSubmit] = useState<ConsolidatedDetail | null>(null),
    [dirty, setDirty] = useState(false),
    [prompt, setPrompt] = useState<'read' | 'back' | null>(null),
    [operation, setOperation] = useState(''),
    [opening, setOpening] = useState(false);
  const dirtyRef = useRef(dirty);
  dirtyRef.current = dirty;
  const busyRef = useRef(w.busy);
  busyRef.current = w.busy;
  const createRef = useRef(!!create);
  createRef.current = !!create;
  const reviewDialogOpen = useRef(false);
  const reviewDialogChange = useCallback((open: boolean) => {
    reviewDialogOpen.current = open;
  }, []);
  const feedback = useRef<HTMLDivElement>(null),
    mounted = useRef(true),
    readBeforeDelete = useRef<AbortController | null>(null);
  const snapshot = w.snapshot,
    detail = snapshot?.detail ?? null,
    locked = w.busy || w.loading || w.booting || opening;
  const requestRead = useCallback(() => {
    if (dirtyRef.current) setPrompt('read');
    else w.readLatest();
  }, [w.readLatest]);
  const back = () => {
    if (dirty) setPrompt('back');
    else w.back();
  };
  useEffect(() => {
    if (!reviewDialogOpen.current && (w.error || w.notice)) {
      feedback.current?.focus();
      feedback.current?.scrollIntoView({ block: 'nearest' });
    }
  }, [w.error, w.notice]);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      readBeforeDelete.current?.abort();
    };
  }, []);
  useEffect(() => {
    const unload = (e: BeforeUnloadEvent) => {
      if (dirtyRef.current || busyRef.current || createRef.current || reviewDialogOpen.current) {
        e.preventDefault();
        e.returnValue = '';
      }
    };
    const leave = (e: Event) => {
      if (dirtyRef.current || busyRef.current || createRef.current || reviewDialogOpen.current) {
        e.preventDefault();
        w.showError(
          reviewDialogOpen.current
            ? 'Hãy hoàn tất hoặc đóng hộp thoại đang mở trước khi rời trang.'
            : busyRef.current
              ? 'Đang xử lý yêu cầu. Hãy chờ kết quả trước khi rời trang.'
              : createRef.current
                ? 'Hãy hoàn tất hoặc đóng hộp thoại tạo bản tổng hợp trước khi rời trang.'
                : 'Có thay đổi chưa lưu. Hãy lưu hoặc bỏ thay đổi đang soạn trước khi rời trang.'
        );
      }
    };
    const visible = () => {
      if (
        document.visibilityState === 'visible' &&
        !dirtyRef.current &&
        !busyRef.current &&
        !createRef.current &&
        !reviewDialogOpen.current
      )
        w.readLatest();
    };
    window.addEventListener('beforeunload', unload);
    window.addEventListener('shcn-leave', leave);
    document.addEventListener('visibilitychange', visible);
    return () => {
      window.removeEventListener('beforeunload', unload);
      window.removeEventListener('shcn-leave', leave);
      document.removeEventListener('visibilitychange', visible);
    };
  }, [w.readLatest, w.showError]);
  async function write(
    action: () => Promise<ConsolidatedDetail | void>,
    message: string,
    name: string,
    year?: string
  ) {
    setOperation(name);
    try {
      return await w.mutate(action, message, year);
    } finally {
      if (mounted.current) setOperation('');
    }
  }
  async function askDelete(row: ConsolidatedSummary) {
    if (opening || locked || w.blocked || w.capabilities?.canPrepare !== true) return;
    const abort = new AbortController();
    readBeforeDelete.current?.abort();
    readBeforeDelete.current = abort;
    setOpening(true);
    try {
      const latest = await api.detail(row.id, abort.signal);
      if (!abort.signal.aborted) {
        if (latest.trangThai !== 'NHAP' || !latest.canDelete)
          throw new Error('Bản tổng hợp không còn cho phép xóa. Hãy đọc lại dữ liệu mới nhất.');
        setRemove(latest);
      }
    } catch (e) {
      if (!abort.signal.aborted) w.showError(consolidatedError(e));
    } finally {
      if (!abort.signal.aborted && mounted.current) setOpening(false);
    }
  }
  if (w.booting && !w.capabilities)
    return (
      <div className="shcn-dut page-stack">
        <StateView state="loading" />
      </div>
    );
  if (!w.capabilities?.canRead)
    return (
      <ConsolidatedAccessState state={w.errorStatus === 403 ? 'forbidden' : 'error'} onRetry={w.readLatest} />
    );
  const coverage = snapshot?.coverage ?? null;
  const canPrepare = w.capabilities.canPrepare === true;
  const role = w.capabilities.canPrepare ? 'specialist' : w.capabilities.canConfirm ? 'deputy' : 'bgh';
  const currentDetail = detail ? withConsolidatedCapabilities(detail, w.capabilities) : null;
  return (
    <div className="shcn-dut page-stack">
      <div ref={feedback} tabIndex={-1} className={styles.feedback}>
        {w.error && (
          <Banner
            tone={
              w.errorCode === 'SIGNING_CONFIGURATION_REQUIRED' ? 'danger' : w.blocked ? 'warning' : 'danger'
            }
            title={w.blocked ? 'Cần đọc lại dữ liệu trước khi tiếp tục' : 'Chưa hoàn tất thao tác'}
            action={
              <Button disabled={w.busy} onClick={requestRead}>
                Đọc lại dữ liệu mới nhất
              </Button>
            }
          >
            {w.error}
          </Banner>
        )}
        {w.notice && <Banner tone="success" title={w.notice} />}
        {' '}
        {w.busy && (
          <Banner
            title={
              operation === 'preview'
                ? 'Đang tạo PDF xem trước…'
                : operation === 'submit'
                  ? 'Đang gửi bản PDF đã xem cho Phó phòng…'
                  : 'Đang xử lý và đồng bộ dữ liệu…'
            }
          >
            Vui lòng chờ kết quả trước khi thực hiện thao tác khác.
          </Banner>
        )}
      </div>
      {w.selection.id ? (
        <>
          {w.loading ? (
            <StateView state="loading" />
          ) : detail && currentDetail ? (
            <ConsolidatedDetailPanel
              key={detail.id}
              api={api}
              client={client}
              detail={currentDetail}
              coverage={coverage}
              role={role}
              signingAccess={w.capabilities.canSign === true}
              busy={locked}
              blocked={w.blocked}
              fields={w.fields}
              hasDraft={!!coverage?.banDangXuLy}
              canInherit={canPrepare && coverage?.duDieuKienTaoMoi === true}
              onBack={back}
              onDirty={setDirty}
              onSave={body =>
                void write(
                  () => api.save(detail.id, body),
                  'Đã lưu học kỳ, ghi chú và đồng bộ bản tổng hợp.',
                  'save'
                )
              }
              onSync={() =>
                void write(
                  () => api.sync(detail.id, detail.version),
                  'Đã đồng bộ nguồn Khoa mới nhất và tiến độ toàn trường.',
                  'sync'
                )
              }
              onPreview={() =>
                void write(
                  () => api.preview(detail.id, detail.version),
                  'Đã tạo PDF xem trước. Bản tổng hợp vẫn là nháp, chưa gửi Phó phòng.',
                  'preview'
                )
              }
              onSubmit={() => setConfirmSubmit(detail)}
              onDelete={() => setRemove(detail)}
              onInherit={() => setCreate({ source: detail })}
              onReadLatest={w.readLatest}
              onRefreshSigning={w.refreshAfterSigning}
              onSigningDialogChange={reviewDialogChange}
              actionPanel={
                currentDetail.canConfirm || currentDetail.canReturn ? (
                  <DeputyApprovalActions
                    detail={currentDetail}
                    busy={locked}
                    blocked={w.blocked}
                    error={w.error}
                    errorCode={w.errorCode}
                    fields={w.fields}
                    onDialogChange={reviewDialogChange}
                    onReadLatest={requestRead}
                    onReview={(kind, body) =>
                      write(
                        () =>
                          kind === 'confirm'
                            ? api.confirm(detail.id, body.expectedVersion, body.ghiChu ?? null)
                            : api.returnToSpecialist(detail.id, body.expectedVersion, body.lyDoTraLai ?? ''),
                        kind === 'confirm'
                          ? 'Đã xác nhận và chuyển bản tổng hợp sang Chờ BGH ký.'
                          : 'Đã trả lại bản tổng hợp cho Chuyên viên kèm lý do.',
                        kind
                      )
                    }
                  />
                ) : undefined
              }
            />
          ) : (
            <StateView
              state={(w.errorStatus === 404 ? 'not_found' : 'error') as ViewState}
              detail={w.error || 'Chưa đọc được bản tổng hợp.'}
              onRetry={requestRead}
              action={<Button onClick={w.back}>Về danh sách</Button>}
            />
          )}
        </>
      ) : (
        <>
          <ConsolidatedVersionList
            capabilities={w.capabilities}
            snapshot={snapshot}
            years={w.years}
            year={w.selection.year}
            status={w.selection.status}
            loading={w.loading}
            locked={locked}
            blocked={w.blocked}
            error={w.error}
            onYear={w.setYear}
            onStatus={w.setStatus}
            onPage={w.setPage}
            onOpen={w.open}
            onDelete={row => void askDelete(row)}
            onCreate={source => setCreate(source ? { source } : {})}
            onRead={requestRead}
          />
        </>
      )}
      {create && (
        <CreateConsolidatedDialog
          api={api}
          years={w.years}
          initialYear={create.source?.namHoc ?? w.selection.year}
          initialSource={create.source}
          busy={w.busy}
          blocked={w.blocked || !canPrepare}
          error={!canPrepare ? 'Bạn không còn quyền tạo bản tổng hợp.' : w.error}
          fields={w.fields}
          onClose={() => setCreate(null)}
          onReadLatest={() => {
            setCreate(null);
            requestRead();
          }}
          onOpenDraft={id => {
            setCreate(null);
            w.open(id);
          }}
          onCreate={async body => {
            const success = await write(
              () => api.create(body),
              'Đã tạo bản tổng hợp nháp và gom các bản phân công Khoa hiện hành.',
              'create',
              body.namHoc
            );
            if (success) setCreate(null);
            return success;
          }}
        />
      )}
      {remove && (
        <Modal
          open
          title="Xóa vĩnh viễn bản tổng hợp nháp?"
          busy={w.busy}
          onClose={() => setRemove(null)}
          footer={
            <>
              <Button disabled={w.busy} onClick={() => setRemove(null)}>
                Hủy
              </Button>
              {w.blocked ? (
                <Button
                  onClick={() => {
                    setRemove(null);
                    requestRead();
                  }}
                >
                  Đọc lại dữ liệu mới nhất
                </Button>
              ) : (
                <Button
                  variant="danger"
                  icon="trash-2"
                  loading={w.busy}
                  disabled={!remove.canDelete || !canPrepare}
                  onClick={() =>
                    void write(
                      () => api.remove(remove.id, remove.version),
                      'Đã xóa vĩnh viễn bản tổng hợp nháp và các liên kết nguồn Khoa.',
                      'delete',
                      remove.namHoc
                    ).then(success => {
                      if (success) setRemove(null);
                    })
                  }
                >
                  Xóa vĩnh viễn
                </Button>
              )}
            </>
          }
        >
          <p>
            Xóa <strong>
              Phiên bản {remove.phienBan} · Năm học {remove.namHoc}
            </strong> cùng các liên kết nguồn Khoa? Các bản phân công của Khoa vẫn được giữ. Thao tác xóa bản tổng hợp
            không thể hoàn tác.
          </p>
          {w.error && (
            <Banner tone="warning" title="Chưa xác nhận được kết quả xóa">
              {w.error}
            </Banner>
          )}
        </Modal>
      )}
      {confirmSubmit && detail && (
        <Modal
          open
          title="Trình Phó phòng xác nhận"
          busy={w.busy}
          onClose={() => setConfirmSubmit(null)}
          footer={
            <>
              <Button disabled={w.busy} onClick={() => setConfirmSubmit(null)}>
                Hủy
              </Button>
              {w.blocked ? (
                <Button
                  onClick={() => {
                    setConfirmSubmit(null);
                    requestRead();
                  }}
                >
                  Đọc lại dữ liệu mới nhất
                </Button>
              ) : (
                <Button
                  variant="primary"
                  icon="send"
                  loading={w.busy}
                  disabled={
                    !currentDetail?.canSubmit ||
                    dirty ||
                    confirmSubmit.version !== detail.version ||
                    confirmSubmit.tepGoc?.id !== detail.tepGoc?.id ||
                    !detail.tepGoc?.ready
                  }
                  onClick={() =>
                    void write(
                      () => api.submit(confirmSubmit.id, confirmSubmit.version),
                      'Đã gửi bản PDF đã xem cho Phó phòng xác nhận. Nội dung bản tổng hợp đã khóa.',
                      'submit'
                    ).then(success => {
                      if (success) setConfirmSubmit(null);
                    })
                  }
                >
                  Trình Phó phòng xác nhận
                </Button>
              )}
            </>
          }
        >
          <dl className={styles.pinned}>
            <div>
              <dt>Năm học</dt>
              <dd>{detail.namHoc}</dd>
            </div>
            <div>
              <dt>Phiên bản</dt>
              <dd>{detail.phienBan}</dd>
            </div>
            <div>
              <dt>Số Khoa</dt>
              <dd>
                {detail.soKhoaDaGom}/{detail.tongSoKhoaCoLop}
              </dd>
            </div>
            <div>
              <dt>Số lớp</dt>
              <dd>
                {detail.soLopDaPhanCong}/{detail.tongSoLopToanTruong}
              </dd>
            </div>
          </dl>
          <p>
            Bạn đang gửi đúng bản PDF vừa xem. Sau khi xác nhận, nội dung bản tổng hợp sẽ khóa để Phó phòng
            kiểm tra.
          </p>
          {w.busy && <Banner title="Đang gửi bản PDF đã xem cho Phó phòng…" />}
          {w.error && (
            <Banner tone="warning" title="Chưa hoàn tất trình Phó phòng">
              {w.error}
            </Banner>
          )}
        </Modal>
      )}
      {prompt && (
        <Modal
          open
          title="Có thay đổi chưa lưu"
          onClose={() => setPrompt(null)}
          footer={
            <>
              <Button onClick={() => setPrompt(null)}>Tiếp tục chỉnh sửa</Button>
              <Button
                variant="danger"
                onClick={() => {
                  const action = prompt;
                  setPrompt(null);
                  setDirty(false);
                  if (action === 'read') w.readLatest();
                  else w.back();
                }}
              >
                Bỏ thay đổi và {prompt === 'read' ? 'đọc bản mới' : 'quay lại'}
              </Button>
            </>
          }
        >
          <p>Học kỳ hoặc ghi chú đang soạn chưa được lưu. Bạn có thể quay lại lưu trước khi tiếp tục.</p>
        </Modal>
      )}
    </div>
  );
}
