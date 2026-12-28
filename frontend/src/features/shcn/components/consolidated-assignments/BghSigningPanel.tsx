import { useEffect, useId, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import type { AuthClient } from '../../../../shared/types/api';
import { PdfViewer } from '../../../../shared/ui/pdf';
import type { PdfGeometry } from '../../../../shared/ui/pdf';
import type { ConsolidatedAssignmentsApi } from '../../api/consolidated-assignments';
import type { ConsolidatedDetail } from '../../types/consolidated-assignments';
import type { BghSigningDossier, BghSigningState } from '../../types/bgh-signing';
import { useBghSigning } from '../../hooks/useBghSigning';
import {
  canPlaceBghSignatureBox,
  canReconcileBghSigning,
  caErrorMessage,
  dossierSelectionKey,
  isBghSigningComplete,
  isSigningWorking,
  reconciliationBody,
  signingBody,
  signingHistoryLabel,
  signingStatusLabel,
} from '../../model/bgh-signing.mjs';
import { Banner, Button, Card, Icon, Modal, StateView, Textarea } from '../../ui';
import { formatTime } from '../Controls';
import styles from './BghSigningPanel.module.css';

type Choice = 'signed' | 'original';
type Scope = { key: string; dossierKey: string; geometry: PdfGeometry; year: string; version: number };
type Props = {
  signingAccess: boolean;
  continuousReadOnly?: boolean;
  client: AuthClient;
  api: ConsolidatedAssignmentsApi;
  detail: ConsolidatedDetail;
  busy: boolean;
  blocked: boolean;
  onRefresh: () => Promise<unknown>;
  onDialogChange: (open: boolean) => void;
};
type ViewProps = {
  signingAccess: boolean;
  continuousReadOnly?: boolean;
  client: AuthClient;
  detail: ConsolidatedDetail;
  state: BghSigningState;
  selection: PdfGeometry | null;
  view: Choice;
  reason: string;
  validation: string;
  externalBusy: boolean;
  externalBlocked: boolean;
  onSelectionChange: (box: PdfGeometry | null) => void;
  onViewChange: (view: Choice) => void;
  onReadLatest: () => void;
  onOpenSign: () => void;
  onReasonChange: (value: string) => void;
  onReconcile: (event: FormEvent) => void;
};

function contextKey(detail: ConsolidatedDetail) {
  return JSON.stringify([
    detail.id,
    detail.version,
    detail.tepGoc?.id,
    detail.tepGoc?.sha256,
    detail.canSign,
  ]);
}
function mismatched(detail: ConsolidatedDetail, dossier: BghSigningDossier) {
  return (
    detail.id !== dossier.id ||
    detail.version !== dossier.version ||
    detail.tepGoc?.id !== dossier.tepGoc?.id ||
    detail.tepGoc?.sha256 !== dossier.tepGoc?.sha256
  );
}

/** Presentational UI shared by the mounted controller and SSR tests; PDF rendering stays in Shared. */
export function BghSigningView({
  signingAccess,
  continuousReadOnly = false,
  client,
  detail,
  state,
  selection,
  view,
  reason,
  validation,
  externalBusy,
  externalBlocked,
  onSelectionChange,
  onViewChange,
  onReadLatest,
  onOpenSign,
  onReasonChange,
  onReconcile,
}: ViewProps) {
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (state.error) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [state.error]);
  const dossier = state.dossier,
    busy = state.busy || state.reading || externalBusy;
  if (!dossier)
    return (
      <StateView
        state={
          state.reading
            ? 'loading'
            : state.errorStatus === 403
              ? 'forbidden'
              : state.errorStatus === 404
                ? 'not_found'
                : 'error'
        }
        title={state.reading ? 'Đang đọc hồ sơ ký BGH…' : undefined}
        detail={state.error || 'Chưa đọc được hồ sơ ký. Hãy đọc lại trạng thái để tiếp tục.'}
        onRetry={busy ? undefined : onReadLatest}
      />
    );
  const request = dossier.yeuCauKy,
    step = request?.step,
    stale = mismatched(detail, dossier);
  const blocked = state.blocked || externalBlocked || stale;
  const canPlace =
    signingAccess && canPlaceBghSignatureBox(dossier, { busy, blocked }) && detail.canSign === true;
  const hasSigned = dossier.tepDaKy?.ready === true,
    signedVisible = hasSigned && view === 'signed';
  const file = signedVisible ? dossier.tepDaKy : dossier.tepGoc;
  const showSign =
    signingAccess &&
    dossier.trangThai === 'CHO_BGH_KY' &&
    request?.canSign === true &&
    detail.canSign === true;
  const showReconcile = signingAccess && canReconcileBghSigning(dossier) && detail.canSign === true;
  const working = isSigningWorking(dossier),
    complete = isBghSigningComplete(dossier);
  const failed = request?.status === 'failed' || request?.status === 'unknown';
  const readLabel =
    state.errorCode === 'VERSION_CONFLICT' || stale ? 'Đọc lại dữ liệu mới nhất' : 'Đọc lại trạng thái';
  const feedbackContent = (
    <div ref={feedback} tabIndex={-1} className={styles.feedback}>
      {state.error && (
        <Banner
          tone={
            state.errorCode === 'VERSION_CONFLICT' ||
            state.errorSource === 'read' ||
            state.errorSource === 'poll'
              ? 'warning'
              : 'danger'
          }
          title={
            state.errorCode === 'VERSION_CONFLICT'
              ? 'Dữ liệu ký đã thay đổi'
              : state.blocked
                ? 'Cần đọc lại trạng thái trước khi tiếp tục'
                : 'Chưa hoàn tất thao tác'
          }
          action={
            <Button disabled={busy} onClick={onReadLatest}>
              {readLabel}
            </Button>
          }
        >
          {state.error}
        </Banner>
      )}
      {(stale || externalBlocked) && !state.error && !busy && (
        <Banner
          tone="warning"
          title="Cần đối chiếu hồ sơ mới nhất"
          action={<Button onClick={onReadLatest}>Đọc lại dữ liệu mới nhất</Button>}
        >
          Phiên bản hoặc quyền đã thay đổi. Chọn lại vùng ký sau khi đọc đầy đủ dữ liệu mới.
        </Banner>
      )}
    </div>
  );
  return (
    <section
      aria-label="Ký số phân công tổng hợp"
      className={signingAccess ? styles.layout : styles.documentOnly}
    >
      <Card
        title="Danh sách phân công GVCN tổng hợp"
        description={
          signedVisible
            ? 'Bản PDF có chữ ký số được lưu tại CTSV.'
            : 'Bản PDF đã được Chuyên viên chốt và Phó phòng xác nhận.'
        }
      >
        <div className={styles.document}>
          {!signingAccess && feedbackContent}
          {hasSigned && (
            <div className={styles.fileChoices} role="group" aria-label="Chọn bản PDF">
              <Button
                aria-pressed={signedVisible}
                disabled={busy}
                variant={signedVisible ? 'primary' : 'secondary'}
                icon="file-text"
                onClick={() => onViewChange('signed')}
              >
                {dossier.trangThai === 'DA_THAY_THE'
                  ? 'Bản PDF đã ký số (Lưu trữ)'
                  : 'Bản PDF đã ký số (Hiện hành)'}
              </Button>
              <Button
                aria-pressed={!signedVisible}
                disabled={busy}
                icon="file-text"
                onClick={() => onViewChange('original')}
              >
                Xem đối chiếu PDF gốc trước ký
              </Button>
            </div>
          )}
          {file?.ready ? (
            <PdfViewer
              continuous={continuousReadOnly && !signingAccess}
              client={client}
              fileId={file.id}
              fileName={file.tenTep ?? `phan-cong-${detail.namHoc}.pdf`}
              title={`${signedVisible ? 'PDF đã ký số' : 'PDF gốc trước ký'} — ${detail.namHoc} — Phiên bản ${detail.phienBan}`}
              selectable={canPlace && !signedVisible}
              selection={selection}
              onSelectionChange={onSelectionChange}
            />
          ) : (
            <Banner
              tone="warning"
              title="Tài liệu PDF chưa sẵn sàng"
              action={
                <Button disabled={busy} onClick={onReadLatest}>
                  {readLabel}
                </Button>
              }
            >
              Đọc lại hồ sơ để kiểm tra tệp. Chưa thể chọn vùng hoặc gửi ký.
            </Banner>
          )}
        </div>
      </Card>
      {signingAccess && (
        <aside className={styles.sidebar}>
          <Card title="Hồ sơ ký Ban Giám hiệu">
            <dl className={styles.facts}>
              <div>
                <dt>Trạng thái ký</dt>
                <dd>{signingStatusLabel(dossier)}</dd>
              </div>
              <div>
                <dt>Chức danh ký</dt>
                <dd>PHÓ HIỆU TRƯỞNG</dd>
              </div>
            </dl>
            <div className={styles.actions}>
              {feedbackContent}
              {working && !state.blocked && (
                <div className={styles.run} role="status" aria-live="polite">
                  <span className={styles.spinner}>
                    <Icon name="loader-circle" />
                  </span>
                  <div>
                    <strong>{signingStatusLabel(dossier)}</strong>
                    <p>Hệ thống đang xử lý. Không gửi lại lệnh ký.</p>
                    <progress aria-label="Tiến trình ký số BGH" />
                  </div>
                </div>
              )}
              {state.busy && !working && (
                <p role="status" aria-live="polite">
                  Đang gửi yêu cầu và đồng bộ dữ liệu…
                </p>
              )}
              {failed && (
                <Banner
                  tone="danger"
                  title={
                    request?.status === 'unknown' ? 'Chưa xác định kết quả ký số' : 'Ký số chưa hoàn tất'
                  }
                >
                  {caErrorMessage(request?.errorCode ?? 'SIGNING_RESULT_UNKNOWN')}
                  {!showReconcile && (
                    <p>
                      Hệ thống chưa cho phép bạn đối soát tự động. Hãy đọc lại trạng thái hoặc liên hệ quản
                      trị.
                    </p>
                  )}
                </Banner>
              )}
              {complete && state.synced && !state.error && !stale && (
                <Banner
                  tone="success"
                  title={
                    dossier.trangThai === 'DA_THAY_THE'
                      ? 'PDF đã ký số được lưu làm lịch sử'
                      : 'Đã ký số và có hiệu lực'
                  }
                >
                  {dossier.trangThai === 'DA_THAY_THE'
                    ? 'Bản phân công này đã được thay thế. Bạn vẫn có thể xem PDF và đối chiếu bản gốc.'
                    : 'Bản phân công đã được kích hoạt hiệu lực. Bản hiệu lực trước trong cùng năm học đã được thay thế nếu có.'}
                </Banner>
              )}
              {request?.status === 'completed' && !hasSigned && (
                <Banner
                  tone="warning"
                  title="PDF đã ký chưa sẵn sàng để xem"
                  action={
                    <Button disabled={busy} onClick={onReadLatest}>
                      {readLabel}
                    </Button>
                  }
                >
                  Hãy đọc lại hồ sơ để kiểm tra tệp lưu tại CTSV.
                </Banner>
              )}
              {showSign && (
                <div className={styles.selection}>
                  <p>
                    Đi đến trang cuối PDF, bấm <strong>Chọn vị trí ký</strong> và kéo khung dưới mục <strong>PHÓ HIỆU TRƯỞNG</strong>. Có thể di chuyển hoặc đổi kích thước khung trước khi xác
                    nhận.
                  </p>
                  <dl className={styles.selectionFacts}>
                    <div>
                      <dt>Trang đã chọn</dt>
                      <dd>{selection ? `Trang ${selection.page}` : 'Chưa chọn'}</dd>
                    </div>
                    <div>
                      <dt>Vùng ký</dt>
                      <dd>{selection ? 'Đã đặt trên PDF' : 'Hãy chọn một vùng trên PDF'}</dd>
                    </div>
                  </dl>
                  {state.fields.includes('geometry') && (
                    <p className={styles.fieldError}>Vùng ký chưa hợp lệ. Hãy chọn lại vị trí trên PDF.</p>
                  )}
                  <Button
                    variant="primary"
                    icon="signature"
                    disabled={!canPlace || !selection || signedVisible}
                    loading={state.busy}
                    onClick={onOpenSign}
                  >
                    Ký số BGH
                  </Button>
                </div>
              )}
              {showReconcile && (
                <form onSubmit={onReconcile} className={styles.reconcile} aria-label="Đối soát ký số BGH">
                  <p>
                    Đối soát để kiểm tra và phục hồi lượt xử lý hiện tại. Khi đã có biên nhận, hệ thống tiếp
                    tục nhận/lưu PDF và không gọi ký lại.
                  </p>
                  <Textarea
                    label="Lý do đối soát"
                    required
                    maxLength={4000}
                    value={reason}
                    disabled={busy || blocked}
                    onChange={event => onReasonChange(event.target.value)}
                    hint={`${reason.length}/4000 ký tự`}
                    error={
                      validation ||
                      (state.fields.includes('reason') ? 'Hãy kiểm tra lý do đối soát.' : undefined)
                    }
                  />
                  <Button
                    type="submit"
                    variant="secondary"
                    icon="refresh-cw"
                    loading={state.busy}
                    disabled={busy || blocked || !reason.trim() || reason.length > 4000}
                  >
                    Đối soát
                  </Button>
                </form>
              )}
              {!state.error && !stale && !externalBlocked && (
                <Button variant="ghost" icon="refresh-cw" disabled={busy} onClick={onReadLatest}>
                  Đọc lại trạng thái
                </Button>
              )}
            </div>
          </Card>
          {step?.signedAt && (
            <Card title="Thông tin chữ ký số">
              <dl className={styles.facts}>
                <div>
                  <dt>Người ký</dt>
                  <dd>{step.signerName ?? 'Chưa có thông tin'}</dd>
                </div>
                <div>
                  <dt>Thời điểm ký</dt>
                  <dd>{formatTime(step.signedAt)}</dd>
                </div>
                <div>
                  <dt>Số sê-ri chứng thư</dt>
                  <dd>{step.certificateSerial ?? 'Chưa có thông tin'}</dd>
                </div>
                {detail.ngayCoHieuLuc && (
                  <div>
                    <dt>Ngày hiệu lực</dt>
                    <dd>{formatTime(detail.ngayCoHieuLuc)}</dd>
                  </div>
                )}
              </dl>
            </Card>
          )}
          <details className={styles.history}>
            <summary>Lịch sử xử lý ({dossier.lichSu.length})</summary>
            {dossier.lichSu.length ? (
              <ol className={styles.audit}>
                {dossier.lichSu.map(row => (
                  <li key={row.id}>
                    <strong>{signingHistoryLabel(row.hanhDong)}</strong>
                    <time dateTime={row.thoiDiem}>{formatTime(row.thoiDiem)}</time>
                    {row.lyDo && <p>{row.lyDo}</p>}
                  </li>
                ))}
              </ol>
            ) : (
              <p>Chưa có lịch sử xử lý.</p>
            )}
          </details>
        </aside>
      )}
    </section>
  );
}

export function BghSigningConfirmDialog({
  scope,
  currentKey,
  busy,
  error,
  errorCode,
  onClose,
  onConfirm,
  onReadLatest,
}: {
  scope: Scope;
  currentKey: string;
  busy: boolean;
  error: string;
  errorCode?: string;
  onClose: () => void;
  onConfirm: () => void;
  onReadLatest: () => void;
}) {
  const stale = scope.key !== currentKey,
    feedback = useRef<HTMLDivElement>(null),
    id = useId();
  useEffect(() => {
    if (error) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [error]);
  return (
    <Modal
      open
      size="md"
      title="Xác nhận ký số Ban Giám hiệu"
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          {stale || errorCode === 'VERSION_CONFLICT' || error ? (
            <Button disabled={busy} onClick={onReadLatest}>
              {errorCode === 'VERSION_CONFLICT' ? 'Đọc lại dữ liệu mới nhất' : 'Đọc lại trạng thái'}
            </Button>
          ) : (
            <Button
              variant="primary"
              icon="signature"
              loading={busy}
              disabled={busy || stale}
              onClick={onConfirm}
            >
              Xác nhận ký số
            </Button>
          )}
        </>
      }
    >
      <dl className={styles.dialogFacts} id={id}>
        <div>
          <dt>Năm học</dt>
          <dd>{scope.year}</dd>
        </div>
        <div>
          <dt>Phiên bản</dt>
          <dd>{scope.version}</dd>
        </div>
        <div>
          <dt>Chức danh</dt>
          <dd>PHÓ HIỆU TRƯỞNG</dd>
        </div>
        <div>
          <dt>Trang đặt chữ ký</dt>
          <dd>Trang {scope.geometry.page}</dd>
        </div>
      </dl>
      <p>
        Bạn xác nhận ký đúng bản PDF và vùng đã chọn. Khi chữ ký và PDF được xác minh, bản phân công này sẽ có
        hiệu lực và thay bản hiệu lực trước trong cùng năm học nếu có.
      </p>
      <div ref={feedback}>
        {!busy && stale && (
          <Banner tone="warning" title="Bản PDF hoặc vùng ký đã thay đổi">
            Đọc lại dữ liệu mới nhất và chọn lại vùng ký trước khi xác nhận.
          </Banner>
        )}
        {error && (
          <Banner
            tone={errorCode === 'VERSION_CONFLICT' ? 'warning' : 'danger'}
            title="Chưa xác nhận được kết quả ký"
          >
            {error}
          </Banner>
        )}
      </div>
    </Modal>
  );
}

export function BghSigningPanel({
  signingAccess,
  continuousReadOnly = false,
  client,
  api,
  detail,
  busy,
  blocked,
  onRefresh,
  onDialogChange,
}: Props) {
  const signing = useBghSigning(api, detail.id, onRefresh),
    state = signing.state;
  const [chosen, setChosen] = useState<{ key: string; box: PdfGeometry } | null>(null),
    [view, setView] = useState<Choice>('signed'),
    [reason, setReason] = useState(''),
    [validation, setValidation] = useState(''),
    [dialog, setDialog] = useState<Scope | null>(null);
  const submitting = useRef(false),
    mounted = useRef(true);
  const dossier = state.dossier,
    dossierKey = dossierSelectionKey(dossier),
    key = dossierKey + contextKey(detail),
    box = chosen?.key === key ? chosen.box : null;
  const currentKey = box ? key : key + ':no-selection';
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      onDialogChange(false);
    };
  }, [onDialogChange]);
  useEffect(() => {
    onDialogChange(!!dialog);
  }, [dialog, onDialogChange]);
  useEffect(() => {
    if (state.blocked || state.fields.includes('geometry') || !signingAccess) setChosen(null);
    if (!signingAccess) setDialog(null);
  }, [state.blocked, state.fields, signingAccess]);
  const close = () => {
    if (!submitting.current && !state.busy) {
      setDialog(null);
      onDialogChange(false);
    }
  };
  function readLatest() {
    if (submitting.current || state.busy || state.reading) return;
    setDialog(null);
    setChosen(null);
    setValidation('');
    onDialogChange(false);
    void signing.readLatest();
  }
  function open() {
    if (
      !signingAccess ||
      !dossier ||
      !box ||
      busy ||
      blocked ||
      state.blocked ||
      mismatched(detail, dossier) ||
      detail.canSign !== true
    )
      return;
    try {
      signingBody(dossier, box);
    } catch (error) {
      setValidation((error as Error).message);
      return;
    }
    signing.clearError();
    setDialog({ key, dossierKey, geometry: box, year: detail.namHoc, version: detail.phienBan });
    onDialogChange(true);
  }
  async function confirm() {
    if (
      !signingAccess ||
      !dialog ||
      submitting.current ||
      state.busy ||
      busy ||
      blocked ||
      state.blocked ||
      dialog.key !== currentKey
    )
      return;
    submitting.current = true;
    try {
      if (await signing.sign(dialog.geometry, dialog.dossierKey)) {
        if (mounted.current) {
          setDialog(null);
          setChosen(null);
          onDialogChange(false);
        }
      }
    } finally {
      submitting.current = false;
    }
  }
  async function reconcile(event: FormEvent) {
    event.preventDefault();
    if (
      !signingAccess ||
      !dossier ||
      submitting.current ||
      busy ||
      blocked ||
      state.blocked ||
      state.busy ||
      mismatched(detail, dossier)
    )
      return;
    try {
      reconciliationBody(dossier, reason);
    } catch (error) {
      setValidation((error as Error).message);
      return;
    }
    submitting.current = true;
    setValidation('');
    try {
      if ((await signing.reconcile(reason)) && mounted.current) setReason('');
    } finally {
      submitting.current = false;
    }
  }
  return (
    <>
      <BghSigningView
        signingAccess={signingAccess}
        continuousReadOnly={continuousReadOnly}
        client={client}
        detail={detail}
        state={state}
        selection={box}
        view={view}
        reason={reason}
        validation={validation}
        externalBusy={busy}
        externalBlocked={blocked}
        onSelectionChange={value => setChosen(value ? { key, box: value } : null)}
        onViewChange={value => {
          setView(value);
          setChosen(null);
        }}
        onReadLatest={readLatest}
        onOpenSign={open}
        onReasonChange={value => {
          setReason(value);
          setValidation('');
        }}
        onReconcile={event => void reconcile(event)}
      />
      {signingAccess && dialog && (
        <BghSigningConfirmDialog
          scope={dialog}
          currentKey={currentKey}
          busy={state.busy}
          error={state.error}
          errorCode={state.errorCode}
          onClose={close}
          onConfirm={() => void confirm()}
          onReadLatest={readLatest}
        />
      )}
    </>
  );
}
