import { useEffect, useId, useState } from 'react';
import type { AssignmentsApi } from '../../api/assignments';
import type { Draft, Summary, VersionPage } from '../../types/assignments';
import { createBody, inheritedStatuses, statusLabels } from '../../model/draft.mjs';
import { assignmentError } from '../../api/errors';
import { Button, Modal, Textarea, Select, Pager, StateView, Banner } from '../../ui';
import { YearCombobox } from './YearCombobox';
import styles from '../../pages/Assignments.module.css';
export function CreateDraft({
  api,
  faculty,
  year: initialYear,
  years,
  initialSource,
  canPrepare,
  recheck,
  close,
  created,
}: {
  api: AssignmentsApi;
  faculty: string;
  year: string;
  years: string[];
  initialSource?: Summary;
  canPrepare: boolean;
  recheck: () => void;
  close: () => void;
  created: (draft: Draft) => void;
}) {
  const formId = useId();
  const [year, setYear] = useState(initialYear),
    [inherit, setInherit] = useState(!!initialSource),
    [sourceYear, setSourceYear] = useState(initialSource?.namHoc ?? ''),
    [page, setPage] = useState(0),
    [source, setSource] = useState<string | null>(initialSource?.id ?? null);
  const [sources, setSources] = useState<VersionPage | null>(null),
    [loading, setLoading] = useState(false),
    [sourceError, setSourceError] = useState(''),
    [retry, setRetry] = useState(0);
  const [reason, setReason] = useState(''),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [uncertain, setUncertain] = useState(false),
    [existing, setExisting] = useState<Draft | null>(null),
    [blocked, setBlocked] = useState(false);
  useEffect(() => {
    if (!inherit) return;
    const abort = new AbortController();
    setLoading(true);
    setSources(null);
    setSourceError('');
    api
      .versions(faculty, sourceYear || undefined, page, undefined, abort.signal)
      .then(v => {
        if (!abort.signal.aborted) setSources(v);
      })
      .catch(e => {
        if (!abort.signal.aborted) {
          setSourceError(assignmentError(e));
          if ([403, 404].includes((e as { status: number }).status)) setBlocked(true);
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, faculty, inherit, sourceYear, page, retry]);
  async function create() {
    if (!canPrepare || blocked || busy || uncertain) return;
    setError('');
    let body;
    try {
      if (inherit && !source) throw new Error('Chọn một bản đã khóa để kế thừa.');
      body = createBody(faculty, year, inherit ? source : null, reason, years);
    } catch (e) {
      setError(assignmentError(e));
      return;
    }
    setBusy(true);
    try {
      created(await api.create(body));
    } catch (e) {
      const failure = e as { status?: number; code?: string };
      setError(assignmentError(e));
      if (failure.status === 403 || failure.status === 404) setBlocked(true);
      if (!failure.status || failure.status >= 500 || failure.code === 'SHCN_DA_CO_BAN_NHAP')
        setUncertain(true);
    } finally {
      setBusy(false);
    }
  }
  async function reconcile() {
    setBusy(true);
    try {
      const result = await api.versions(faculty, year);
      const found = result.items.find(r => r.trangThai === 'NHAP');
      if (found) setExisting(await api.detail(found.id));
      else if (!result.coBanNhap) {
        setUncertain(false);
        setError('Chưa có bản nháp cho năm học này. Kiểm tra thông tin rồi chủ động tạo lại.');
      } else setError('Đã có bản nháp. Đóng hộp thoại và mở bản nháp từ danh sách để đối chiếu.');
    } catch (e) {
      setError(assignmentError(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <Modal
      open
      size="md"
      title="Tạo phân công GVCN"
      busy={busy}
      onClose={close}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            Hủy
          </Button>
          <Button
            variant="primary"
            type="submit"
            form={formId}
            loading={busy}
            disabled={blocked || !canPrepare || uncertain || !years.includes(year) || (inherit && !source)}
            icon="plus"
          >
            Tạo bản nháp
          </Button>
        </>
      }
    >
      <form
        id={formId}
        onSubmit={e => {
          e.preventDefault();
          void create();
        }}
      >
        <fieldset disabled={busy || uncertain || blocked || !canPrepare} className={styles.fieldset}>
          <YearCombobox label="Năm học" value={year} known={years} required onChange={setYear} />
          <fieldset className={styles.fieldset}>
            <legend>Cách tạo</legend>
            <div className={styles.scopeOptions}>
              <label className={styles.scopeOption}>
                <input
                  type="radio"
                  name="create-mode"
                  checked={!inherit}
                  onChange={() => setInherit(false)}
                />
                <span>
                  <strong>Tạo bản nháp trống</strong>
                  <small>Phân công GVCN từ danh sách lớp của Khoa.</small>
                </span>
              </label>
              <label className={styles.scopeOption}>
                <input type="radio" name="create-mode" checked={inherit} onChange={() => setInherit(true)} />
                <span>
                  <strong>Kế thừa từ bản đã khóa</strong>
                  <small>Cùng năm học hoặc năm học khác của Khoa.</small>
                </span>
              </label>
            </div>
          </fieldset>
          {inherit && (
            <div className={styles.sourceList}>
              <Select
                label="Năm học bản nguồn"
                value={sourceYear}
                onChange={e => {
                  setSourceYear(e.target.value);
                  setPage(0);
                  setSource(null);
                }}
              >
                <option value="">Tất cả năm học, gồm lịch sử</option>
                {years.map(y => (
                  <option key={y}>{y}</option>
                ))}
              </Select>
              {loading ? (
                <StateView state="loading" />
              ) : sourceError ? (
                <StateView state="error" detail={sourceError} onRetry={() => setRetry(v => v + 1)} />
              ) : (
                sources && (
                  <>
                    {!sources.items.some(s => inheritedStatuses.has(s.trangThai)) && (
                      <Banner title="Trang này chưa có bản nguồn phù hợp">
                        Chỉ chọn bản đã gửi chuyên viên hoặc đã thay thế. Bạn có thể xem trang khác.
                      </Banner>
                    )}
                    {(initialSource &&
                    source === initialSource.id &&
                    !sources.items.some(s => s.id === initialSource.id)
                      ? [initialSource, ...sources.items]
                      : sources.items
                    )
                      .filter(s => inheritedStatuses.has(s.trangThai))
                      .map(s => (
                        <label className={styles.scopeOption} key={s.id}>
                          <input
                            type="radio"
                            name="source"
                            checked={source === s.id}
                            onChange={() => setSource(s.id)}
                          />
                          <span>
                            <strong>
                              {s.namHoc} · Phiên bản {s.phienBan}
                            </strong>
                            <small>
                              {statusLabels[s.trangThai]} · {s.soLop} lớp
                            </small>
                          </span>
                        </label>
                      ))}
                    <Pager
                      page={sources.page}
                      total={sources.totalElements}
                      size={sources.size}
                      disabled={busy}
                      onChange={p => {
                        setPage(p);
                        setSource(null);
                      }}
                    />
                  </>
                )
              )}
            </div>
          )}
          <Textarea
            label="Lý do điều chỉnh / kế thừa"
            value={reason}
            maxLength={4000}
            hint={`${reason.length}/4000 ký tự · Không bắt buộc`}
            onChange={e => setReason(e.target.value)}
          />
        </fieldset>
      </form>
      {(blocked || !canPrepare) && (
        <StateView
          state="forbidden"
          detail="Quyền lập nháp đã thay đổi. Thông tin đang nhập được giữ."
          onRetry={() => {
            void api
              .scope()
              .then(v => {
                setBlocked(!v.khoa.some(k => k.maKhoa === faculty && k.duocLapNhap && k.coTheChon));
                recheck();
              })
              .catch(e => setError(assignmentError(e)));
          }}
        />
      )}
      {error && (
        <Banner tone="danger" title="Chưa tạo được bản nháp">
          {error}
        </Banner>
      )}
      {uncertain && (
        <Banner
          tone="warning"
          title="Cần đối chiếu kết quả tạo"
          action={
            <Button disabled={busy} onClick={() => void reconcile()}>
              Đọc lại danh sách
            </Button>
          }
        >
          Không gửi lại yêu cầu tạo khi chưa xác định kết quả.
        </Banner>
      )}
      {existing && (
        <Banner
          title={`Đã có bản nháp Phiên bản ${existing.phienBan}`}
          action={<Button onClick={() => created(existing)}>Mở để đối chiếu</Button>}
        >
          Bản nháp có thể do người khác tạo. Hãy kiểm tra nội dung trước khi chỉnh sửa.
        </Banner>
      )}
    </Modal>
  );
}
