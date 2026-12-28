import { useEffect, useState } from 'react';
import type { ConsolidatedAssignmentsApi } from '../../api/consolidated-assignments';
import type {
  ConsolidatedCoverage,
  ConsolidatedCreate,
  ConsolidatedPage,
  ConsolidatedStatus,
  ConsolidatedSummary,
} from '../../types/consolidated-assignments';
import {
  consolidatedError,
  createBody,
  statusLabels,
  statusTones,
} from '../../model/consolidated-assignments.mjs';
import { ConsolidatedSemesterSelect } from './ConsolidatedSemesterSelect';
import { Badge, Banner, Button, Modal, Pager, Select, StateView, Textarea } from '../../ui';
import type { Tone } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

type Props = {
  api: ConsolidatedAssignmentsApi;
  years: string[];
  initialYear: string;
  initialSource?: ConsolidatedSummary;
  busy: boolean;
  blocked: boolean;
  error: string;
  fields: string[];
  onClose: () => void;
  onCreate: (body: ConsolidatedCreate) => Promise<boolean>;
  onOpenDraft: (id: string) => void;
  onReadLatest: () => void;
};
export function CreateConsolidatedDialog({
  api,
  years,
  initialYear,
  initialSource,
  busy,
  blocked,
  error,
  fields,
  onClose,
  onCreate,
  onOpenDraft,
  onReadLatest,
}: Props) {
  const [year, setYear] = useState(initialYear),
    [semester, setSemester] = useState(''),
    [note, setNote] = useState(''),
    [sourceKind, setSourceKind] = useState<ConsolidatedStatus | ''>(initialSource?.trangThai ?? ''),
    [source, setSource] = useState<ConsolidatedSummary | null>(initialSource ?? null);
  const [page, setPage] = useState(0),
    [sources, setSources] = useState<ConsolidatedPage | null>(null),
    [sourcesLoading, setSourcesLoading] = useState(false),
    [sourcesError, setSourcesError] = useState('');
  const [eligibility, setEligibility] = useState<ConsolidatedCoverage | null>(null);
  const [draft, setDraft] = useState<ConsolidatedSummary | null>(null),
    [checking, setChecking] = useState(true),
    [checkError, setCheckError] = useState(''),
    [retry, setRetry] = useState(0),
    [formError, setFormError] = useState('');
  useEffect(() => {
    if (!year) {
      setChecking(false);
      return;
    }
    const abort = new AbortController();
    setChecking(true);
    setCheckError('');
    setDraft(null);
    setEligibility(null);
    Promise.all([
      api.list({ namHoc: year, trangThai: 'NHAP', page: 0, size: 1 }, abort.signal),
      api.coverage(year, abort.signal, semester || undefined),
    ])
      .then(([result, gate]) => {
        if (!abort.signal.aborted) {
          if (result.capabilities.canPrepare !== true)
            setCheckError('Bạn chưa có quyền tạo bản tổng hợp trong thời điểm hiện tại.');
          setDraft(result.items[0] ?? null);
          setEligibility(gate);
        }
      })
      .catch(e => {
        if (!abort.signal.aborted) setCheckError(consolidatedError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setChecking(false);
      });
    return () => abort.abort();
  }, [api, year, semester, retry]);
  useEffect(() => {
    if (!year || !sourceKind) {
      setSources(null);
      return;
    }
    const abort = new AbortController();
    setSourcesLoading(true);
    setSourcesError('');
    setSources(null);
    api
      .list({ namHoc: year, trangThai: sourceKind, page, size: 10 }, abort.signal)
      .then(result => {
        if (!abort.signal.aborted) setSources(result);
      })
      .catch(e => {
        if (!abort.signal.aborted) setSourcesError(consolidatedError(e));
      })
      .finally(() => {
        if (!abort.signal.aborted) setSourcesLoading(false);
      });
    return () => abort.abort();
  }, [api, year, sourceKind, page, retry]);
  const canSubmit =
    !!year &&
    years.includes(year) &&
    !checking &&
    !checkError &&
    !draft &&
    eligibility?.duDieuKienTaoMoi === true &&
    !eligibility.banDangXuLy &&
    (eligibility.coThayDoiSoVoiBanHieuLuc || source?.trangThai === 'BI_TRA_LAI') &&
    !busy &&
    !blocked &&
    (!sourceKind || !!source) &&
    note.length <= 4000;
  const options = sources?.items ?? [];
  const shown = source && !options.some(row => row.id === source.id) ? [source, ...options] : options;
  async function submit() {
    if (!canSubmit) return;
    setFormError('');
    try {
      await onCreate(createBody({ year, semester, source, note }));
    } catch (e) {
      setFormError(consolidatedError(e));
    }
  }
  return (
    <Modal
      open
      size="md"
      title={initialSource ? 'Tạo phiên bản kế thừa' : 'Tạo bản tổng hợp mới'}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          {blocked ? (
            <Button onClick={onReadLatest}>Đọc lại dữ liệu mới nhất</Button>
          ) : (
            <Button
              variant="primary"
              icon="plus"
              loading={busy}
              disabled={!canSubmit}
              onClick={() => void submit()}
            >
              Tạo bản tổng hợp
            </Button>
          )}
        </>
      }
    >
      <form
        id="shcn-create-consolidated"
        onSubmit={e => {
          e.preventDefault();
          void submit();
        }}
        className={styles.stack}
      >
        <p>
          Hệ thống gom các bản phân công đã gửi từ các Khoa. Bạn có thể hoàn thiện bản nháp trước khi trình
          Phó phòng.
        </p>
        <Select
          label="Năm học"
          required
          value={year}
          disabled={busy || blocked}
          error={fields.includes('namHoc') ? 'Năm học không còn hợp lệ trong nguồn dữ liệu.' : undefined}
          onChange={e => {
            setYear(e.target.value);
            setSemester('');
            setSource(null);
            setSourceKind('');
            setPage(0);
          }}
        >
          <option value="">Chọn năm học</option>
          {years.map(value => (
            <option key={value} value={value}>
              {value}
            </option>
          ))}
        </Select>
        {checking && <p role="status">Đang kiểm tra bản nháp của năm học…</p>}
        {draft && (
          <Banner
            tone="warning"
            title={`Năm học đã có bản nháp — Phiên bản ${draft.phienBan}`}
            action={
              <Button disabled={busy} onClick={() => onOpenDraft(draft.id)}>
                Mở bản nháp
              </Button>
            }
          >
            Tiếp tục bản đang có hoặc xóa bản nháp trước khi tạo mới.
          </Banner>
        )}
        {eligibility?.banDangXuLy && !draft && (
          <Banner
            tone="neutral"
            title="Năm học đã có bản đang xử lý"
            action={
              <Button disabled={busy} onClick={() => onOpenDraft(eligibility.banDangXuLy!.id)}>
                Mở bản đang xử lý
              </Button>
            }
          >
            {consolidatedError({ code: 'SHCN_DA_CO_BAN_DANG_XU_LY' })}
          </Banner>
        )}
        {eligibility && !eligibility.coThayDoiSoVoiBanHieuLuc && !eligibility.banDangXuLy && (
          <Banner tone="neutral" title="Chưa có thay đổi từ các Khoa">
            Chỉ có thể tiếp tục bằng cách kế thừa một bản bị trả lại nếu hệ thống cho phép.
          </Banner>
        )}
        {checkError && (
          <Banner
            tone="danger"
            title="Chưa xác minh được quyền và bản nháp"
            action={
              <Button disabled={busy} onClick={() => setRetry(v => v + 1)}>
                Thử lại
              </Button>
            }
          >
            {checkError}
          </Banner>
        )}
        <ConsolidatedSemesterSelect
          key={year}
          api={api}
          year={year}
          value={semester}
          onChange={setSemester}
          disabled={busy || blocked}
          error={fields.includes('maHocKy') ? 'Học kỳ phải thuộc năm học đang chọn.' : undefined}
        />
        <Select
          label="Bản nguồn kế thừa"
          value={sourceKind}
          disabled={busy || blocked || !year}
          onChange={e => {
            setSourceKind(e.target.value as ConsolidatedStatus | '');
            setSource(null);
            setPage(0);
          }}
        >
          <option value="">Không kế thừa</option>
          <option value="BI_TRA_LAI">Chọn bản bị trả lại</option>
          <option value="CO_HIEU_LUC">Chọn bản có hiệu lực</option>
          <option value="DA_THAY_THE">Chọn bản đã thay thế</option>
        </Select>
        {!!sourceKind && (
          <fieldset className={styles.sourceChoices} disabled={busy || blocked}>
            <legend>Chọn một phiên bản cùng năm học</legend>
            {sourcesLoading ? (
              <StateView state="loading" />
            ) : sourcesError ? (
              <StateView state="error" detail={sourcesError} onRetry={() => setRetry(v => v + 1)} />
            ) : (
              <>
                {shown.map(row => (
                  <label key={row.id} className={styles.scopeOption}>
                    <input
                      type="radio"
                      name="shcn-consolidated-source"
                      value={row.id}
                      checked={source?.id === row.id}
                      onChange={() => setSource(row)}
                    />
                    <span>
                      <strong>
                        Phiên bản {row.phienBan} · {row.namHoc}
                      </strong>
                      <Badge tone={statusTones[row.trangThai] as Tone}>{statusLabels[row.trangThai]}</Badge>
                      {row.lyDoTraLai && <small>{row.lyDoTraLai}</small>}
                    </span>
                  </label>
                ))}
                {!shown.length && (
                  <p className={styles.note}>
                    Chưa có bản nguồn thuộc trạng thái này. Chọn trạng thái khác hoặc không kế thừa.
                  </p>
                )}
                {sources && (
                  <Pager
                    page={sources.page}
                    size={sources.size}
                    total={sources.totalElements}
                    onChange={setPage}
                    disabled={busy || blocked}
                    label="phiên bản"
                  />
                )}
              </>
            )}
          </fieldset>
        )}
        <Textarea
          label="Ghi chú"
          value={note}
          maxLength={4000}
          disabled={busy || blocked}
          onChange={e => setNote(e.target.value)}
          hint={`${note.length}/4000 ký tự · Không bắt buộc`}
          error={fields.includes('ghiChu') ? 'Ghi chú tối đa 4000 ký tự.' : undefined}
        />
        {(error || formError) && (
          <Banner
            tone={blocked ? 'warning' : 'danger'}
            title={blocked ? 'Cần đọc lại trước khi gửi tiếp' : 'Chưa tạo được bản tổng hợp'}
          >
            {error || formError}
          </Banner>
        )}
      </form>
    </Modal>
  );
}
