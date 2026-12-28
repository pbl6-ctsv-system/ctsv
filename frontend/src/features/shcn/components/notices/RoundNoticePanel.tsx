import { useEffect, useMemo, useRef, useState } from 'react';

import type { AuthClient } from '../../../../shared/types/api';
import { PdfViewer } from '../../../../shared/ui/pdf';
import type { PdfGeometry } from '../../../../shared/ui/pdf';
import type { Round } from '../../types/rounds';
import type { RoundNoticeState } from '../../types/round-notices';
import { roundNoticesApi } from '../../api/round-notices';
import { useRoundNotice } from '../../hooks/useRoundNotice';
import {
  canSubmitNotice,
  canSelectNoticePage,
  previewKey,
  noticeScheduleReady,
  validateNoticeFile,
  roundNoticeError,
} from '../../model/round-notice.mjs';
import { roundStates } from '../../model/round.mjs';
import { DeputyNoticeSigningPanel } from './DeputyNoticeSigningPanel';
import { ReturnNoticeDialog } from './ReturnNoticeDialog';

import { Banner, Button, Card, CheckboxRow, Input, Modal, StateView } from '../../ui';
import styles from './RoundNotice.module.css';
type ViewProps = {
  client: AuthClient;
  round: Round;
  state: RoundNoticeState;
  preview: string;
  selection: PdfGeometry | null;
  page: number;
  view: 'signed' | 'original';
  onPreview: (key: string) => void;
  onUpload: (file: File) => void;
  onSubmit: () => void;
  onDelete: () => void;
  onRead: () => void;
  onExcel: () => void;
  onSelection: (box: PdfGeometry | null) => void;
  onPage: (page: number) => void;
  onView: (view: 'signed' | 'original') => void;
  onSign: () => void;
  onReturn: () => void;
  onReconcile: (reason: string) => void;
  verifiedFile?: string;
  onFileReady?: (key: string) => void;
};
export function RoundNoticeView({
  client,
  round,
  state,
  preview,
  selection,
  page,
  view,
  onPreview,
  onUpload,
  onSubmit,
  onDelete,
  onRead,
  onExcel,
  onSelection,
  onPage,
  onView,
  onSign,
  onReturn,
  onReconcile,
  verifiedFile,
  onFileReady,
}: ViewProps) {
  const listing = state.listing,
    dossier = state.dossier,
    n = listing?.hienHanh,
    busy = state.busy || state.reading,
    disabled = busy || state.blocked;
  if (!listing)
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
        detail={state.error}
        onRetry={busy ? undefined : onRead}
      />
    );
  const signed = dossier?.tepDaKy?.ready === true && view === 'signed',
    file = signed ? dossier?.tepDaKy : dossier?.tepGoc;
  const canPrepare = listing.canPrepare && ['NHAP', 'BI_TRA_LAI'].includes(round.trangThai),
    deputy = listing.canApproveSign && dossier?.trangThai === 'CHO_PHO_PHONG_DUYET_KY';
  const bytesReady = verifiedFile === undefined || verifiedFile === (file ? file.id + file.sha256 : '');
  const key = previewKey(n, dossier),
    selectable = deputy && !signed && !disabled && canSelectNoticePage(dossier, page, true);
  return (
    <section className={styles.panel} aria-label="Thông báo & Trình ký">
      <div className={styles.toolbar}>
        <div>
          <h2>Thông báo &amp; Trình ký</h2>
          <p>
            {round.tenDot} · Học kỳ {round.maHocKy} · {round.soLopDaXepLich}/{round.tongSoLop} lớp đã xếp lịch
          </p>
        </div>
        {listing.canPrepare === true && (
          <Button icon="download" disabled={busy} onClick={onExcel}>
            Xuất Excel lịch họp
          </Button>
        )}
      </div>
      {state.error && (
        <Banner
          tone="danger"
          title="Chưa hoàn tất thao tác"
          action={
            <Button disabled={busy} onClick={onRead}>
              Thử đọc lại
            </Button>
          }
        >
          {state.error}
        </Banner>
      )}
      {n?.duLieuLichDaThayDoi && (
        <Banner tone="warning" title="Lịch họp đã thay đổi">
          Ghép lại PDF để cập nhật Phụ lục lịch, sau đó xem trước và trình Phó phòng.
        </Banner>
      )}
      {canPrepare && (
        <Card title="Tải PDF & ghép Phụ lục lịch">
          <div className={styles.uploadBody}>
            <NoticeUploadForm
              key={n?.version ?? 'new'}
              disabled={disabled || !noticeScheduleReady(round)}
              busy={state.busy}
              onUpload={onUpload}
            />
            {canPrepare && !noticeScheduleReady(round) && (
              <p>Hoàn tất mẫu biên bản và xếp đủ lịch cho các lớp trước khi tải PDF.</p>
            )}
            {state.busy && (
              <div role="status">
                <p>Đang xử lý yêu cầu và đọc lại hồ sơ…</p>
                <progress aria-label="Tiến trình ghép và lưu thông báo" />
              </div>
            )}
          </div>
        </Card>
      )}
      {dossier?.tepDaKy?.ready && (
        <Banner tone="success" title="Đã duyệt ký">
          File PDF đã ký được lưu trữ cố định tại bước Phó phòng
        </Banner>
      )}
      <div className={deputy ? styles.signingLayout : styles.documentOnly}>
        <Card title={signed ? 'PDF Thông báo đã ký' : 'Xem trước PDF hợp nhất'}>
          <div className={styles.previewBody}>
            {n && (
              <p className={styles.documentSummary}>
                Thông báo: {n.soTrangThongBao} trang · Phụ lục: {n.tongSoTrang == null ? '—' : Math.max(0, n.tongSoTrang - n.soTrangThongBao)} trang · Phiên
                bản {n.phienBan}
              </p>
            )}
            {dossier?.tepDaKy?.ready && (
              <div className={styles.fileChoices} role="group" aria-label="Chọn bản PDF">
                <Button disabled={busy} aria-pressed={signed} onClick={() => onView('signed')}>
                  Xem PDF đã ký
                </Button>
                <Button disabled={busy} aria-pressed={!signed} onClick={() => onView('original')}>
                  Xem PDF gốc
                </Button>
              </div>
            )}
            {file?.ready ? (
              <PdfViewer
                continuous={!deputy || signed}
                compact
                key={file.id}
                client={client}
                fileId={file.id}
                fileName={file.name}
                expectedSha256={file.sha256}
                onReady={() => onFileReady?.(file.id + file.sha256)}
                title={signed ? 'Thông báo đã ký' : 'Thông báo và Phụ lục lịch'}
                initialPage={deputy ? dossier.soTrangThongBao : 1}
                maxSelectionPage={deputy ? dossier.soTrangThongBao : undefined}
                onPageChange={onPage}
                selectable={selectable}
                selection={selection}
                onSelectionChange={onSelection}
              />
            ) : (
              <StateView
                state="empty"
                title={
                  !listing.canPrepare && !dossier && round.trangThai === 'NHAP'
                    ? 'Đợt đang được Chuyên viên chuẩn bị, chưa trình duyệt ký.'
                    : n
                      ? 'PDF chưa sẵn sàng'
                      : 'Chưa có Thông báo được phép xem'
                }
                detail={
                  !listing.canPrepare && !dossier && round.trangThai === 'NHAP'
                    ? undefined
                    : canPrepare
                      ? 'Chọn PDF Thông báo để ghép với Phụ lục lịch.'
                      : 'Đọc lại hồ sơ sau khi Chuyên viên trình.'
                }
              />
            )}
            {n?.lyDoTraLai && (
              <Banner tone="warning" title="Lý do trả lại">
                {n.lyDoTraLai}
              </Banner>
            )}
            {listing.canSubmit &&
              n?.trangThai === 'NHAP' &&
              ['NHAP', 'BI_TRA_LAI'].includes(round.trangThai) && (
                <CheckboxRow
                  label="Tôi đã xem trước bản PDF hợp nhất (Thông báo + Phụ lục lịch)"
                  checked={!!key && preview === key}
                  disabled={disabled || !key || n.duLieuLichDaThayDoi || !bytesReady}
                  onChange={value => onPreview(value ? key : '')}
                />
              )}
            {n?.trangThai === 'NHAP' && ['NHAP', 'BI_TRA_LAI'].includes(round.trangThai) && (
              <div className={styles.noticeActions}>
                {listing.canSubmit && (
                  <Button
                    variant="primary"
                    disabled={
                      disabled || !bytesReady || !canSubmitNotice(round, n, dossier, listing, preview)
                    }
                    onClick={onSubmit}
                  >
                    Trình Phó phòng duyệt &amp; ký
                  </Button>
                )}
                {canPrepare && (
                  <Button variant="danger" disabled={disabled} onClick={onDelete}>
                    Xóa nháp Thông báo
                  </Button>
                )}
              </div>
            )}
          </div>
        </Card>
        {deputy && (
          <DeputyNoticeSigningPanel
            dossier={dossier}
            page={page}
            selection={selection}
            disabled={disabled}
            signedVisible={signed}
            onSign={onSign}
            onReturn={onReturn}
            onReconcile={onReconcile}
            onRead={onRead}
          />
        )}
      </div>
      <details className={styles.history}>
        <summary>Lịch sử phiên bản ({listing.items.length})</summary>
        {listing.items.length ? (
          <ol>
            {listing.items.map(item => (
              <li key={item.id}>
                <strong>Phiên bản {item.phienBan}</strong> · {roundStates[item.trangThai as keyof typeof roundStates] ?? item.trangThai} · Lần ghép {item.phienBanVanBan}
                {item.lyDoTraLai && <p>Lý do trả lại: {item.lyDoTraLai}</p>}
              </li>
            ))}
          </ol>
        ) : (
          <p>Chưa có phiên bản được phép xem.</p>
        )}
      </details>
    </section>
  );
}

export function NoticeUploadForm({
  disabled,
  busy,
  onUpload,
}: {
  disabled: boolean;
  busy: boolean;
  onUpload: (file: File) => void;
}) {
  const [file, setFile] = useState<File | null>(null),
    [error, setError] = useState('');
  return (
    <form
      className={styles.uploadForm}
      onSubmit={event => {
        event.preventDefault();
        if (file && !disabled && !busy) onUpload(file);
      }}
    >
      <Input
        label="Chọn PDF Thông báo"
        hint="PDF không khóa, tối đa 10 MB."
        type="file"
        accept=".pdf,application/pdf"
        disabled={disabled || busy}
        onChange={event => {
          const selected = event.target.files?.[0];
          setFile(null);
          setError('');
          if (!selected) return;
          try {
            validateNoticeFile(selected);
            setFile(selected);
          } catch (failure) {
            setError(roundNoticeError(failure));
            event.target.value = '';
          }
        }}
      />
      {error && (
        <Banner tone="danger" title="Chưa tải PDF">
          {error}
        </Banner>
      )}
      <Button type="submit" variant="primary" loading={busy} disabled={disabled || busy || !file}>
        Tải PDF &amp; ghép Phụ lục
      </Button>
    </form>
  );
}

export function RoundNoticePanel({
  client,
  round,
  onRefresh,
  onLock,
}: {
  client: AuthClient;
  round: Round;
  onRefresh: (signal?: AbortSignal) => Promise<unknown>;
  onLock: (value: boolean) => void;
}) {
  const api = useMemo(() => roundNoticesApi(client), [client]),
    session = useRoundNotice(api, round.id, onRefresh),
    state = session.state;
  const [preview, setPreview] = useState(''),
    [selection, setSelection] = useState<PdfGeometry | null>(null),
    [page, setPage] = useState(1),
    [view, setView] = useState<'signed' | 'original'>('signed'),
    [error, setError] = useState(''),
    [exporting, setExporting] = useState(false),
    [verifiedFile, setVerifiedFile] = useState('');
  const [dialog, setDialog] = useState<{
      kind: 'sign' | 'return' | 'delete' | 'submit';
      key: string;
      epoch: number;
      box: PdfGeometry | null;
    } | null>(null),
    flight = useRef(false),
    alive = useRef(true);
  const key = previewKey(state.listing?.hienHanh, state.dossier),
    snapshot = JSON.stringify([key, round.version, state.epoch]),
    selected = selection && selection.page === page ? selection : null;
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      onLock(false);
    };
  }, [onLock]);
  useEffect(() => {
    setPreview('');
    setSelection(null);
  }, [snapshot]);
  useEffect(() => {
    setPage(state.dossier?.soTrangThongBao ?? 1);
  }, [state.dossier?.tepGoc?.id]);
  useEffect(() => {
    onLock(state.busy || state.blocked || !!dialog);
    const prevent = (event: Event) => {
      if (state.busy || dialog) event.preventDefault();
    };
    window.addEventListener('shcn-leave', prevent);
    window.addEventListener('beforeunload', prevent);
    return () => {
      window.removeEventListener('shcn-leave', prevent);
      window.removeEventListener('beforeunload', prevent);
    };
  }, [state.busy, state.blocked, dialog, onLock]);
  function open(kind: 'sign' | 'return' | 'delete' | 'submit') {
    if (!state.busy && !state.reading && !state.blocked)
      setDialog({ kind, key: snapshot, epoch: state.epoch, box: selected });
  }
  async function run(action: () => Promise<unknown> | undefined) {
    if (flight.current) return;
    flight.current = true;
    setError('');
    try {
      const ok = await action();
      if (ok && alive.current) setDialog(null);
    } finally {
      flight.current = false;
    }
  }
  function upload(file: File) {
    try {
      validateNoticeFile(file);
      void run(() => session.upload(file));
    } catch (e) {
      setError(roundNoticeError(e));
    }
  }
  async function excel() {
    if (exporting) return;
    setExporting(true);
    setError('');
    try {
      const blob = await api.excel(round.id);
      if (!alive.current) return;
      const url = URL.createObjectURL(blob),
        anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = `lich-hop-shcn-dot-${round.id}.xlsx`;
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 30000);
    } catch (e) {
      if (alive.current) setError(roundNoticeError(e));
    } finally {
      if (alive.current) setExporting(false);
    }
  }
  const stale = !!dialog && dialog.key !== snapshot;
  return (
    <>
      {error && (
        <Banner tone="danger" title="Chưa hoàn tất thao tác">
          {error}
        </Banner>
      )}
      <RoundNoticeView
        verifiedFile={verifiedFile}
        onFileReady={setVerifiedFile}
        client={client}
        round={round}
        state={state}
        preview={preview}
        selection={selected}
        page={page}
        view={view}
        onPreview={setPreview}
        onUpload={upload}
        onSubmit={() => open('submit')}
        onDelete={() => open('delete')}
        onRead={() => {
          if (!flight.current) {
            setDialog(null);
            void session.read();
          }
        }}
        onExcel={() => void excel()}
        onSelection={setSelection}
        onPage={value => {
          setPage(value);
          setSelection(null);
        }}
        onView={value => {
          setView(value);
          setSelection(null);
        }}
        onSign={() => open('sign')}
        onReturn={() => open('return')}
        onReconcile={reason => void run(() => session.reconcile(reason))}
      />
      {exporting && <p role="status">Đang tải Excel lịch họp…</p>}
      {dialog?.kind === 'return' && (
        <ReturnNoticeDialog
          busy={state.busy}
          error={state.error}
          stale={stale}
          onClose={() => {
            if (!flight.current) setDialog(null);
          }}
          onConfirm={reason => {
            if (!stale) void run(() => session.returnNotice(reason));
          }}
        />
      )}
      {dialog && dialog.kind !== 'return' && (
        <Modal
          open
          busy={state.busy}
          title={
            dialog.kind === 'sign'
              ? 'Xác nhận duyệt & ký số'
              : dialog.kind === 'delete'
                ? 'Xóa nháp Thông báo'
                : 'Trình Phó phòng duyệt & ký'
          }
          onClose={() => {
            if (!flight.current) setDialog(null);
          }}
          footer={
            <>
              <Button disabled={state.busy} onClick={() => setDialog(null)}>
                Đóng
              </Button>
              <Button
                variant={dialog.kind === 'delete' ? 'danger' : 'primary'}
                disabled={state.busy || state.blocked || stale}
                loading={state.busy}
                onClick={() =>
                  void run(() =>
                    dialog.kind === 'sign' && dialog.box
                      ? session.sign(dialog.box, key)
                      : dialog.kind === 'delete'
                        ? session.remove()
                        : session.submit(preview)
                  )
                }
              >
                Xác nhận {dialog.kind === 'sign' ? 'ký số' : dialog.kind === 'delete' ? 'xóa nháp' : 'trình ký'}
              </Button>
            </>
          }
        >
          <p>
            {dialog.kind === 'sign'
              ? `Bạn xác nhận ký bản PDF đang xem, tại vùng đã chọn ở trang ${dialog.box?.page}. File đã ký được lưu cố định tại bước Phó phòng.`
              : dialog.kind === 'delete'
                ? 'Xóa liên kết bản nháp Thông báo khỏi đợt. Hồ sơ và tệp vẫn được lưu cho lịch sử.'
                : 'Bản PDF và Phụ lục lịch đã xem sẽ được chốt để Phó phòng duyệt và ký.'}
          </p>
          {(stale || state.error) && (
            <Banner tone="warning" title="Cần kiểm tra lại hồ sơ">
              {state.error || 'Hồ sơ đã thay đổi. Đóng hộp thoại và kiểm tra PDF mới nhất.'}
            </Banner>
          )}
        </Modal>
      )}
    </>
  );
}
