import { useEffect, useRef, useState } from 'react';
import { PdfViewer, type PdfGeometry } from '../../../../shared/ui/pdf';
import type { AuthClient } from '../../../../shared/types/api';
import type { ClassMinutesApi } from '../../api/class-minutes';
import type { MinutesDetail, MinutesDossier } from '../../types/class-minutes';
import { useClassMinutesSigning } from '../../hooks/useClassMinutesSigning';
import {
  minutesError,
  minutesFile,
  minutesReadonly,
  minutesSelectionKey,
  minutesSignStep,
} from '../../model/class-minutes.mjs';
import { Banner, Button, Card, CheckboxRow, Modal, StateView } from '../../ui';
import styles from '../../pages/ClassMinutes.module.css';

type ControlsProps = {
  dossier: MinutesDossier;
  detail: MinutesDetail;
  disabled: boolean;
  selection: PdfGeometry | null;
  page: number;
  onSign: () => void;
  onRead: () => void;
  onReconcile: () => void;
};
export function MinutesSigningControls({
  dossier,
  detail,
  disabled,
  selection,
  page,
  onSign,
  onReconcile,
}: ControlsProps) {
  const step = minutesSignStep(dossier, detail);
  if (minutesReadonly(detail) || dossier.trangThai === 'HOAN_TAT' || (!step && !dossier.choPhepDoiSoat))
    return null;
  return (
    <aside className={styles.signActions}>
      <Card title={step === 2 ? 'GVCN ký hoàn tất' : step === 1 ? 'Lớp trưởng ký số' : 'Đối soát phiên ký'}>
        <div className={styles.stack}>
          {!!step && (
            <>
              <p>
                Xem nội dung và kéo chọn vùng ký bên cột <strong>{step === 1 ? 'Lớp trưởng' : 'GVCN'}</strong> trên PDF.
              </p>
              <p>{selection ? `Đã chọn vùng ký ở trang ${selection.page}.` : 'Chưa chọn vùng ký.'}</p>
              <Button
                variant="primary"
                icon="signature"
                disabled={disabled || !selection || selection.page !== page}
                onClick={onSign}
              >
                {step === 1 ? 'Ký số biên bản' : 'Ký số hoàn tất'}
              </Button>
            </>
          )}
          {dossier.choPhepDoiSoat && (
            <>
              <p>Đối soát phiên hiện tại để kiểm tra và tiếp tục lưu kết quả ký.</p>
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

export function MinutesSigningPanel({
  client,
  api,
  detail,
  pdfOutdated,
  disabled,
  onRefresh,
  onBusyChange,
  onEditLockChange,
  onBeforeRead,
  onAccessLost,
  onPdfAvailable,
  onBackToContent,
}: {
  client: AuthClient;
  api: ClassMinutesApi;
  detail: MinutesDetail;
  pdfOutdated: boolean;
  disabled: boolean;
  onRefresh: () => Promise<unknown>;
  onBusyChange: (busy: boolean) => void;
  onEditLockChange: (locked: boolean) => void;
  onBeforeRead: () => boolean;
  onAccessLost: (status: number) => void;
  onPdfAvailable: (available: boolean) => void;
  onBackToContent: () => void;
}) {
  const signing = useClassMinutesSigning(api, detail.id!, onRefresh),
    { state } = signing,
    dossier = state.dossier,
    file = minutesFile(dossier),
    key = minutesSelectionKey(dossier),
    step = minutesSignStep(dossier, detail);
  const fileKey = JSON.stringify([file?.id, file?.sha256]);
  const [selection, setSelection] = useState<PdfGeometry | null>(null),
    [page, setPage] = useState(1),
    [readyFile, setReadyFile] = useState(''),
    [dialog, setDialog] = useState<{ key: string; box: PdfGeometry; step: number } | null>(null),
    [ack, setAck] = useState(false);
  const busy = disabled || state.busy || state.reading,
    canSelect = !!step && !busy && !state.blocked && !pdfOutdated,
    dialogValid =
      !!dialog && dialog.key === key && dialog.box.page === page && canSelect && readyFile === fileKey;
  const refreshRead = useRef(signing.readLatest);
  refreshRead.current = signing.readLatest;
  useEffect(() => {
    setSelection(null);
    setDialog(null);
    setAck(false);
  }, [key, pdfOutdated]);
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
      void refreshRead.current();
  }, [detail.version, dossier?.version, state.busy, state.reading, state.blocked]);
  useEffect(() => {
    if (!dialog) return;
    const leave = (event: Event) => event.preventDefault();
    window.addEventListener('shcn-leave', leave);
    return () => window.removeEventListener('shcn-leave', leave);
  }, [dialog]);
  async function read() {
    if (!onBeforeRead()) return;
    setSelection(null);
    setDialog(null);
    await signing.readLatest();
  }
  return (
    <Card
      title="PDF biên bản"
      description={
        dossier?.trangThai === 'HOAN_TAT'
          ? 'Biên bản đã có đủ chữ ký của Lớp trưởng và GVCN.'
          : dossier?.tepSauBuoc1
            ? 'PDF đã có chữ ký của Lớp trưởng.'
            : 'Xem PDF và ký số theo bước hiện tại.'
      }
      action={
        !state.reading && dossier?.trangThai !== 'HOAN_TAT' ? (
          <Button size="sm" icon="refresh-cw" disabled={busy} onClick={() => void read()}>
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
            <Button disabled={busy} onClick={() => void read()}>
              Tải lại trạng thái mới nhất
            </Button>
          }
        >
          {state.error}
        </Banner>
      )}
      {dossier?.maLoi && (
        <Banner tone="danger" title="Phiên ký chưa hoàn tất">
          {minutesError({ code: dossier.maLoi })}
        </Banner>
      )}
      {pdfOutdated && (
        <Banner tone="warning" title="Nội dung đã thay đổi">
          Chọn Lưu &amp; Tạo lại PDF trước khi ký số.
        </Banner>
      )}
      {['queued', 'signing'].includes(dossier?.trangThaiKy ?? '') && (
        <Banner title="Đang ký số và lưu PDF">Hệ thống đang cập nhật kết quả. Vui lòng chờ.</Banner>
      )}
      {dossier?.trangThaiKy === 'unknown' && (
        <Banner tone="warning" title="Chưa xác định kết quả ký">
          Tải lại trạng thái hoặc đối soát phiên hiện tại khi được phép.
        </Banner>
      )}
      {state.reading && !dossier ? (
        <StateView state="loading" />
      ) : (
        <div
          className={
            step || (dossier?.choPhepDoiSoat && !minutesReadonly(detail)) ? styles.pdfLayout : styles.pdfOnly
          }
        >
          <div className={styles.pdf}>
            {file?.ready ? (
              <PdfViewer
                client={client}
                fileId={file.id}
                title="Biên bản sinh hoạt lớp"
                fileName={file.tenTep}
                expectedSha256={file.sha256}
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
                  canEdit(detail)
                    ? 'Hoàn tất nội dung rồi chọn Tạo & Xem trước PDF.'
                    : 'PDF sẽ hiển thị khi Lớp trưởng hoàn tất bước tạo biên bản.'
                }
                action={<Button onClick={onBackToContent}>Về tab Nội dung biên bản</Button>}
              />
            )}
          </div>
          {dossier && (
            <MinutesSigningControls
              dossier={dossier}
              detail={detail}
              disabled={busy || state.blocked || pdfOutdated}
              selection={readyFile === fileKey ? selection : null}
              page={page}
              onRead={() => void read()}
              onReconcile={() => void signing.reconcile()}
              onSign={() => {
                if (selection) {
                  setAck(false);
                  setDialog({ key, box: { ...selection }, step });
                }
              }}
            />
          )}
        </div>
      )}
      <Modal
        open={!!dialog}
        title={dialog?.step === 1 ? 'Xác nhận Lớp trưởng ký số' : 'Xác nhận GVCN ký hoàn tất'}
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
                if (dialog && dialogValid) {
                  const ok = await signing.sign(dialog.step, dialog.box, dialog.key);
                  if (ok) setDialog(null);
                }
              }}
            >
              {dialog?.step === 1 ? 'Ký số biên bản' : 'Ký số hoàn tất'}
            </Button>
          </>
        }
      >
        <p>
          {dialog?.step === 1
            ? 'Sau khi Lớp trưởng ký số, biên bản sẽ khóa nội dung và chuyển sang GVCN ký hoàn tất.'
            : 'Sau khi GVCN ký số, biên bản hoàn tất với đủ hai chữ ký.'}
        </p>
        {state.error && (
          <Banner
            tone="danger"
            title="Chưa hoàn tất ký số"
            action={
              state.blocked ? (
                <Button disabled={busy} onClick={() => void read()}>
                  Tải lại trạng thái mới nhất
                </Button>
              ) : undefined
            }
          >
            {state.error}
          </Banner>
        )}
        <CheckboxRow
          label="Tôi đã xem PDF và xác nhận nội dung biên bản"
          checked={ack}
          disabled={!dialogValid || state.busy}
          onChange={setAck}
        />
      </Modal>
    </Card>
  );
}
function canEdit(detail: MinutesDetail) {
  return detail.duocSua && !minutesReadonly(detail);
}
