import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import type { AuthClient } from '../../../../shared/types/api';
import { PdfViewer } from '../../../../shared/ui/pdf';
import type { ConsolidatedAssignmentsApi } from '../../api/consolidated-assignments';
import type {
  ConsolidatedCoverage,
  ConsolidatedDetail,
  ConsolidatedSave,
} from '../../types/consolidated-assignments';
import {
  detailActions,
  initialConsolidatedTab,
  managedFacultyView,
  saveBody,
  statusLabels,
  statusTones,
  submissionReadiness,
} from '../../model/consolidated-assignments.mjs';
import { formatTime } from '../Controls';
import { ConsolidatedClassBrowser } from './ConsolidatedClassBrowser';
import { ConsolidatedSemesterSelect } from './ConsolidatedSemesterSelect';
import { BghSigningPanel } from './BghSigningPanel';
import { Badge, Banner, Button, Card, CheckboxRow, Table, Tabs, Textarea, Modal } from '../../ui';
import type { Tone } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

type Props = {
  client: AuthClient;
  api: ConsolidatedAssignmentsApi;
  detail: ConsolidatedDetail;
  coverage: ConsolidatedCoverage | null;
  role?: string;
  signingAccess?: boolean;
  busy: boolean;
  blocked: boolean;
  fields: string[];
  canInherit: boolean;
  hasDraft: boolean;
  onBack: () => void;
  onDirty: (dirty: boolean) => void;
  onSave: (body: ConsolidatedSave) => void;
  onSync: () => void;
  onPreview: () => void;
  onSubmit: () => void;
  onDelete: () => void;
  onInherit: () => void;
  onReadLatest: () => void;
  onRefreshSigning: () => Promise<unknown>;
  onSigningDialogChange: (open: boolean) => void;
  actionPanel?: ReactNode;
};
export function ConsolidatedDetailPanel({
  client,
  api,
  detail: rawDetail,
  coverage: rawCoverage,
  role = 'specialist',
  signingAccess = false,
  busy,
  blocked,
  fields,
  canInherit,
  hasDraft,
  onBack,
  onDirty,
  onSave,
  onSync,
  onPreview,
  onSubmit,
  onDelete,
  onInherit,
  onReadLatest,
  onRefreshSigning,
  onSigningDialogChange,
  actionPanel,
}: Props) {
  const view = rawCoverage
    ? managedFacultyView(rawCoverage, rawDetail)
    : { detail: rawDetail, coverage: null, complete: false, hasExcludedClasses: false };
  const detail = view.detail as ConsolidatedDetail,
    coverage = view.coverage as ConsolidatedCoverage;
  const [tab, setTab] = useState(() => initialConsolidatedTab(detail)),
    [classesVisited, setClassesVisited] = useState(false),
    [pdfVisited, setPdfVisited] = useState(false),
    [note, setNote] = useState(detail.ghiChu ?? ''),
    [semester, setSemester] = useState(detail.maHocKy ?? '');
  const [reviewed, setReviewed] = useState(false),
    [editing, setEditing] = useState(false);
  const dirty = note !== (detail.ghiChu ?? '') || semester !== (detail.maHocKy ?? '');
  useEffect(() => {
    setNote(detail.ghiChu ?? '');
    setSemester(detail.maHocKy ?? '');
    setEditing(false);
  }, [detail.id, detail.version]);
  useEffect(() => {
    onDirty(dirty);
    return () => onDirty(false);
  }, [dirty, onDirty]);
  useEffect(() => {
    if (fields.includes('ghiChu') || fields.includes('maHocKy')) setEditing(true);
  }, [fields]);
  useEffect(() => {
    setReviewed(false);
  }, [detail.id, detail.version, detail.tepGoc?.id, dirty, blocked]);
  useEffect(() => {
    if (detail.trangThai === 'NHAP' && detail.tepGoc?.ready) {
      setTab('pdf');
      setPdfVisited(true);
    }
  }, [detail.id, detail.tepGoc?.id, detail.tepGoc?.ready, detail.trangThai]);
  useEffect(() => {
    if (initialConsolidatedTab(detail) === 'pdf') {
      setTab('pdf');
      setPdfVisited(true);
    }
  }, [detail.id, detail.trangThai, detail.canConfirm, detail.canReturn, detail.canSign]);
  const actions = detailActions(detail, { busy, blocked }),
    readiness = submissionReadiness(detail);
  const editable = detail.trangThai === 'NHAP' && detail.canEdit;
  const unready = detail.trangThai === 'NHAP' && !detail.duDieuKienTrinh;
  const blockedOutsideView = unready && view.complete && view.hasExcludedClasses;
  const stale = detail.nguonKhoa.some(row => row.coBanMoiHon || row.trangThai === 'DA_THAY_THE');
  const inputDisabled = busy || blocked;
  const original = detail.tepGoc;
  const bghDossier = ['CHO_BGH_KY', 'CO_HIEU_LUC', 'DA_THAY_THE'].includes(detail.trangThai);
  const pdfContent = bghDossier ? (
    pdfVisited || tab === 'pdf' ? (
      <BghSigningPanel
        continuousReadOnly={role === 'specialist'}
        signingAccess={signingAccess}
        client={client}
        api={api}
        detail={detail}
        busy={busy}
        blocked={blocked}
        onRefresh={onRefreshSigning}
        onDialogChange={onSigningDialogChange}
      />
    ) : null
  ) : (
    <div className={actionPanel ? styles.pdfLayout : styles.stack}>
      <Card
        title="Danh sách phân công GVCN tổng hợp"
        description={
          detail.trangThai === 'NHAP'
            ? 'PDF được sinh trực tiếp từ nguồn các Khoa và danh sách lớp–GVCN. Kiểm tra nội dung trước khi trình.'
            : 'PDF đã chốt khi trình Phó phòng.'
        }
      >
        <div className={styles.padded}>
          {(pdfVisited || role !== 'specialist') && original?.ready ? (
            <PdfViewer
              continuous={role === 'specialist'}
              client={client}
              fileId={original.id}
              title={`Phân công GVCN toàn trường — ${detail.namHoc} — Phiên bản ${detail.phienBan}`}
              fileName={original.tenTep || `phan-cong-gvcn-${detail.namHoc}.pdf`}
            />
          ) : (
            <p className={styles.note}>
              {detail.trangThai === 'NHAP'
                ? 'Hoàn tất nguồn các Khoa, lưu thay đổi rồi bấm Xem trước PDF. Nếu vừa chỉnh sửa hoặc đồng bộ, cần tạo lại bản xem trước.'
                : 'Tệp PDF chưa sẵn sàng. Hãy đọc lại dữ liệu mới nhất để kiểm tra.'}
            </p>
          )}
          {detail.trangThai === 'NHAP' && detail.canSubmit && (
            <div className={styles.stack}>
              {original?.ready && pdfVisited && (
                <CheckboxRow
                  label="Tôi đã xem PDF và kiểm tra nội dung phân công."
                  checked={reviewed}
                  disabled={!actions.submit || dirty}
                  onChange={setReviewed}
                />
              )}
              <div className={styles.actions}>
                <Button icon="file-text" disabled={!actions.submit || dirty} onClick={onPreview}>
                  {original?.ready ? 'Tạo lại PDF xem trước' : 'Xem trước PDF'}
                </Button>
                {original?.ready && (
                  <Button
                    variant="primary"
                    icon="send"
                    disabled={!actions.submit || dirty || !reviewed}
                    onClick={onSubmit}
                  >
                    Trình Phó phòng xác nhận
                  </Button>
                )}
              </div>
            </div>
          )}
        </div>
      </Card>
      {actionPanel && <aside>{actionPanel}</aside>}
    </div>
  );
  if (role !== 'specialist')
    return (
      <div className={styles.workspace}>
        <header className={styles.roundHeader}>
          <Button variant="ghost" icon="arrow-left" disabled={busy} onClick={onBack}>
            Các phiên bản tổng hợp
          </Button>
          <p className="eyebrow">PHÂN CÔNG TỔNG HỢP · NĂM HỌC {detail.namHoc}</p>
          <div className={styles.heading}>
            <h1>Phiên bản {detail.phienBan}</h1>
            {editable && (
              <Button
                size="sm"
                variant="danger"
                icon="trash-2"
                disabled={!actions.remove || dirty}
                onClick={onDelete}
              >
                Xóa bản nháp
              </Button>
            )}
            <Badge tone={statusTones[detail.trangThai] as Tone}>{statusLabels[detail.trangThai]}</Badge>
          </div>
          <p className={styles.context}>
            {detail.maHocKy ? `Học kỳ ${detail.maHocKy}` : 'Áp dụng theo năm học'} · Cập nhật {formatTime(detail.ngayCapNhat)}
          </p>
          {detail.ngayCoHieuLuc && (
            <p className={styles.context}>Hiệu lực từ {formatTime(detail.ngayCoHieuLuc)}</p>
          )}
        </header>
        {detail.trangThai === 'BI_TRA_LAI' && (
          <Banner tone="danger" title="Lý do Phó phòng trả lại">
            {detail.lyDoTraLai}
          </Banner>
        )}
        {pdfContent}
      </div>
    );
  return (
    <div className={styles.workspace}>
      <header className={styles.roundHeader}>
        <Button variant="ghost" icon="arrow-left" disabled={busy} onClick={onBack}>
          Các phiên bản tổng hợp
        </Button>
        <p className="eyebrow">PHÂN CÔNG TỔNG HỢP · NĂM HỌC {detail.namHoc}</p>
        <div className={styles.heading}>
          <h1>Phiên bản {detail.phienBan}</h1>
          {editable && (
            <Button
              size="sm"
              variant="danger"
              icon="trash-2"
              disabled={!actions.remove || dirty}
              onClick={onDelete}
            >
              Xóa bản nháp
            </Button>
          )}
          <Badge tone={statusTones[detail.trangThai] as Tone}>{statusLabels[detail.trangThai]}</Badge>
        </div>
        <p className={styles.context}>
          {detail.maHocKy ? `Học kỳ ${detail.maHocKy}` : 'Áp dụng theo năm học'} · Cập nhật {formatTime(detail.ngayCapNhat)}
        </p>
        {detail.ngayCoHieuLuc && (
          <p className={styles.context}>Hiệu lực từ {formatTime(detail.ngayCoHieuLuc)}</p>
        )}
      </header>
      {detail.trangThai === 'BI_TRA_LAI' && (
        <Banner
          tone="danger"
          title="Lý do Phó phòng trả lại"
          action={
            canInherit ? (
              <Button
                variant="primary"
                icon="plus"
                disabled={busy || blocked || hasDraft}
                onClick={onInherit}
              >
                Tạo phiên bản mới để trình lại
              </Button>
            ) : undefined
          }
        >
          {detail.lyDoTraLai || 'Chưa có nội dung lý do trả lại.'}
          {hasDraft && <p>Năm học đã có bản nháp. Hãy quay về danh sách để mở bản đó.</p>}
        </Banner>
      )}
      <div className={styles.nextStep}>
        <div>
          <div className={styles.nextStepNumbers}>
            <strong>
              Đã tiếp nhận {detail.soKhoaDaGom} / {detail.tongSoKhoaCoLop} khoa
            </strong>
            <span>
              {detail.soLopDaPhanCong} / {detail.tongSoLopToanTruong} lớp đã phân công
            </span>
          </div>
          <p>
            {detail.trangThai === 'NHAP'
              ? blockedOutsideView
                ? 'Các Khoa đã gửi đủ lớp trong phạm vi hiển thị. Chưa thể trình Phó phòng vì dữ liệu lớp ngoài phạm vi này còn cần hoàn thiện.'
                : readiness.reason
              : detail.trangThai === 'CHO_PHO_PHONG_XAC_NHAN'
                ? 'Bản tổng hợp đã khóa nội dung, đang chờ Phó phòng xác nhận.'
                : detail.trangThai === 'CHO_BGH_KY'
                  ? 'Phó phòng đã xác nhận. Bản tổng hợp đang chờ BGH ký số.'
                  : detail.trangThai === 'CO_HIEU_LUC'
                    ? 'Bản phân công đang có hiệu lực.'
                    : detail.trangThai === 'DA_THAY_THE'
                      ? 'Bản này được giữ làm lịch sử.'
                      : 'Tạo phiên bản mới kế thừa để điều chỉnh và trình lại.'}
          </p>
          <Badge tone={view.complete ? 'success' : 'warning'}>
            {detail.soKhoaDaGom === detail.tongSoKhoaCoLop
              ? 'Đủ các Khoa'
              : `Còn ${Math.max(0, detail.tongSoKhoaCoLop - detail.soKhoaDaGom)} khoa chưa gửi`}
          </Badge>
        </div>
        {detail.trangThai === 'NHAP' &&
          detail.canSubmit &&
          (original?.ready && reviewed ? (
            <Button variant="primary" icon="send" disabled={!actions.submit || dirty} onClick={onSubmit}>
              Trình Phó phòng xác nhận
            </Button>
          ) : (
            <Button
              variant="primary"
              icon="file-text"
              disabled={!actions.submit || dirty}
              onClick={() => {
                if (original?.ready) {
                  setTab('pdf');
                  setPdfVisited(true);
                } else onPreview();
              }}
            >
              {original?.ready ? 'Xem & kiểm tra PDF' : 'Tạo & Xem trước PDF'}
            </Button>
          ))}
      </div>
      {unready && (
        <Banner tone="warning" title="Chưa đủ điều kiện trình Phó phòng">
          <p>
            {blockedOutsideView
              ? 'Phạm vi hiển thị đã đủ phân công; dữ liệu lớp ngoài phạm vi này cần được hoàn thiện trước khi trình.'
              : readiness.reason}
          </p>
          {detail.cacKhoaThieu.length > 0 && (
            <p>
              Khoa chưa có nguồn: {detail.cacKhoaThieu
                .map(
                  code =>
                    coverage?.cacKhoa.find(k => k.maKhoa === code)?.tenKhoa ||
                    code ||
                    'Chưa xác định Khoa quản lý'
                )
                .join(', ')}
              .
            </p>
          )}
          {detail.cacLopThieu.length > 0 && <p>Lớp còn thiếu: {detail.cacLopThieu.join(', ')}.</p>}
        </Banner>
      )}
      {dirty && (
        <Banner
          tone="warning"
          title="Có thay đổi chưa lưu"
          action={
            <Button
              disabled={busy}
              onClick={() => {
                setNote(detail.ghiChu ?? '');
                setSemester(detail.maHocKy ?? '');
              }}
            >
              Bỏ thay đổi đang soạn
            </Button>
          }
        >
          Lưu học kỳ và ghi chú trước khi đồng bộ nguồn hoặc trình Phó phòng.
        </Banner>
      )}
      <Tabs
        label="Chi tiết phân công tổng hợp"
        value={tab}
        onChange={value => {
          setTab(value);
          if (value === 'classes') setClassesVisited(true);
          if (value === 'pdf') setPdfVisited(true);
        }}
        items={[
          {
            id: 'overview',
            label: 'Tổng quan & Nguồn các Khoa',
            content: (
              <div className={styles.stack}>
                <Card title="Thông tin bản tổng hợp">
                  <dl className={styles.pinned}>
                    <div>
                      <dt>Năm học</dt>
                      <dd>{detail.namHoc}</dd>
                    </div>
                    <div>
                      <dt>Học kỳ ngữ cảnh</dt>
                      <dd>{detail.maHocKy || 'Không gắn học kỳ'}</dd>
                    </div>
                    <div>
                      <dt>Ngày tạo</dt>
                      <dd>{formatTime(detail.ngayTao)}</dd>
                    </div>
                    <div>
                      <dt>Ngày hiệu lực</dt>
                      <dd>{formatTime(detail.ngayCoHieuLuc)}</dd>
                    </div>
                    {detail.ngayXacNhan && (
                      <div>
                        <dt>Phó phòng xác nhận / trả lại</dt>
                        <dd>{formatTime(detail.ngayXacNhan)}</dd>
                      </div>
                    )}
                    <div>
                      <dt>Nguồn phiên bản</dt>
                      <dd>
                        {detail.maDanhSachTruoc ? 'Kế thừa một bản tổng hợp đã khóa' : 'Bản tổng hợp mới'}
                      </dd>
                    </div>
                  </dl>
                  <div className={styles.padded}>
                    <p className={styles.note}>{detail.ghiChu || 'Không có ghi chú.'}</p>
                    {editable && (
                      <Button
                        size="sm"
                        variant="ghost"
                        icon="pencil"
                        disabled={inputDisabled}
                        onClick={() => setEditing(true)}
                      >
                        Chỉnh sửa học kỳ, ghi chú
                      </Button>
                    )}
                  </div>
                </Card>
                {detail.trangThai === 'NHAP' && stale && (
                  <Banner
                    tone="warning"
                    title="Có bản phân công khoa mới hơn"
                    action={
                      detail.canEdit ? (
                        <Button icon="refresh-cw" disabled={!actions.sync || dirty} onClick={onSync}>
                          Đồng bộ nguồn khoa mới nhất
                        </Button>
                      ) : undefined
                    }
                  >
                    Các bản đã gắn được giữ nguyên đến khi đồng bộ; cần kiểm tra lại nguồn trước khi trình.
                  </Banner>
                )}
                <Card
                  title="Nguồn phân công các Khoa"
                  description="Các bản phân công đã gửi từ Khoa được gắn với phiên bản tổng hợp này. Đồng bộ để tiếp nhận bản mới nhất."
                  action={
                    detail.trangThai === 'NHAP' && detail.canEdit && !stale ? (
                      <Button icon="refresh-cw" disabled={!actions.sync || dirty} onClick={onSync}>
                        Đồng bộ nguồn khoa mới nhất
                      </Button>
                    ) : undefined
                  }
                >
                  {detail.nguonKhoa.length ? (
                    <Table
                      caption="Các bản phân công Khoa đã gom"
                      rows={detail.nguonKhoa}
                      rowKey={row => row.maKhoa}
                      columns={[
                        { key: 'faculty', label: 'Khoa', render: row => row.tenKhoa || row.maKhoa },
                        { key: 'version', label: 'Phiên bản', numeric: true, render: row => row.phienBan },
                        {
                          key: 'sent',
                          label: 'Thời điểm gửi',
                          render: row => formatTime(row.ngayGuiChuyenVien),
                        },
                        {
                          key: 'state',
                          label: 'Nguồn đang gắn',
                          render: row => (
                            <Badge
                              tone={
                                row.coBanMoiHon || row.trangThai === 'DA_THAY_THE' ? 'warning' : 'success'
                              }
                            >
                              {row.trangThai === 'DA_THAY_THE'
                                ? 'Đã thay thế'
                                : row.coBanMoiHon
                                  ? 'Có bản mới hơn'
                                  : 'Bản đã gửi CTSV'}
                            </Badge>
                          ),
                        },
                      ]}
                    />
                  ) : (
                    <p className={styles.padded}>
                      Chưa có bản Khoa đã gửi để tổng hợp. Bạn có thể đồng bộ lại sau khi các Khoa chốt gửi.
                    </p>
                  )}
                </Card>
                {canInherit &&
                  detail.trangThai !== 'BI_TRA_LAI' &&
                  ['CO_HIEU_LUC', 'DA_THAY_THE'].includes(detail.trangThai) && (
                    <Card title="Tạo lần phân công tiếp theo">
                      <div className={styles.padded}>
                        <p>Kế thừa bản này để tạo phiên bản nháp mới trong cùng năm học.</p>
                        <Button icon="plus" disabled={busy || blocked || hasDraft} onClick={onInherit}>
                          Tạo phiên bản kế thừa
                        </Button>
                        {hasDraft && (
                          <p className={styles.note}>
                            Năm học đã có bản nháp. Hãy mở bản đang có trước khi tạo mới.
                          </p>
                        )}
                      </div>
                    </Card>
                  )}
              </div>
            ),
          },
          {
            id: 'classes',
            label: 'Toàn bộ lớp–GVCN',
            content: classesVisited ? (
              <ConsolidatedClassBrowser
                api={api}
                detail={detail}
                coverage={coverage}
                active={tab === 'classes'}
                disabled={busy}
                onDenied={onReadLatest}
              />
            ) : null,
          },
          { id: 'pdf', label: 'Tài liệu PDF', content: pdfContent },
        ]}
      />
      {editing && editable && (
        <Modal
          open
          size="md"
          title="Chỉnh sửa học kỳ và ghi chú"
          busy={busy}
          onClose={() => {
            setEditing(false);
            setNote(detail.ghiChu ?? '');
            setSemester(detail.maHocKy ?? '');
          }}
          footer={
            <>
              <Button
                disabled={busy}
                onClick={() => {
                  setEditing(false);
                  setNote(detail.ghiChu ?? '');
                  setSemester(detail.maHocKy ?? '');
                }}
              >
                Hủy
              </Button>
              <Button
                variant="primary"
                icon="save"
                disabled={!actions.edit || !dirty}
                loading={busy}
                onClick={() => onSave(saveBody(detail, { note, semester }))}
              >
                Lưu thay đổi
              </Button>
            </>
          }
        >
          <div className={styles.stack}>
            <Banner tone="warning" title="Cần xem lại PDF sau khi thay đổi">
              Nguồn các Khoa đã được lưu tự động. Chỉ thay đổi học kỳ hoặc ghi chú tại đây khi cần.
            </Banner>
            <ConsolidatedSemesterSelect
              api={api}
              year={detail.namHoc}
              value={semester}
              onChange={setSemester}
              disabled={inputDisabled}
              error={fields.includes('maHocKy') ? 'Học kỳ không hợp lệ trong năm học.' : undefined}
            />
            <Textarea
              label="Ghi chú"
              value={note}
              maxLength={4000}
              disabled={inputDisabled}
              onChange={event => setNote(event.target.value)}
              hint={`${note.length}/4000 ký tự`}
              error={fields.includes('ghiChu') ? 'Ghi chú tối đa 4000 ký tự.' : undefined}
            />
            {blocked && (
              <Banner
                tone="warning"
                title="Cần đọc lại dữ liệu mới nhất"
                action={<Button onClick={onReadLatest}>Đọc lại dữ liệu mới nhất</Button>}
              >
                Chưa gửi lại thay đổi khi kết quả lần trước chưa rõ.
              </Banner>
            )}
          </div>
        </Modal>
      )}
    </div>
  );
}
