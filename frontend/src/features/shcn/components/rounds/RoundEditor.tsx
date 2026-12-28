import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../../shared/types/api';
import { RoundNoticePanel } from '../notices/RoundNoticePanel';
import { RoundPublicationPanel } from '../publication/RoundPublicationPanel';
import type { RoundsApi } from '../../api/rounds';
import type { SchedulesApi } from '../../api/schedules';
import type { SchedulePage } from '../../types/schedules';
import type { Round, RoundInput, RoundResult, Semester, RoundPage, RoundGroups } from '../../types/rounds';
import {
  roundEditorInput,
  audienceDateRange,
  semesterLabel,
  roundWritable,
  roundStates,
  roundTone,
  roundDate,
  validateRound,
  sameRound,
  roundError,
} from '../../model/round.mjs';
import { AsyncChoice } from '../AsyncChoice';
import { RoundAudiences } from './RoundAudiences';
import { audienceSummary } from '../../model/round-audience';
import { isRoundCreationBlocked, unavailableRoundSemester } from '../../model/round-list.mjs';
import { MinutesTemplatePanel } from '../minutes-templates/MinutesTemplatePanel';

import { RoundSchedulePanel } from '../schedules/RoundSchedulePanel';
import { Button, Badge, Banner, Card, Input, Tabs, Table } from '../../ui';
import { formatTime } from '../Controls';
import styles from '../../pages/Rounds.module.css';
export { semesterLabel } from '../../model/round.mjs';

export function RoundEditor({
  api,
  scheduleApi,
  client,
  initial,
  canPrepare,
  back,
  saved,
  blocked,
}: {
  api: RoundsApi;
  scheduleApi?: SchedulesApi;
  client?: AuthClient;
  initial: Round | null;
  canPrepare: boolean;
  back: () => void;
  saved: (r: RoundResult<Round>) => void;
  blocked: () => void;
}) {
  const [base, setBase] = useState(initial),
    [draft, setDraft] = useState<RoundInput>(() => roundEditorInput(initial)),
    [editing, setEditing] = useState(!initial),
    [tab, setTab] = useState(
      canPrepare
        ? 'configuration'
        : initial?.tacVu?.thongBao
          ? 'notice'
          : initial?.tacVu?.xepLich
            ? 'schedule'
            : 'summary'
    );
  const canViewSchedule = base?.tacVu?.xemLich === true && !!scheduleApi;
  const canNotice = base?.tacVu?.thongBao === true && !!client;
  const [semester, setSemester] = useState<Semester | null>(null),
    [audienceReady, setAudienceReady] = useState(false),
    [classCount, setClassCount] = useState<number | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState(''),
    [uncertain, setUncertain] = useState(false),
    [remote, setRemote] = useState<RoundResult<Round> | null>(null),
    [matches, setMatches] = useState<RoundPage | null>(null),
    [groupSummary, setGroupSummary] = useState<RoundGroups | null>(null);
  const errorRef = useRef<HTMLDivElement>(null),
    submitting = useRef(false),
    alive = useRef(true);
  const [scheduleLocked, setScheduleLocked] = useState(false),
    [scheduleRootLoading, setScheduleRootLoading] = useState(false),
    [scheduleRootError, setScheduleRootError] = useState('');
  useEffect(() => {
    if (
      (tab === 'summary' && canPrepare) ||
      (tab === 'schedule' && !canViewSchedule) ||
      (tab === 'notice' && !canNotice) ||
      (!canPrepare && (tab === 'template' || tab === 'configuration'))
    ) {
      setTab(canPrepare ? 'configuration' : canNotice ? 'notice' : canViewSchedule ? 'schedule' : 'summary');
      setScheduleLocked(false);
    }
  }, [tab, canPrepare, canViewSchedule, canNotice]);
  useEffect(() => {
    if (!scheduleLocked)
      setError(current =>
        current === 'Lưu hoặc bỏ thay đổi đang nhập trước khi chuyển màn hình.' ? '' : current
      );
  }, [scheduleLocked]);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    if (error) {
      errorRef.current?.scrollIntoView({ block: 'nearest' });
      errorRef.current?.focus();
    }
  }, [error]);
  const dirty = !sameRound(draft, roundEditorInput(base));
  const writable =
    canPrepare &&
    !scheduleLocked &&
    !scheduleRootLoading &&
    !scheduleRootError &&
    (!base || roundWritable(base));
  useEffect(() => {
    const warn = (e: BeforeUnloadEvent) => {
      if (dirty || busy) e.preventDefault();
    };
    const leave = (e: Event) => {
      if (busy || (dirty && !window.confirm('Bỏ thay đổi chưa lưu?'))) e.preventDefault();
    };
    window.addEventListener('beforeunload', warn);
    window.addEventListener('shcn-leave', leave);
    return () => {
      window.removeEventListener('beforeunload', warn);
      window.removeEventListener('shcn-leave', leave);
    };
  }, [dirty, busy]);
  const loadSemesters = useCallback((q: string, p: number, s: AbortSignal) => api.semesters(q, p, s), [api]);
  const lookupFailure = useCallback((e: unknown) => setError(roundError(e)), []);
  useEffect(() => {
    setGroupSummary(null);
    if (!base || editing || !canPrepare) return;
    const controller = new AbortController();
    void api
      .groups(base.maHocKy, controller.signal)
      .then(value => {
        if (!controller.signal.aborted) setGroupSummary(value);
      })
      .catch(() => {});
    return () => controller.abort();
  }, [api, base?.maHocKy, editing, canPrepare]);
  const scheduleSnapshot = useCallback(
    (page: SchedulePage) =>
      setBase(current =>
        current && current.id === page.dotId
          ? {
              ...current,
              trangThai: page.trangThaiDot,
              trangThaiXepLichTongHop: page.trangThaiXepLichTongHop,
              tongSoLop: page.thongKe.tongSoLop,
              soLopDaXepLich: page.thongKe.soLopDaXepLich,
              soLopLoiXepLich: page.thongKe.soLopLoiXepLich,
            }
          : current
      ),
    []
  );
  const scheduleAccepted = useCallback(
    () => setBase(current => (current ? { ...current, trangThaiXepLichTongHop: 'DANG_XEP_LICH' } : current)),
    []
  );
  const refreshScheduleRound = useCallback(
    async (signal?: AbortSignal) => {
      if (!base) return;
      setScheduleRootLoading(true);
      setScheduleRootError('');
      try {
        const result = await api.detail(base.id, signal);
        if (alive.current && !signal?.aborted) {
          setBase(result.value);
          if (!editing && !dirty) setDraft(roundEditorInput(result.value));
          saved(result);
        }
        return result;
      } catch (failure) {
        if (alive.current && !signal?.aborted) {
          if ((failure as { status?: number }).status === 403) blocked();
          else setScheduleRootError(roundError(failure));
        }
        throw failure;
      } finally {
        if (alive.current && !signal?.aborted) setScheduleRootLoading(false);
      }
    },
    [api, base?.id, editing, dirty, saved, blocked]
  );
  function mayLeave() {
    const allowed = window.dispatchEvent(new Event('shcn-leave', { cancelable: true }));
    if (!allowed) setError('Lưu hoặc bỏ thay đổi đang nhập trước khi chuyển màn hình.');
    return allowed;
  }
  function changeTab(next: string) {
    if (next === tab) return;
    if (dirty) {
      setError('Lưu hoặc bỏ thay đổi cấu hình trước khi chuyển tab.');
      return;
    }
    if (!mayLeave()) return;
    setError('');
    if (editing) setEditing(false);
    setTab(next);
    if (tab === 'schedule' && base) void refreshScheduleRound().catch(() => {});
  }
  function change<K extends keyof RoundInput>(key: K, value: RoundInput[K]) {
    setDraft(d => ({ ...d, [key]: value }));
    setNotice('');
  }
  function accept(result: RoundResult<Round>) {
    setBase(result.value);
    setDraft(roundEditorInput(result.value));
    setEditing(false);
    setUncertain(false);
    setRemote(null);
    saved(result);
  }
  async function submit() {
    if (submitting.current || !writable || uncertain) return;
    setError('');
    setNotice('');
    let input: RoundInput;
    try {
      input = validateRound(draft);
      if (!audienceReady) throw new Error('Hãy tải và kiểm tra đối tượng trước khi lưu.');
      if (!base && (!semester?.phanCongHieuLuc || semester.coDotDangMo))
        throw new Error('Học kỳ chưa đủ điều kiện tạo đợt.');
    } catch (e) {
      setError(roundError(e));
      return;
    }
    submitting.current = true;
    setBusy(true);
    try {
      const { maHocKy, mauBienBan, ...patch } = input;
      const result = base
        ? await api.update(base.id, { ...patch, expectedVersion: base.version })
        : await api.create(input);
      if (!alive.current) return;
      accept(result);
      setNotice(base ? 'Đã lưu thay đổi và đồng bộ lớp.' : 'Đã tạo đợt nháp, đồng bộ lớp và mẫu biên bản.');
    } catch (e) {
      if (!alive.current) return;
      const err = e as { status?: number };
      setError(roundError(e));
      if (err.status === 403) {
        blocked();
        return;
      }
      if (!err.status || err.status >= 500 || err.status === 409) setUncertain(true);
    } finally {
      submitting.current = false;
      if (alive.current) setBusy(false);
    }
  }
  async function readServer() {
    if (submitting.current) return;
    submitting.current = true;
    setBusy(true);
    try {
      if (base) {
        const result = await api.detail(base.id);
        if (alive.current) {
          setRemote(result);
          setError('');
        }
      } else {
        const result = await api.list({ maHocKy: draft.maHocKy });
        if (alive.current) setMatches(result.value);
      }
    } catch (e) {
      if (alive.current) {
        setError(roundError(e));
        if ((e as { status?: number }).status === 403) blocked();
      }
    } finally {
      submitting.current = false;
      if (alive.current) setBusy(false);
    }
  }
  const range = audienceDateRange(draft.doiTuongApDung),
    eligibility = !base && semester?.ma === draft.maHocKy ? semester : null;
  const configuration =
    canPrepare && editing ? (
      <form
        onSubmit={e => {
          e.preventDefault();
          void submit();
        }}
      >
        <Card title="Cấu hình đợt">
          <fieldset className={styles.formGrid} disabled={busy || uncertain || !writable}>
            {base ? (
              <div>
                <strong>Học kỳ</strong>
                <p>
                  {base.tenHocKy ?? base.maHocKy} · {base.namHoc}
                </p>
              </div>
            ) : (
              <AsyncChoice
                label="Học kỳ *"
                value={semester ? semesterLabel(semester) : ''}
                load={loadSemesters}
                itemKey={s => s.ma}
                itemLabel={s => semesterLabel(s) + (s.namHoc ? ' · ' + s.namHoc : '')}
                unavailable={unavailableRoundSemester}
                onFailure={lookupFailure}
                onChoose={s => {
                  if (
                    draft.maHocKy !== s.ma &&
                    draft.doiTuongApDung.length &&
                    !window.confirm('Đổi học kỳ sẽ bỏ các đối tượng đang chọn. Tiếp tục?')
                  )
                    return;
                  setSemester(s);
                  setDraft(d => ({
                    ...d,
                    maHocKy: s.ma,
                    doiTuongApDung: d.maHocKy === s.ma ? d.doiTuongApDung : [],
                  }));
                }}
              />
            )}
            <Input
              label="Tên đợt *"
              required
              maxLength={200}
              value={draft.tenDot}
              onChange={e => change('tenDot', e.target.value)}
            />
            <Input
              label="Tiết ưu tiên bắt đầu *"
              required
              type="number"
              min={1}
              max={16}
              step={1}
              value={draft.tietUuTienDau}
              onChange={e => change('tietUuTienDau', Number(e.target.value))}
            />
            <Input
              label="Tiết ưu tiên kết thúc *"
              required
              type="number"
              min={1}
              max={16}
              step={1}
              value={draft.tietUuTienCuoi}
              onChange={e => change('tietUuTienCuoi', Number(e.target.value))}
            />
          </fieldset>
        </Card>
        {eligibility &&
          (eligibility.phanCongHieuLuc ? (
            <Banner
              tone="success"
              title={'Phân công BGH v' + eligibility.phanCongHieuLuc.phienBan + ' có hiệu lực'}
            >
              Năm học {eligibility.namHoc} · Có hiệu lực {formatTime(eligibility.phanCongHieuLuc.ngayCoHieuLuc)}
            </Banner>
          ) : (
            <Banner tone="danger" title="Chưa có phân công BGH hiệu lực">
              Hoàn tất phân công GVCN năm học {eligibility.namHoc ?? 'đã chọn'} trước khi tạo đợt. <a href="/shcn/phan-cong-tong-hop">Xem phân công tổng hợp</a>
            </Banner>
          ))}
        {eligibility?.coDotDangMo && (
          <Banner tone="warning" title="Học kỳ đã có đợt đang mở">
            Mở đợt nháp hoặc bị trả lại trong danh sách để tiếp tục.
          </Banner>
        )}
        <Card title="Đối tượng áp dụng">
          <div className={styles.audienceBody}>
            <RoundAudiences
              key={draft.maHocKy}
              api={api}
              semester={draft.maHocKy}
              value={draft.doiTuongApDung}
              disabled={busy || uncertain || !writable}
              onChange={v => change('doiTuongApDung', v)}
              onReady={setAudienceReady}
              onCount={setClassCount}
            />
            <p>Trực tuyến mặc định tổ chức qua MS Teams, không xếp phòng.</p>
          </div>
        </Card>
        <dl className={styles.pinned}>
          <div>
            <dt>Khung thời gian tổng quan</dt>
            <dd>
              {roundDate(range.tuNgayTongQuan)} → {roundDate(range.denNgayTongQuan)}
            </dd>
          </div>
          <div>
            <dt>Bản phân công BGH đang gắn</dt>
            <dd>
              {base
                ? 'Phiên bản ' + base.phienBanPhanCongApDung
                : eligibility?.phanCongHieuLuc
                  ? 'Phiên bản ' + eligibility.phanCongHieuLuc.phienBan
                  : 'Chưa có'}
            </dd>
          </div>
          <div>
            <dt>Tổng số lớp sẽ đồng bộ</dt>
            <dd>{classCount === null ? 'Chờ dữ liệu học kỳ' : classCount + ' lớp'}</dd>
          </div>
        </dl>
        {base && dirty && (
          <Banner tone="warning" title="Lịch họp được kiểm tra lại khi lưu">
            Lớp đổi hình thức hoặc có ngày họp ngoài khung mới sẽ được xóa lịch và nhả phòng. Lịch còn hợp lệ
            được giữ nguyên.
          </Banner>
        )}
        {!base && (
          <Banner title="Mẫu biên bản mặc định">
            Đợt mới có sẵn năm mục chuẩn. Bạn có thể chỉnh mẫu trong tab Mẫu biên bản sau khi lưu.
          </Banner>
        )}
        <footer className={styles.footer}>
          <Button
            disabled={busy}
            onClick={() => {
              if (dirty && !window.confirm('Bỏ thay đổi chưa lưu?')) return;
              if (base) {
                setDraft(roundEditorInput(base));
                setEditing(false);
              } else back();
            }}
          >
            Bỏ thay đổi
          </Button>
          <Button
            variant="primary"
            type="submit"
            disabled={
              busy ||
              uncertain ||
              !writable ||
              !audienceReady ||
              (!!base && !dirty) ||
              (!base && (!eligibility?.phanCongHieuLuc || eligibility.coDotDangMo))
            }
          >
            {busy ? 'Đang lưu…' : base ? 'Lưu thay đổi' : 'Lưu nháp'}
          </Button>
        </footer>
      </form>
    ) : base && canPrepare ? (
      <>
        <Card
          className={styles.roundCard}
          title="Cấu hình & Đối tượng"
          action={
            writable ? (
              <Button icon="pencil" onClick={() => setEditing(true)}>
                Sửa thông tin
              </Button>
            ) : undefined
          }
        >
          <dl className={styles.pinned}>
            <div>
              <dt>Tiết ưu tiên</dt>
              <dd>
                {base.tietUuTienDau} – {base.tietUuTienCuoi}
              </dd>
            </div>
            <div>
              <dt>Lớp đã đồng bộ</dt>
              <dd>{base.tongSoLop} lớp</dd>
            </div>
            <div>
              <dt>{canPrepare ? 'Tiến độ xếp lịch' : 'Trạng thái lịch'}</dt>
              <dd>
                {base.soLopDaXepLich}/{base.tongSoLop} lớp
                {canPrepare ? ' · ' + base.soLopLoiXepLich + ' lỗi' : ' đã xếp lịch'}
              </dd>
            </div>
          </dl>
          {renderAudienceTable(base, groupSummary)}
        </Card>
      </>
    ) : null;
  return (
    <div className={'shcn-dut page-stack ' + styles.roundPage}>
      <header className={styles.roundHeader}>
        <Button
          variant="ghost"
          icon="arrow-left"
          disabled={busy}
          onClick={() => {
            if (mayLeave()) back();
          }}
        >
          Danh sách đợt
        </Button>
        <div className="page-heading">
          <div>
            <p className="eyebrow">ĐỢT SHCN{base ? ' · ' + base.maHocKy : ''}</p>
            <h1>{base ? base.tenDot : 'Tạo đợt SHCN'}</h1>
          </div>
          <Badge tone={base ? roundTone(base.trangThai) : 'neutral'}>
            {base ? roundStates[base.trangThai as keyof typeof roundStates] : 'Chưa lưu'}
          </Badge>
        </div>
      </header>
      {error && (
        <div ref={errorRef} tabIndex={-1}>
          <Banner tone="danger" title="Chưa thể hoàn tất">
            {error}
          </Banner>
        </div>
      )}
      {notice && <Banner tone="success" title={notice} />}
      {base && client && base.tacVu?.phatHanh === true && (
        <RoundPublicationPanel
          client={client}
          round={base}
          locked={
            editing ||
            dirty ||
            busy ||
            uncertain ||
            scheduleLocked ||
            scheduleRootLoading ||
            !!scheduleRootError
          }
          onRefresh={refreshScheduleRound}
        />
      )}
      {(scheduleRootLoading || scheduleRootError) && (
        <Banner
          tone="warning"
          title={scheduleRootLoading ? 'Đang đọc lại thông tin đợt' : 'Chưa đọc lại được thông tin đợt'}
          action={
            scheduleRootError ? (
              <Button onClick={() => void refreshScheduleRound().catch(() => {})}>
                Đọc lại thông tin đợt
              </Button>
            ) : undefined
          }
        >
          {scheduleRootError || 'Đợi thông tin mới trước khi chỉnh sửa cấu hình.'}
        </Banner>
      )}
      {canPrepare && scheduleLocked && tab !== 'notice' && (
        <Banner tone="warning" title="Tạm khóa chỉnh sửa đợt">
          Hoàn tất hoặc đối chiếu thao tác ở tab Xếp lịch &amp; Xếp phòng trước khi sửa cấu hình.
        </Banner>
      )}
      {base &&
        canPrepare &&
        !writable &&
        (base.trangThai !== 'DA_PHAT_HANH' || !client) &&
        tab === 'configuration' && (
          <Banner
            tone={base.trangThaiXepLichTongHop === 'DANG_XEP_LICH' ? 'warning' : 'history'}
            title="Chế độ chỉ đọc"
          >
            {base.trangThaiXepLichTongHop === 'DANG_XEP_LICH'
              ? 'Đợt đang chạy xếp lịch. Đợi hoàn tất rồi đọc lại đợt.'
              : 'Trạng thái hiện tại không cho phép chỉnh sửa.'}
          </Banner>
        )}
      {uncertain && (
        <Card title="Đối chiếu kết quả lưu">
          <p>Đọc bản mới trước khi gửi thêm thay đổi.</p>
          <Button disabled={busy} onClick={() => void readServer()}>
            {base ? 'Đọc bản mới' : 'Đối chiếu danh sách'}
          </Button>
          {remote && (
            <>
              <p>
                {sameRound(remote.value, draft)
                  ? 'Nội dung đã khớp bản đang nhập.'
                  : 'Nội dung hệ thống khác bản đang nhập.'} · {remote.value.tenDot}
              </p>
              <Button
                disabled={busy}
                onClick={() => {
                  if (window.confirm('Dùng bản hệ thống và bỏ nội dung đang nhập?')) accept(remote);
                }}
              >
                Dùng bản hệ thống
              </Button>
            </>
          )}
          {matches && (
            <>
              <p>{matches.totalElements} đợt trong học kỳ.</p>
              {matches.items.map(r => (
                <p key={r.id}>
                  {r.tenDot} · {roundStates[r.trangThai as keyof typeof roundStates]}
                </p>
              ))}
              <Button
                disabled={isRoundCreationBlocked(null, matches.items)}
                onClick={() => setUncertain(false)}
              >
                Đã đối chiếu, tiếp tục tạo
              </Button>
            </>
          )}
        </Card>
      )}
      {base ? (
        <Tabs
          label="Chi tiết đợt SHCN"
          value={tab}
          onChange={changeTab}
          items={[
            ...(canPrepare
              ? [
                  { id: 'configuration', label: 'Cấu hình & Đối tượng', content: configuration },
                  {
                    id: 'template',
                    label: 'Mẫu biên bản',
                    content: (
                      <MinutesTemplatePanel
                        active={tab === 'template'}
                        api={api}
                        round={base}
                        canPrepare={canPrepare}
                        writeBlocked={
                          editing ||
                          scheduleLocked ||
                          scheduleRootLoading ||
                          !!scheduleRootError ||
                          base.trangThaiXepLichTongHop === 'DANG_XEP_LICH'
                        }
                        updated={accept}
                      />
                    ),
                  },
                ]
              : [
                  {
                    id: 'summary',
                    label: 'Tổng quan',
                    content: (
                      <Card title="Thông tin đợt">
                        <p>
                          {base.tenHocKy ?? base.maHocKy} · {base.namHoc}
                        </p>
                        <p>
                          {base.soLopDaXepLich}/{base.tongSoLop} lớp đã xếp lịch
                        </p>
                        <p>Chế độ chỉ đọc đối với cấu hình đợt.</p>
                      </Card>
                    ),
                  },
                ]),
            ...(canViewSchedule && scheduleApi
              ? [
                  {
                    id: 'schedule',
                    label: 'Xếp lịch & Xếp phòng',
                    content: (
                      <RoundSchedulePanel
                        api={scheduleApi}
                        round={base}
                        active={tab === 'schedule'}
                        configurationDirty={editing || dirty || uncertain || busy}
                        loadFaculties={api.faculties}
                        onSnapshot={scheduleSnapshot}
                        refreshRound={refreshScheduleRound}
                        onLock={setScheduleLocked}
                        onAccepted={scheduleAccepted}
                      />
                    ),
                  },
                ]
              : []),
            ...(canNotice && client
              ? [
                  {
                    id: 'notice',
                    label: 'Thông báo & Trình ký',
                    content:
                      tab === 'notice' ? (
                        <RoundNoticePanel
                          client={client}
                          round={base}
                          onRefresh={refreshScheduleRound}
                          onLock={setScheduleLocked}
                        />
                      ) : null,
                  },
                ]
              : []),
          ]}
        />
      ) : (
        configuration
      )}
    </div>
  );
}

function renderAudienceTable(base: Round, groupSummary: RoundGroups | null) {
  return (
    <Table
      caption="Đối tượng áp dụng"
      rowKey={g => g.key}
      rows={audienceSummary(base.doiTuongApDung ?? [], groupSummary, base.tongSoLop)}
      columns={[
        { key: 'group', label: 'Đối tượng', render: g => g.name },
        { key: 'count', label: 'Số lớp', numeric: true, render: g => g.count ?? '—' },
        {
          key: 'from',
          label: 'Từ ngày',
          render: g => (g.config.tuNgay ? roundDate(g.config.tuNgay) : 'Nhiều ngày'),
        },
        {
          key: 'until',
          label: 'Đến ngày',
          render: g => (g.config.denNgay ? roundDate(g.config.denNgay) : 'Nhiều ngày'),
        },
        {
          key: 'mode',
          label: 'Hình thức',
          render: g =>
            g.config.hinhThuc === 'ONLINE'
              ? 'Trực tuyến / Ms Teams'
              : g.config.hinhThuc === 'OFFLINE'
                ? 'Trực tiếp (Offline)'
                : 'Nhiều hình thức',
        },
      ]}
    />
  );
}
