import { useCallback, useEffect, useRef, useState } from 'react';
import type { AssignmentsApi } from '../../api/assignments';
import type { Draft, Faculty, SchoolClass } from '../../types/assignments';
import {
  activeClassSnapshot,
  matchingContent,
  saveBody,
  statusLabels,
  statusTones,
  submitReadiness,
} from '../../model/draft.mjs';
import { assignmentError } from '../../api/errors';
import { formatTime } from '../Controls';
import { IndustryAssignments } from './IndustryAssignments';
import { AssignmentActionDialog } from './AssignmentActionDialog';
import { Badge, Banner, Button, Card, Modal, Textarea, Table, StateView } from '../../ui';
import type { Tone } from '../../ui';
import styles from '../../pages/Assignments.module.css';
type Confirmation = 'submit' | 'leave' | 'discard' | 'empty-save' | 'remote' | null;
export function DraftEditor({
  api,
  initial,
  faculty,
  back,
  saved,
  recheck,
  onInherit,
}: {
  api: AssignmentsApi;
  initial: Draft;
  faculty: Faculty;
  back: () => void;
  saved: (draft: Draft) => void;
  recheck: () => void;
  onInherit?: () => void;
}) {
  const [base, setBase] = useState(initial),
    [draft, setDraft] = useState(initial),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState('');
  const [conflict, setConflict] = useState(false),
    [remote, setRemote] = useState<Draft | null>(null),
    [blocked, setBlocked] = useState(false),
    [confirm, setConfirm] = useState<Confirmation>(null),
    [missingCodes, setMissingCodes] = useState<string[]>([]);
  const feedback = useRef<HTMLDivElement>(null);
  const dirty = draft.trangThai === 'NHAP' && !matchingContent(draft, base);
  const writable = faculty.duocLapNhap && draft.trangThai === 'NHAP' && !blocked;
  const readiness = submitReadiness(draft, base, faculty, dirty);
  const coverageComplete =
    readiness.requiredCount > 0 &&
    readiness.missingCount === 0 &&
    !readiness.hasInvalidReference &&
    readiness.assignedCount === readiness.requiredCount;
  useEffect(() => {
    if (error || notice) {
      feedback.current?.scrollIntoView({ block: 'nearest' });
      feedback.current?.focus();
    }
  }, [error, notice]);
  useEffect(() => {
    const unload = (e: BeforeUnloadEvent) => {
      if (dirty || busy) {
        e.preventDefault();
        e.returnValue = '';
      }
    };
    const leave = (e: Event) => {
      if (dirty || busy) {
        e.preventDefault();
        setError(
          busy
            ? 'Đang xử lý yêu cầu. Hãy chờ kết quả trước khi rời trang.'
            : 'Có thay đổi chưa lưu. Hãy lưu hoặc bỏ thay đổi trước khi rời trang.'
        );
      }
    };
    window.addEventListener('beforeunload', unload);
    window.addEventListener('shcn-leave', leave);
    return () => {
      window.removeEventListener('beforeunload', unload);
      window.removeEventListener('shcn-leave', leave);
    };
  }, [dirty, busy]);
  const failure = useCallback((e: unknown) => {
    const v = e as { status?: number };
    if (v.status === 403 || v.status === 404) setBlocked(true);
  }, []);
  function accept(value: Draft) {
    setBase(value);
    setDraft(value);
    setRemote(null);
    setConflict(false);
    setMissingCodes([]);
    saved(value);
  }
  async function save(allowEmpty = false) {
    if (!writable || blocked || conflict || busy) return;
    setError('');
    setNotice('');
    if (!draft.cacPhanCong.length && !allowEmpty) {
      setConfirm('empty-save');
      return;
    }
    let body;
    try {
      body = saveBody(draft);
    } catch (e) {
      setError(assignmentError(e));
      return;
    }
    setBusy(true);
    try {
      accept(await api.save(draft.id, body));
      setNotice('Đã lưu bản nháp và đồng bộ tiến độ.');
      setConfirm(null);
    } catch (e) {
      failure(e);
      setError(assignmentError(e));
      const v = e as { status?: number };
      if (!v.status || v.status === 409 || v.status >= 500) setConflict(true);
    } finally {
      setBusy(false);
    }
  }
  async function submit() {
    if (!readiness.ready || blocked) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const result = await api.submitSpecialist(base.id, base.version);
      accept(result);
      setNotice('Đã chốt và gửi Chuyên viên CTSV. Danh sách đã khóa.');
      setConfirm(null);
    } catch (e) {
      failure(e);
      setConfirm(null);
      setError(assignmentError(e));
      const v = e as { code?: string; status?: number };
      if (v.code === 'SHCN_CHUA_DU_100_PHAN_TRAM_LOP') {
        // AuthClient deliberately exposes only safe error fields. Obtain the missing-code list from the authorized detail endpoint.
        try {
          const latest = await api.detail(base.id);
          setMissingCodes(latest.lopChuaPhanCong.map(c => c.maLop));
          if (latest.version === base.version) {
            setBase(latest);
            setDraft(latest);
          } else {
            setRemote(latest);
            setConflict(true);
          }
        } catch (readError) {
          failure(readError);
          setError(assignmentError(e) + ' Chưa đọc được danh sách lớp thiếu; hãy đọc bản mới.');
          setConflict(true);
        }
      } else if (!v.status || v.status >= 500 || v.status === 409) setConflict(true);
    } finally {
      setBusy(false);
    }
  }
  async function readRemote() {
    setBusy(true);
    try {
      const value = await api.detail(base.id);
      setRemote(value);
      setNotice(
        matchingContent(value, draft)
          ? 'Nội dung hệ thống khớp bản đang sửa. Kiểm tra trạng thái trước khi dùng bản mới.'
          : 'Đã tải bản hệ thống để đối chiếu; thay đổi đang soạn vẫn được giữ.'
      );
    } catch (e) {
      failure(e);
      setError(assignmentError(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className={styles.workspace}>
      <header className={styles.roundHeader}>
        <Button
          variant="ghost"
          icon="arrow-left"
          disabled={busy}
          onClick={() => (dirty ? setConfirm('leave') : back())}
        >
          Danh sách phân công
        </Button>
        <p className="eyebrow">PHÂN CÔNG GVCN · {faculty.tenKhoa}</p>
        <div className={styles.heading}>
          <h1>
            Phiên bản {draft.phienBan} — Năm học {draft.namHoc}
          </h1>
          <Badge tone={statusTones[draft.trangThai] as Tone}>{statusLabels[draft.trangThai]}</Badge>
        </div>
        <p>
          Cập nhật {formatTime(base.ngayCapNhat)} · {dirty ? 'Có thay đổi chưa lưu' : 'Đã đồng bộ'}
        </p>
      </header>
      <div ref={feedback} tabIndex={-1}>
        {error && (
          <Banner tone="danger" title="Chưa hoàn tất thao tác">
            {error}
            {missingCodes.length > 0 && <p>Lớp còn thiếu: {missingCodes.join(', ')}.</p>}
          </Banner>
        )}
        {notice && <Banner tone="success" title={notice} />}
      </div>
      {blocked ? (
        <StateView
          state="forbidden"
          detail="Quyền hoặc phạm vi đã thay đổi. Dữ liệu đang soạn được giữ nhưng các thao tác đã khóa."
          onRetry={recheck}
        />
      ) : (
        <>
          {draft.trangThai !== 'NHAP' && (
            <Banner
              tone={draft.trangThai === 'DA_THAY_THE' ? 'history' : 'success'}
              title={
                draft.trangThai === 'DA_THAY_THE'
                  ? 'Bản phân công đã được thay thế'
                  : 'Đã gửi Chuyên viên CTSV'
              }
              action={
                onInherit ? (
                  <Button icon="plus" disabled={busy} onClick={onInherit}>
                    Tạo bản điều chỉnh từ bản này
                  </Button>
                ) : undefined
              }
            >
              Thời điểm gửi: {formatTime(draft.ngayGuiChuyenVien)}. Danh sách chỉ đọc; có thể kế thừa để tạo
              một bản nháp mới.
            </Banner>
          )}
          {draft.trangThai === 'NHAP' && (
            <div className={styles.selectionSummary}>
              <div>
                <strong>
                  Đã phân công {readiness.assignedCount} / {readiness.requiredCount} lớp thuộc năm học {draft.namHoc}
                </strong>
                <p>{readiness.ready ? 'Đủ điều kiện chốt gửi.' : readiness.blockingReason}</p>
                <Badge tone={coverageComplete ? 'success' : 'warning'}>
                  {coverageComplete
                    ? 'Đủ 100% lớp'
                    : readiness.missingCount > 0
                      ? `Còn ${readiness.missingCount} lớp chưa phân công`
                      : 'Cần rà soát phân công'}
                </Badge>
              </div>
              {faculty.duocGuiChuyenVien && (
                <Button
                  variant="primary"
                  icon="send"
                  disabled={busy || conflict || !readiness.ready}
                  onClick={() => setConfirm('submit')}
                >
                  Chốt &amp; gửi Chuyên viên CTSV
                </Button>
              )}
            </div>
          )}
          {(draft.phienBan > 1 || draft.maDanhSachTruoc || draft.lyDoDieuChinh) && (
            <Card title="Thông tin phân công">
              <div className={styles.cardBody}>
                {writable ? (
                  <Textarea
                    label="Lý do điều chỉnh"
                    value={draft.lyDoDieuChinh ?? ''}
                    maxLength={4000}
                    disabled={busy || conflict}
                    hint="Không bắt buộc · Tối đa 4000 ký tự"
                    onChange={e => {
                      setDraft(d => ({ ...d, lyDoDieuChinh: e.target.value }));
                      setNotice('');
                    }}
                  />
                ) : (
                  <p>{draft.lyDoDieuChinh || 'Không có lý do điều chỉnh.'}</p>
                )}
                {draft.maDanhSachTruoc && (
                  <p>Kế thừa từ bản phân công trước. Nội dung bản nguồn được giữ nguyên.</p>
                )}
              </div>
            </Card>
          )}
          <IndustryAssignments
            api={api}
            cacheRevision={base}
            faculty={draft.maKhoa}
            rows={draft.cacPhanCong}
            activeClasses={activeClassSnapshot(base) as SchoolClass[]}
            writable={writable}
            disabled={busy || conflict}
            onFailure={failure}
            onChange={rows => {
              setDraft(d => ({ ...d, cacPhanCong: rows }));
              setNotice('');
            }}
          />
          {conflict && (
            <Card title="Đối chiếu với bản trên hệ thống">
              <div className={styles.cardBody}>
                <Banner tone="warning" title="Chưa gửi lại yêu cầu ghi">
                  Bản đã thay đổi hoặc kết quả ghi chưa rõ. Hãy đọc bản mới để đối chiếu.
                </Banner>
                <Button icon="refresh-cw" disabled={busy} onClick={() => void readRemote()}>
                  Đọc bản mới
                </Button>
                {remote && (
                  <>
                    <p>
                      {statusLabels[remote.trangThai]} · {remote.cacPhanCong.length} lớp · Cập nhật {formatTime(remote.ngayCapNhat)}
                    </p>
                    <Table
                      caption="So sánh phân công"
                      rows={[...new Set([...draft.cacPhanCong, ...remote.cacPhanCong].map(r => r.maLop))]}
                      rowKey={code => code}
                      columns={[
                        { key: 'class', label: 'Lớp', render: code => code },
                        {
                          key: 'local',
                          label: 'GVCN đang soạn',
                          render: code => draft.cacPhanCong.find(r => r.maLop === code)?.maGiaoVien ?? '—',
                        },
                        {
                          key: 'remote',
                          label: 'GVCN hệ thống',
                          render: code => remote.cacPhanCong.find(r => r.maLop === code)?.maGiaoVien ?? '—',
                        },
                        {
                          key: 'notes',
                          label: 'Ghi chú đang soạn / hệ thống',
                          render: code =>
                            `${draft.cacPhanCong.find(r => r.maLop === code)?.ghiChu || '—'} / ${remote.cacPhanCong.find(r => r.maLop === code)?.ghiChu || '—'}`,
                        },
                      ]}
                    />
                    <p>Lý do hệ thống: {remote.lyDoDieuChinh || '—'}</p>
                    <Button disabled={busy} onClick={() => setConfirm('remote')}>
                      Dùng bản hệ thống
                    </Button>
                  </>
                )}
              </div>
            </Card>
          )}
          {writable && (
            <footer className={`${styles.workspaceFooter} ${dirty ? styles.dirtyFooter : ''}`}>
              <span role="status">{dirty ? 'Có thay đổi chưa lưu' : 'Đã đồng bộ'}</span>
              <div className={styles.actions}>
                <Button disabled={busy || !dirty} onClick={() => setConfirm('discard')}>
                  Bỏ thay đổi
                </Button>
                <Button
                  variant="primary"
                  icon="save"
                  loading={busy}
                  disabled={conflict || !dirty}
                  onClick={() => void save()}
                >
                  Lưu nháp
                </Button>
              </div>
            </footer>
          )}
        </>
      )}
      {confirm === 'submit' && (
        <AssignmentActionDialog
          title="Chốt & gửi Chuyên viên CTSV"
          busy={busy}
          onClose={() => setConfirm(null)}
          footer={
            <>
              <Button disabled={busy} onClick={() => setConfirm(null)}>
                Kiểm tra lại
              </Button>
              <Button
                variant="primary"
                icon="send"
                loading={busy}
                disabled={!readiness.ready || blocked || conflict}
                onClick={() => void submit()}
              >
                Chốt &amp; gửi
              </Button>
            </>
          }
        >
          <dl className={styles.recordMeta}>
            <div>
              <dt>Năm học</dt>
              <dd>{base.namHoc}</dd>
            </div>
            <div>
              <dt>Phiên bản</dt>
              <dd>{base.phienBan}</dd>
            </div>
            <div>
              <dt>Tiến độ</dt>
              <dd>
                {readiness.assignedCount} / {readiness.requiredCount} lớp
              </dd>
            </div>
          </dl>
          <Banner tone="warning" title="Danh sách sẽ khóa sau khi gửi">
            Không thể sửa, xóa hoặc thu hồi bản đã gửi. Bản đã gửi trước đó của cùng Khoa và năm học sẽ được
            thay thế.
          </Banner>
        </AssignmentActionDialog>
      )}
      {confirm && confirm !== 'submit' && (
        <Modal
          open
          title={
            confirm === 'empty-save'
              ? 'Lưu bản nháp trống?'
              : confirm === 'remote'
                ? 'Dùng bản hệ thống?'
                : 'Bỏ thay đổi chưa lưu?'
          }
          busy={busy}
          onClose={() => setConfirm(null)}
          footer={
            <>
              <Button disabled={busy} onClick={() => setConfirm(null)}>
                Hủy
              </Button>
              <Button
                variant="danger"
                loading={busy}
                disabled={confirm === 'empty-save' && (!writable || blocked || conflict)}
                onClick={() => {
                  if (confirm === 'empty-save') {
                    void save(true);
                    return;
                  }
                  if (confirm === 'remote' && remote) accept(remote);
                  else if (confirm === 'leave') back();
                  else setDraft(base);
                  setConfirm(null);
                }}
              >
                Xác nhận
              </Button>
            </>
          }
        >
          <p>
            {confirm === 'empty-save'
              ? 'Lưu danh sách trống sẽ bỏ hết các phân công đã lưu trong bản nháp.'
              : 'Các thay đổi đang soạn sẽ được bỏ. Dữ liệu đã lưu trên hệ thống vẫn được giữ.'}
          </p>
        </Modal>
      )}
    </div>
  );
}
