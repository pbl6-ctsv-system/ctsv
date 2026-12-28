import { useEffect, useRef, useState } from 'react';
import { PdfViewer, type PdfGeometry } from '../../../../shared/ui/pdf';
import type { AuthClient } from '../../../../shared/types/api';
import type { FacultyReportsApi } from '../../api/faculty-reports';
import type { ReportAccess, ReportDetail, ReportDossier } from '../../types/faculty-reports';
import { useFacultyReportSigning } from '../../hooks/useFacultyReportSigning';
import { reportError, reportFile, reportSelectionKey, reportSignStep } from '../../model/faculty-reports.mjs';
import { Banner, Button, Card, CheckboxRow, Modal, StateView } from '../../ui';
import styles from '../../pages/FacultyReports.module.css';

export function FacultyReportSigningFailure({
  dossier,
  access,
  disabled,
  onReconcile,
}: {
  dossier: ReportDossier | null;
  access: ReportAccess;
  disabled: boolean;
  onReconcile: () => void;
}) {
  if (!dossier?.maLoi) return null;
  const canReconcile = dossier.choPhepDoiSoat && (access.canSignThuKy || access.canSignTruongKhoa);
  return (
    <Banner
      tone="danger"
      title="Phiên ký chưa hoàn tất"
      action={
        canReconcile ? (
          <Button disabled={disabled} onClick={onReconcile}>
            Đối soát phiên ký
          </Button>
        ) : undefined
      }
    >
      {reportError({ code: dossier.maLoi })}
    </Banner>
  );
}

export function FacultyReportSigningControls({
  dossier,
  access,
  disabled,
  blocked = false,
  selection,
  page,
  totalCount,
  onSign,
  onReconcile,
}: {
  dossier: ReportDossier;
  access: ReportAccess;
  disabled: boolean;
  blocked?: boolean;
  selection: PdfGeometry | null;
  page: number;
  totalCount: number;
  onSign: () => void;
  onReconcile: () => void;
}) {
  if (dossier.trangThai === 'HOAN_TAT_DA_GUI_CTSV' || (!access.canSignThuKy && !access.canSignTruongKhoa))
    return null;
  const step = blocked ? 0 : reportSignStep(dossier, access),
    reconcile = dossier.choPhepDoiSoat || (blocked && !!dossier.yeuCauKyId);
  if (!step && dossier.maLoi && dossier.choPhepDoiSoat) return null; // Recovery is already beside the error above the PDF.
  if (!step && !reconcile) return null;
  return (
    <aside className={styles.signActions}>
      <Card
        title={
          step === 2 ? 'Trưởng khoa ký hoàn tất' : step === 1 ? 'Thư ký khoa ký số' : 'Đối soát phiên ký'
        }
      >
        <div className={styles.body}>
          <p>Toàn bộ {totalCount} kiến nghị được gửi kèm báo cáo lên CTSV.</p>
          {!!step && (
            <>
              <p>
                Xem PDF và kéo chọn vùng ký bên cột <strong>{step === 1 ? 'Người tổng hợp (Thư ký khoa)' : 'Trưởng khoa'}</strong>.
              </p>
              <p>{selection ? `Đã chọn vùng ký ở trang ${selection.page}.` : 'Chưa chọn vùng ký.'}</p>
              <Button
                variant="primary"
                icon="signature"
                disabled={disabled || !selection || selection.page !== page}
                onClick={onSign}
              >
                {step === 1 ? 'Ký số chuyển Trưởng khoa' : 'Ký số & gửi CTSV'}
              </Button>
            </>
          )}
          {reconcile && (
            <>
              <p>Đọc lại phiên hiện tại để kiểm tra và tiếp tục lưu kết quả ký.</p>
              <Button disabled={disabled} onClick={onReconcile}>
                Đối soát phiên ký
              </Button>
            </>
          )}
        </div>
      </Card>
    </aside>
  );
}

export function FacultyReportSigningPanel({
  client,
  api,
  detail,
  access,
  pdfOutdated,
  pendingChanges,
  disabled,
  resetRevision = 0,
  totalCount,
  onRefresh,
  onBusyChange,
  onEditLockChange,
  onAccessLost,
  onPdfAvailable,
  onBackToContent,
}: {
  client: AuthClient;
  api: FacultyReportsApi;
  detail: ReportDetail;
  access: ReportAccess;
  pdfOutdated: boolean;
  pendingChanges: boolean;
  disabled: boolean;
  resetRevision?: number;
  totalCount: number;
  onRefresh: () => Promise<unknown>;
  onBusyChange: (busy: boolean) => void;
  onEditLockChange: (locked: boolean) => void;
  onAccessLost: (status: number) => void;
  onPdfAvailable: (available: boolean) => void;
  onBackToContent: () => void;
}) {
  const signing = useFacultyReportSigning(api, detail.id, onRefresh),
    { state } = signing,
    dossier = state.dossier,
    file = reportFile(dossier),
    key = reportSelectionKey(dossier),
    step = reportSignStep(dossier, access);
  const fileKey = JSON.stringify([file?.id, file?.sha256]);
  const [selection, setSelection] = useState<PdfGeometry | null>(null),
    [page, setPage] = useState(1),
    [readyFile, setReadyFile] = useState(''),
    [dialog, setDialog] = useState<{ key: string; box: PdfGeometry; step: number } | null>(null),
    [ack, setAck] = useState(false);
  const busy = disabled || state.busy || state.reading,
    canSelect = !!step && !busy && !state.blocked && !pdfOutdated && !pendingChanges,
    dialogValid =
      !!dialog && dialog.key === key && dialog.box.page === page && canSelect && readyFile === fileKey;
  const readRef = useRef(signing.readLatest);
  readRef.current = signing.readLatest;
  useEffect(() => {
    if (resetRevision) void readRef.current();
  }, [resetRevision]);
  useEffect(() => {
    setSelection(null);
    setDialog(null);
    setAck(false);
  }, [key, pdfOutdated, pendingChanges]);
  useEffect(() => {
    onBusyChange(state.busy);
    return () => onBusyChange(false);
  }, [state.busy, onBusyChange]);
  useEffect(() => {
    if (dossier) onPdfAvailable(!!dossier.tepGoc);
  }, [!!dossier, !!dossier?.tepGoc, onPdfAvailable]);
  useEffect(() => {
    onEditLockChange(
      state.reading || state.busy || state.blocked || (!!dossier && dossier.trangThai !== 'DANG_SOAN')
    );
    return () => onEditLockChange(false);
  }, [state.reading, state.busy, state.blocked, dossier?.trangThai, onEditLockChange]);
  useEffect(() => {
    if (state.errorStatus && [401, 403, 404].includes(state.errorStatus)) onAccessLost(state.errorStatus);
  }, [state.errorStatus, onAccessLost]);
  useEffect(() => {
    if (dossier && detail.version !== dossier.version && !state.busy && !state.reading && !state.blocked)
      void readRef.current();
  }, [detail.version, dossier?.version, state.busy, state.reading, state.blocked]);
  useEffect(() => {
    if (!dialog) return;
    const leave = (event: Event) => event.preventDefault();
    window.addEventListener('shcn-leave', leave);
    return () => window.removeEventListener('shcn-leave', leave);
  }, [dialog]);
  const done = dossier?.trangThai === 'HOAN_TAT_DA_GUI_CTSV',
    recoveryAtError = !!dossier?.maLoi && dossier.choPhepDoiSoat,
    showActions =
      !done &&
      (!!step ||
        (!recoveryAtError && (dossier?.choPhepDoiSoat || (state.blocked && !!dossier?.yeuCauKyId)))) &&
      (access.canSignThuKy || access.canSignTruongKhoa);
  return (
    <Card
      title="PDF báo cáo Khoa"
      description={
        done
          ? 'Báo cáo đã có đủ hai chữ ký và gửi CTSV.'
          : dossier?.tepSauBuoc1
            ? 'PDF đã có chữ ký của Thư ký khoa.'
            : 'Xem PDF và ký số theo bước hiện tại.'
      }
      action={
        !done ? (
          <Button size="sm" icon="refresh-cw" disabled={busy} onClick={() => void signing.readLatest()}>
            Cập nhật trạng thái
          </Button>
        ) : undefined
      }
    >
      {state.error && (
        <Banner
          tone="danger"
          title="Chưa hoàn tất thao tác"
          action={
            <Button disabled={busy} onClick={() => void signing.readLatest()}>
              Tải lại trạng thái mới nhất
            </Button>
          }
        >
          {state.error}
        </Banner>
      )}
      <FacultyReportSigningFailure
        dossier={dossier}
        access={access}
        disabled={busy || pdfOutdated || pendingChanges}
        onReconcile={() => void signing.reconcile()}
      />
      {pdfOutdated && file && (
        <Banner tone="warning" title="Nội dung đã thay đổi">
          Lưu nội dung và tạo lại PDF trước khi ký số.
        </Banner>
      )}
      {pendingChanges && (
        <Banner tone="warning" title="Còn thay đổi chưa lưu">
          Lưu nội dung báo cáo trước khi ký số.
        </Banner>
      )}
      {['queued', 'signing'].includes(dossier?.trangThaiKy ?? '') && (
        <Banner title="Đang ký số và lưu PDF">Hệ thống đang cập nhật kết quả. Vui lòng chờ.</Banner>
      )}
      {dossier?.trangThaiKy === 'unknown' && (
        <Banner tone="warning" title="Chưa xác định kết quả ký">
          Đối soát phiên hiện tại để kiểm tra kết quả.
        </Banner>
      )}
      {state.reading && !dossier ? (
        <StateView state="loading" />
      ) : (
        <div className={showActions ? styles.pdfLayout : styles.pdfOnly}>
          <div className={styles.pdf}>
            {file?.ready ? (
              <PdfViewer
                client={client}
                fileId={file.id}
                title="Báo cáo tổng hợp Khoa"
                fileName={file.tenTep ?? undefined}
                expectedSha256={file.sha256 ?? undefined}
                selectable={canSelect}
                selection={selection}
                onSelectionChange={value => {
                  setSelection(value);
                  setDialog(null);
                  setAck(false);
                }}
                onPageChange={value => {
                  setPage(value);
                  setSelection(null);
                  setDialog(null);
                }}
                onReady={() => setReadyFile(fileKey)}
              />
            ) : (
              <StateView
                state="empty"
                title="Chưa có PDF sẵn sàng"
                detail={
                  access.canPrepare
                    ? 'Lưu nội dung rồi chọn Tạo & Xem trước PDF.'
                    : 'PDF sẽ hiển thị khi Thư ký khoa tạo và ký báo cáo.'
                }
                action={
                  access.canPrepare ? (
                    <Button onClick={onBackToContent}>Xem nội dung báo cáo</Button>
                  ) : undefined
                }
              />
            )}
          </div>
          {dossier && (
            <FacultyReportSigningControls
              dossier={dossier}
              access={access}
              disabled={busy || pdfOutdated || pendingChanges}
              blocked={state.blocked}
              selection={readyFile === fileKey ? selection : null}
              page={page}
              totalCount={totalCount}
              onSign={() => {
                if (selection) {
                  setAck(false);
                  setDialog({ key, box: { ...selection }, step });
                }
              }}
              onReconcile={() => void signing.reconcile()}
            />
          )}
        </div>
      )}
      <Modal
        open={!!dialog}
        title={dialog?.step === 1 ? 'Xác nhận Thư ký khoa ký số' : 'Xác nhận Trưởng khoa ký & gửi CTSV'}
        busy={state.busy}
        onClose={() => setDialog(null)}
        footer={
          <>
            <Button disabled={state.busy} onClick={() => setDialog(null)}>
              Đóng
            </Button>
            <Button
              variant="primary"
              disabled={!dialogValid || !ack}
              loading={state.busy}
              onClick={async () => {
                if (dialog && dialogValid && (await signing.sign(dialog.step, dialog.box, dialog.key)))
                  setDialog(null);
              }}
            >
              {dialog?.step === 1 ? 'Ký số chuyển Trưởng khoa' : 'Ký số & gửi CTSV'}
            </Button>
          </>
        }
      >
        <p>
          {dialog?.step === 1
            ? 'Sau khi ký, nội dung báo cáo sẽ khóa; báo cáo chuyển sang Trưởng khoa để ký gửi CTSV.'
            : 'Sau khi ký, báo cáo hoàn tất và gửi CTSV cùng toàn bộ kiến nghị gốc. Nội dung sẽ được lưu cố định.'}
        </p>
        <p>Toàn bộ {totalCount} kiến nghị được gửi kèm báo cáo lên CTSV.</p>
        {state.error && (
          <Banner
            tone="danger"
            title="Chưa hoàn tất ký số"
            action={
              state.blocked ? (
                <Button disabled={busy} onClick={() => void signing.readLatest()}>
                  Tải lại trạng thái mới nhất
                </Button>
              ) : undefined
            }
          >
            {state.error}
          </Banner>
        )}
        <CheckboxRow
          label="Tôi đã xem PDF và xác nhận nội dung báo cáo cùng toàn bộ kiến nghị gửi CTSV"
          checked={ack}
          disabled={!dialogValid || state.busy}
          onChange={setAck}
        />
      </Modal>
    </Card>
  );
}
