import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { EditorialTabs, ModalDialog, PaginationBar, StatePanel, StatusTag, kitStyles as kit } from '../../../shared/ui/kit';
import { PdfViewer } from '../../../shared/ui/pdf';
import { getClass } from '../api/classes';
import { generateDossier, getDossier, getMeeting, listAttendance, saveAttendance, saveMeeting, MEETING_FIELDS, type AttendanceFilter, type AttendanceStatus, type DossierDocument, type Meeting, type MeetingDetail, type MeetingField } from '../api/dossier';
import { classDate, classFailure } from '../classes/classModel';
import { ClassContext } from '../classes/ClassContext';
import { useDrlRead } from '../shared/useDrlRead';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { meetingDraft, meetingPatch, type MeetingDraft } from './meetingModel';
import styles from './Dossier.module.css';
import pageStyles from '../personal/Personal.module.css';
import drl from '../shared/DrlChrome.module.css';
import { SigningPanel } from './SigningPanel';

function hasSigningLayout(document: DossierDocument) {
  return !!document.layoutVersion && document.signingSlots.length > 0
    && document.allowedActions.includes('viewAttachment') && document.file.allowedActions.includes('viewAttachment');
}

export type ClassSection = 'assessment' | 'meeting' | 'dossier';
export const CLASS_TABS = [{ id: 'assessment' as const, label: 'Chấm điểm' }, { id: 'meeting' as const, label: 'Họp lớp' }, { id: 'dossier' as const, label: 'Hồ sơ' }];
type Props = { client: AuthClient; classId: string; section: 'meeting' | 'dossier'; sectionUrl: (section: ClassSection) => string; listUrl: string; onNavigate: (url: string) => void; dossierCreatedAt?: string | null; onDossierState?: (value: string | null | undefined) => void };
const labels: Record<MeetingField, string> = { startedAt: 'Bắt đầu họp', endedAt: 'Kết thúc họp', location: 'Địa điểm', content: 'Nội dung họp', recommendations: 'Kiến nghị' };
const attendanceOptions: { value: AttendanceStatus; label: string }[] = [
  { value: null, label: 'Chưa điểm danh' }, { value: 'PRESENT', label: 'Có mặt' },
  { value: 'EXCUSED_ABSENCE', label: 'Vắng có phép' }, { value: 'UNEXCUSED_ABSENCE', label: 'Vắng không phép' },
];
const blockedRead = (error: Error | undefined) => error instanceof ApiError && [401, 403, 404].includes(error.status);
const uncertain = (error: unknown) => !(error instanceof ApiError) || error.status >= 500;
function dossierFailure(error: unknown): string {
  if (error instanceof ApiError) {
    const messages: Record<string, string> = {
      DRL_DOSSIER_STATE_CONFLICT: 'Thông tin lập hồ sơ đã thay đổi hoặc chưa đầy đủ. Hãy đọc lại thông tin họp, điểm danh và điều kiện lập hồ sơ.',
      DRL_DOSSIER_PDF_LIMIT_EXCEEDED: 'Nội dung làm tệp PDF vượt dung lượng cho phép. Hãy rà soát nội dung họp hoặc liên hệ CTSV.',
    };
    if (messages[error.code]) return messages[error.code];
  }
  return classFailure(error);
}
export function ClassDossierPage({ client, classId, section, sectionUrl, listUrl, onNavigate, dossierCreatedAt, onDossierState }: Props) {
  const [revision, setRevision] = useState(0);
  const [draft, setDraft] = useState<MeetingDraft>();
  const [saved, setSaved] = useState<Meeting>();
  const [changes, setChanges] = useState<Record<string, AttendanceStatus>>({});
  const [query, setQuery] = useState({ keyword: '', status: 'ALL' as AttendanceFilter, page: 0, size: 20 });
  const [keyword, setKeyword] = useState('');
  const [busy, setBusy] = useState(false);
  const [needsRead, setNeedsRead] = useState<'meeting' | 'attendance' | 'dossier'>();
  const [notice, setNotice] = useState<string>();
  const [writeError, setWriteError] = useState<string>();
  const [errors, setErrors] = useState<Partial<Record<MeetingField, string>>>({});
  const [leaveUrl, setLeaveUrl] = useState<string>();
  const [approvedUrl, setApprovedUrl] = useState<string>();
  const [fileId, setFileId] = useState<string>();
  const [signingDocumentId, setSigningDocumentId] = useState<string>();
  const [confirmGeneration, setConfirmGeneration] = useState(false);
  const [focusTarget, setFocusTarget] = useState<string>();
  const writing = useRef(false), active = useRef(true), feedback = useRef<HTMLDivElement>(null);
  const adoptSavedMeeting = useRef(false);
  const cachedMeeting = useRef<MeetingDetail | undefined>(undefined);
  const loadContext = useCallback((signal: AbortSignal) => getClass(client, classId, signal), [client, classId]);
  const context = useDrlRead(loadContext, true, revision);
  const enabled = !!context.data?.scoreVisible;
  const readMeeting = enabled && (section === 'meeting' || needsRead === 'meeting' || needsRead === 'attendance');
  const loadMeeting = useCallback((signal: AbortSignal) => getMeeting(client, classId, signal), [client, classId]);
  const meeting = useDrlRead(loadMeeting, readMeeting, revision);
  const loadRows = useCallback((signal: AbortSignal) => listAttendance(client, classId, query.status, query.keyword, query.page, query.size, signal), [client, classId, query]);
  const rows = useDrlRead(loadRows, readMeeting, revision);
  const loadDossier = useCallback((signal: AbortSignal) => getDossier(client, classId, signal), [client, classId]);
  const dossier = useDrlRead(loadDossier, enabled && (section === 'dossier' || needsRead === 'dossier'), revision);
  const savedDraft = saved ? meetingDraft(saved) : undefined;
  const meetingDirty = !!draft && !!savedDraft && JSON.stringify(draft) !== JSON.stringify(savedDraft);
  const attendanceDirty = Object.keys(changes).length > 0;
  const dirty = meetingDirty || attendanceDirty;
  const denied = blockedRead(context.error) || blockedRead(meeting.error) || blockedRead(rows.error) || blockedRead(dossier.error);
  if (meeting.data) cachedMeeting.current = meeting.data;
  if (denied) cachedMeeting.current = undefined;
  const meetingData = denied ? undefined : meeting.data ?? (section === 'meeting' ? cachedMeeting.current : undefined);
  const canUpdate = !!meeting.data?.allowedActions.includes('update') && !busy && !needsRead;
  const canAttend = canUpdate && !!rows.data?.allowedActions.includes('update');
  const meetingWritable = !!meetingData?.allowedActions.includes('update');
  useDocumentTitle((section === 'meeting' ? 'Họp lớp' : 'Hồ sơ lớp') + ' · Điểm rèn luyện');
  useEffect(() => {
    active.current = true;
    return () => { active.current = false; };
  }, []);
  useEffect(() => {
    // The signing panel refreshes its own document without discarding an unresolved POST.
    if (signingDocumentId && section === 'dossier') return;
    const refresh = () => { if (!writing.current && !document.hidden) setRevision(value => value + 1); };
    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', refresh);
    return () => { window.removeEventListener('focus', refresh); document.removeEventListener('visibilitychange', refresh); };
  }, [signingDocumentId, section]);
  // Only an in-place meeting/dossier switch or an explicitly confirmed exit may bypass the shell guard.
  useDirtyGuard(!approvedUrl && (dirty || busy || !!needsRead));
  useLayoutEffect(() => {
    if (!approvedUrl) return;
    onNavigate(approvedUrl);
    setApprovedUrl(undefined);
  }, [approvedUrl, onNavigate]);
  useEffect(() => {
    if (denied) { setDraft(undefined); setSaved(undefined); setChanges({}); setFileId(undefined); setSigningDocumentId(undefined); setConfirmGeneration(false); }
  }, [denied]);
  useEffect(() => {
    if (denied) onDossierState?.(undefined);
    else if (dossier.data) onDossierState?.(dossier.data.dossierCreatedAt);
    else if (meeting.data) onDossierState?.(meeting.data.dossierCreatedAt);
  }, [denied, dossier.data, meeting.data, onDossierState]);
  useEffect(() => {
    if (meeting.data && (!meetingDirty || needsRead === 'meeting' && adoptSavedMeeting.current)) {
      setSaved(meeting.data.meeting);
      setDraft(meetingDraft(meeting.data.meeting));
    }
    if (needsRead === 'meeting' && meeting.data && !meeting.loading) { adoptSavedMeeting.current = false; setNeedsRead(undefined); }
    if (needsRead === 'attendance' && rows.data && !rows.loading && meeting.data && !meeting.loading) setNeedsRead(undefined);
    if (needsRead === 'dossier' && dossier.data && !dossier.loading) {
      setNeedsRead(undefined);
      if (dossier.data.dossierCreatedAt) {
        setNotice('Hồ sơ đã được lập. Đã đối chiếu bộ văn bản trên máy chủ.');
        setWriteError(undefined);
      }
    }
  }, [meeting.data, meeting.loading, rows.data, rows.loading, dossier.data, dossier.loading, needsRead, meetingDirty]);
  useEffect(() => {
    if (!rows.data) return;
    setChanges(previous => {
      const matching = rows.data!.items.filter(row => Object.hasOwn(previous, row.ballotId) && previous[row.ballotId] === row.attendanceStatus);
      if (!matching.length) return previous;
      const next = { ...previous };
      for (const row of matching) delete next[row.ballotId];
      return next;
    });
  }, [rows.data]);
  useEffect(() => { if (notice || writeError) feedback.current?.scrollIntoView({ block: 'nearest' }); }, [notice, writeError]);
  useEffect(() => {
    if (meeting.loading || denied) return;
    const field = MEETING_FIELDS.find(key => errors[key]);
    if (field) document.getElementById('drl-meeting-' + field)?.focus();
  }, [errors, meeting.loading, denied]);
  useEffect(() => {
    if (section !== 'meeting' || meeting.loading || !meetingData || !focusTarget) return;
    const target = document.getElementById(focusTarget);
    if (target) { target.focus(); target.scrollIntoView({ block: 'nearest' }); setFocusTarget(undefined); }
  }, [section, meeting.loading, meetingData, draft, focusTarget]);
  function openMeeting(field?: MeetingField, unmarked = true) {
    if (writing.current) return;
    setFocusTarget(field ? 'drl-meeting-' + field : 'drl-attendance-title');
    if (!field) { setKeyword(''); setQuery({ keyword: '', status: unmarked ? 'UNMARKED' : 'ALL', page: 0, size: query.size }); }
    navigate(sectionUrl('meeting'), false);
  }
  function navigate(url: string, leaving = true) {
    if (writing.current) return;
    if (!leaving) setApprovedUrl(url);
    else if (dirty) setLeaveUrl(url);
    else onNavigate(url);
  }
  function link(event: MouseEvent<HTMLAnchorElement>, url: string) {
    if (isPlainClick(event)) { event.preventDefault(); navigate(url); }
  }
  function refresh() { setRevision(value => value + 1); }
  function discardMeeting(meeting: Meeting) {
    setSaved(meeting);
    setDraft(meetingDraft(meeting));
    setErrors({});
  }
  async function write(kind: 'meeting' | 'attendance' | 'dossier') {
    if (writing.current || needsRead || denied) return;
    if (kind === 'meeting' && (!canUpdate || !draft || !saved || !meetingDirty)) return;
    if (kind === 'attendance' && (!canAttend || !attendanceDirty)) return;
    if (kind === 'dossier' && (dirty || !dossier.data?.allowedActions.includes('generateDossier'))) return;
    const prepared = kind === 'meeting' && draft && saved ? meetingPatch(draft, saved) : undefined;
    if (kind === 'meeting' && prepared && !prepared.body) {
      setErrors(prepared.errors);
      const field = MEETING_FIELDS.find(key => prepared.errors[key]);
      if (field) document.getElementById('drl-meeting-' + field)?.focus();
      return;
    }
    writing.current = true;
    setBusy(true); setNotice(undefined); setWriteError(undefined); setErrors({});
    try {
      if (kind === 'meeting') await saveMeeting(client, classId, prepared!.body!);
      else if (kind === 'attendance') await saveAttendance(client, classId, Object.entries(changes).map(([ballotId, attendanceStatus]) => ({ ballotId, attendanceStatus })));
      else await generateDossier(client, classId);
      if (!active.current) return;
      adoptSavedMeeting.current = kind === 'meeting';
      if (kind === 'attendance') setChanges({});
      setNotice(kind === 'meeting' ? 'Đã lưu thông tin họp.' : kind === 'attendance' ? 'Đã lưu điểm danh.' : 'Đã lập hồ sơ.');
      setNeedsRead(kind);
      refresh();
    } catch (error) {
      if (!active.current) return;
      adoptSavedMeeting.current = false;
      setWriteError(uncertain(error)
        ? 'Chưa xác định được kết quả. Hãy đọc lại trước khi quyết định gửi tiếp.'
        : dossierFailure(error));
      if (error instanceof ApiError && kind === 'meeting') {
        const fieldErrors: Partial<Record<MeetingField, string>> = {};
        for (const issue of error.fieldErrors) if (MEETING_FIELDS.includes(issue.field as MeetingField)) fieldErrors[issue.field as MeetingField] = issue.message;
        setErrors(fieldErrors);
      }
      setNeedsRead(kind);
      refresh();
    } finally {
      writing.current = false;
      if (active.current) { setBusy(false); if (kind === 'dossier') setConfirmGeneration(false); }
    }
  }
  const selected = dossier.data?.documents.find(document => document.file.fileId === fileId && document.allowedActions.includes('viewAttachment') && document.file.allowedActions.includes('viewAttachment'));
  const signingDocument = dossier.data?.documents.find(document => document.documentId === signingDocumentId && hasSigningLayout(document));
  const tabs = <EditorialTabs<ClassSection> baseId="drl-class-section" ariaLabel="Công việc của lớp" activeTab={section} tabs={CLASS_TABS}
    onSelect={next => navigate(sectionUrl(next), next === 'assessment')} />;
  return <section className={pageStyles.page}>
    {context.data ? <ClassContext context={context.data} listUrl={listUrl} onNavigate={url => navigate(url)}
      dossierCreatedAt={dossier.data ? dossier.data.dossierCreatedAt : meeting.data ? meeting.data.dossierCreatedAt : dossierCreatedAt}>{tabs}</ClassContext> : <header className={pageStyles.header}>
      <h1 className={pageStyles.title}>Tổng quan lớp–đợt</h1>
      <a href={listUrl} onClick={event => link(event, listUrl)}>Về danh sách lớp</a>
    </header>}
    {!context.data && tabs}
    <div role="tabpanel" id={'drl-class-section-panel-' + section} aria-labelledby={'drl-class-section-tab-' + section} className={styles.panel}>
      {context.loading && <StatePanel loading />}
      {context.error && <div role="alert">{classFailure(context.error)} <button type="button" className={kit.btn} onClick={context.retry}>Thử đọc lại lớp</button></div>}
      {context.data && !enabled && <StatePanel empty emptyTitle="Chưa đến khung lớp" emptyMessage={'Thông tin họp và hồ sơ mở từ ' + classDate(context.data.classStartAt) + '.'} />}
      {!denied && (enabled || context.error) && <div ref={feedback} aria-live="polite">
        {notice && <p className={pageStyles.message}>{notice}</p>}
        {writeError && <p role="alert" className={pageStyles.message}>{writeError}</p>}
        {enabled && needsRead && <button type="button" className={kit.btn} disabled={busy} onClick={refresh}>Thử đọc lại</button>}
      </div>}
      {enabled && !denied && <>
        {section === 'meeting' && <>
          {meeting.loading && !meetingData && <StatePanel loading />}
          {meeting.error && <div role="alert">{notice ? 'Phần đã ghi vẫn được giữ. ' : ''}{classFailure(meeting.error)} <button type="button" className={kit.btn} onClick={refresh}>Thử đọc lại thông tin họp</button></div>}
          <div className={styles.meetingLayout}>
            {meetingData && draft && <section className={styles.section} aria-labelledby="drl-meeting-title">
              <h2 id="drl-meeting-title">Thông tin cuộc họp</h2>
              <p>GVCN: {meetingData.participants.advisorName ?? 'Chưa có thông tin'}<br />Lớp trưởng: {meetingData.participants.classLeaderName ?? 'Chưa có thông tin'}</p>
              {meetingData.dossierCreatedAt ? <p>Hồ sơ đã lập. Thông tin họp và điểm danh đã khóa.</p> : <p>{meetingWritable ? 'Có thể lưu từng phần. ' : 'Bạn đang xem thông tin đã lưu. '}Thời gian dùng giờ Việt Nam; kiến nghị được để trống.</p>}
              {meetingDirty && !meetingWritable && !meeting.loading && <p role="status">Các thay đổi chưa lưu chưa được ghi nhận. Bạn hiện chỉ được xem.</p>}
              {meetingWritable ? <form onSubmit={event => { event.preventDefault(); void write('meeting'); }}>
                <div className={styles.formGrid}>
                  {MEETING_FIELDS.map(field => <div key={field} className={styles.field + (field === 'content' || field === 'recommendations' ? ' ' + styles.wide : '')}>
                    <label htmlFor={'drl-meeting-' + field}>{labels[field]}</label>
                    {field === 'content' || field === 'recommendations'
                      ? <textarea id={'drl-meeting-' + field} value={draft[field]} readOnly={!canUpdate} rows={field === 'content' ? 5 : 3} aria-invalid={!!errors[field]} aria-describedby={errors[field] ? 'drl-meeting-error-' + field : undefined} onChange={event => setDraft({ ...draft, [field]: event.target.value })} />
                      : <input id={'drl-meeting-' + field} type={field.endsWith('At') ? 'datetime-local' : 'text'} value={draft[field]} readOnly={!canUpdate} maxLength={field === 'location' ? 512 : undefined} aria-invalid={!!errors[field]} aria-describedby={errors[field] ? 'drl-meeting-error-' + field : undefined} onChange={event => setDraft({ ...draft, [field]: event.target.value })} />}
                    {errors[field] && <span id={'drl-meeting-error-' + field} className={styles.fieldError}>{errors[field]}</span>}
                  </div>)}
                </div>
                <div className={styles.actions}>
                  <button type="submit" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canUpdate || !meetingDirty}>Lưu thông tin họp</button>
                  {meetingDirty && <button type="button" className={kit.btn} disabled={busy} onClick={() => discardMeeting(meetingData.meeting)}>Bỏ thay đổi thông tin họp</button>}
                </div>
              </form> : <dl className={styles.readOnlyMeeting}>
                {MEETING_FIELDS.map(field => {
                  const value = draft[field];
                  const fieldDirty = savedDraft && value !== savedDraft[field];
                  const text = field.endsWith('At') && value ? classDate(value + '+07:00') : value;
                  return <div key={field}>
                    <dt>{labels[field]}</dt>
                    <dd id={'drl-meeting-' + field} tabIndex={-1}>{text || (field === 'recommendations' ? 'Không có kiến nghị' : 'Chưa có thông tin')}{fieldDirty && <small className={styles.unsaved}>Chưa lưu</small>}</dd>
                  </div>;
                })}
              </dl>}
              {meetingDirty && !meetingWritable && <button type="button" className={kit.btn} disabled={busy} onClick={() => discardMeeting(meetingData.meeting)}>Bỏ thay đổi thông tin họp</button>}
            </section>}
            <section className={styles.section} aria-labelledby="drl-attendance-title">
              <h2 id="drl-attendance-title" tabIndex={-1}>Điểm danh</h2>
              {meetingData && <dl className={styles.counts}>
                <div><dt>Sĩ số</dt><dd>{meetingData.attendanceSummary.studentCount}</dd></div>
                <div><dt>Có mặt</dt><dd>{meetingData.attendanceSummary.presentCount}</dd></div>
                <div><dt>Vắng có phép</dt><dd>{meetingData.attendanceSummary.excusedAbsentCount}</dd></div>
                <div><dt>Vắng không phép</dt><dd>{meetingData.attendanceSummary.unexcusedAbsentCount}</dd></div>
                <div><dt>Chưa điểm danh</dt><dd>{meetingData.attendanceSummary.unmarkedCount}</dd></div>
              </dl>}
              <p>Vắng họp không tự thay đổi điểm rèn luyện.</p>
              <form className={styles.filters} onSubmit={event => { event.preventDefault(); setQuery({ ...query, keyword: keyword.trim(), page: 0 }); }}>
                <div className={drl.filterItem}>
                  <label className={drl.filterLabel} htmlFor="drl-attendance-keyword">Tìm sinh viên điểm danh</label>
                  <input id="drl-attendance-keyword" placeholder="MSSV hoặc họ tên" maxLength={200} value={keyword} onChange={event => setKeyword(event.target.value)} />
                </div>
                <div className={drl.filterItem}>
                  <label className={drl.filterLabel} htmlFor="drl-attendance-status">Điểm danh</label>
                  <select id="drl-attendance-status" value={query.status} disabled={busy} onChange={event => setQuery({ ...query, status: event.target.value as AttendanceFilter, page: 0 })}>
                    <option value="ALL">Tất cả</option><option value="UNMARKED">Chưa điểm danh</option>
                    {attendanceOptions.filter(option => option.value).map(option => <option key={option.value} value={option.value!}>{option.label}</option>)}
                  </select>
                </div>
                <button className={kit.btn} type="submit" disabled={busy}>Tìm kiếm</button>
                {(query.keyword || query.status !== 'ALL') && <button className={kit.btn} type="button" disabled={busy} onClick={() => { setKeyword(''); setQuery({ ...query, keyword: '', status: 'ALL', page: 0 }); }}>Xóa lọc</button>}
              </form>
              {rows.loading && <StatePanel loading />}
              {rows.error && <div role="alert">{classFailure(rows.error)} <button className={kit.btn} type="button" onClick={refresh}>Thử đọc lại điểm danh</button></div>}
              {rows.data && (rows.data.items.length ? <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Danh sách điểm danh, có thể cuộn ngang" tabIndex={0}>
                <table className={styles.table} aria-label="Danh sách điểm danh"><thead><tr><th scope="col">MSSV</th><th scope="col">Họ tên</th><th scope="col">Tham dự họp</th></tr></thead><tbody>
                  {rows.data.items.map(row => {
                    const rowDirty = Object.hasOwn(changes, row.ballotId);
                    const status = rowDirty ? changes[row.ballotId] : row.attendanceStatus;
                    return <tr key={row.ballotId}><td translate="no">{row.studentCode ?? '—'}</td><td>{row.studentName ?? '—'}</td><td>
                    {meetingWritable && rows.data!.allowedActions.includes('update') && row.allowedActions.includes('update') ? <select aria-label={'Điểm danh ' + (row.studentName ?? row.studentCode ?? 'sinh viên')} value={status ?? ''}
                      disabled={!canAttend} onChange={event => setChanges(previous => {
                        const next = { ...previous }, value = (event.target.value || null) as AttendanceStatus;
                        if (value === row.attendanceStatus) delete next[row.ballotId]; else next[row.ballotId] = value;
                        return next;
                      })}>
                      {attendanceOptions.map(option => <option key={option.value ?? ''} value={option.value ?? ''}>{option.label}</option>)}
                    </select> : <>{attendanceOptions.find(option => option.value === status)?.label}{rowDirty && <small className={styles.unsaved}>Chưa lưu</small>}</>}
                  </td></tr>;
                  })}
                </tbody></table>
              </div> : <StatePanel empty emptyTitle={query.page > 0 ? 'Trang điểm danh ngoài phạm vi' : query.keyword || query.status !== 'ALL' ? 'Không có sinh viên phù hợp' : 'Chưa có sinh viên trong danh sách điểm danh'}
                emptyMessage={query.page > 0 ? 'Danh sách đã thay đổi. Hãy trở về trang đầu.' : query.keyword || query.status !== 'ALL' ? 'Hãy xóa lọc hoặc điều chỉnh từ khóa.' : 'Danh sách sẽ hiển thị khi có sinh viên trong lớp–đợt.'} />)}
              {rows.data && (rows.data.page.totalElements > 20 || query.page > 0) && (query.page >= rows.data.page.totalPages
                ? <button className={kit.btn} type="button" onClick={() => setQuery({ ...query, page: 0 })}>Về trang đầu</button>
                : <PaginationBar page={rows.data.page} pageSizeOptions={[20, 50, 100]} onPageChange={page => setQuery({ ...query, page })} onPageSizeChange={size => setQuery({ ...query, page: 0, size })} />)}
              {attendanceDirty && <p role="status">Có {Object.keys(changes).length} thay đổi điểm danh chưa lưu, gồm cả trang khác.</p>}
              <div className={styles.actions}>
                {meetingWritable && rows.data?.allowedActions.includes('update') && <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canAttend || !attendanceDirty} onClick={() => void write('attendance')}>Lưu điểm danh</button>}
                {attendanceDirty && <button type="button" className={kit.btn} disabled={busy} onClick={() => setChanges({})}>Bỏ thay đổi điểm danh</button>}
              </div>
            </section>
          </div>
        </>}
        {section === 'dossier' && <section className={styles.section} aria-labelledby="drl-dossier-title">
          <h2 id="drl-dossier-title">Hồ sơ lớp</h2>
          {dossier.loading && <StatePanel loading />}
          {dossier.error && <div role="alert">{classFailure(dossier.error)} <button type="button" className={kit.btn} onClick={refresh}>Thử đọc lại hồ sơ</button></div>}
          {dirty && <p role="status">Còn thay đổi chưa lưu. Trở lại Họp lớp để lưu hoặc bỏ thay đổi trước khi lập hồ sơ.</p>}
          {dossier.data && (dossier.data.dossierCreatedAt ? <>
            {signingDocument ? <SigningPanel client={client} classRoundId={classId}
              documentId={signingDocument.documentId} documentType={signingDocument.documentType}
              minutesDocumentId={signingDocument.documentType === 'BANG_TONG_HOP'
                ? dossier.data?.documents.find(document => document.documentType === 'BIEN_BAN')?.documentId : undefined}
              onBack={() => { setFileId(undefined); setSigningDocumentId(undefined); setRevision(value => value + 1); }} /> : selected ? <>
              <div className={styles.readerHeader}>
                <button type="button" className={kit.btn} onClick={() => setFileId(undefined)}>Về danh sách văn bản</button>
                <span>{selected.title}</span>
                {hasSigningLayout(selected) && <button type="button" className={kit.btn + ' ' + kit.btnPrimary} onClick={() => setSigningDocumentId(selected.documentId)}>Mở ký</button>}
              </div>
              <PdfViewer client={client} fileId={selected.file.fileId} title={selected.title} fileName={selected.file.fileName} expectedSha256={selected.file.sha256} />
            </> : <>
              <p>Đã lập hồ sơ lúc {classDate(dossier.data.dossierCreatedAt)}. Thông tin họp và điểm danh đã khóa.</p>
              <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Văn bản hồ sơ lớp, có thể cuộn ngang" tabIndex={0}>
                <table className={styles.table} aria-label="Văn bản hồ sơ lớp">
                  <thead><tr><th scope="col">Tên văn bản</th><th scope="col">Số trang</th><th scope="col">Xem</th></tr></thead>
                  <tbody>{dossier.data.documents.map(document => <tr key={document.documentId}>
                    <td>{document.title}</td>
                    <td>{document.file.pageCount ?? 'Chưa có thông tin'}</td>
                    <td>{document.allowedActions.includes('viewAttachment') && document.file.allowedActions.includes('viewAttachment')
                      ? <div className={styles.actions}><button type="button" className={drl.tableLink} aria-label={'Xem ' + document.title} onClick={() => setFileId(document.file.fileId)}>Xem</button>
                        {hasSigningLayout(document) && <button type="button" className={drl.tableLink} aria-label={'Mở ký ' + document.title} onClick={() => setSigningDocumentId(document.documentId)}>Ký</button>}</div> : 'Chưa được phép xem'}</td>
                  </tr>)}</tbody>
                </table>
              </div>
            </>}
          </> : <>
            <p>Lập biên bản và bảng tổng hợp từ điểm lớp đã chốt. Sau thành công không thể sửa thông tin họp hoặc điểm danh.</p>
            <p>Điều kiện dưới đây phản ánh dữ liệu đã lưu trên máy chủ.</p>
            {dossier.data.readiness && <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Điều kiện lập hồ sơ, có thể cuộn ngang" tabIndex={0}>
              <table className={styles.table + ' ' + styles.readiness} aria-label="Điều kiện lập hồ sơ">
                <thead><tr><th scope="col">Nhóm điều kiện</th><th scope="col">Trạng thái</th><th scope="col">Nội dung kiểm tra</th><th scope="col">Thao tác</th></tr></thead>
                <tbody>
                  <tr>
                    <td>Chốt điểm lớp</td>
                    <td><StatusTag tone={dossier.data.classLockedAt ? 'ok' : 'warn'} label={dossier.data.classLockedAt ? 'Đã đủ' : 'Còn thiếu'} /></td>
                    <td>{dossier.data.classLockedAt ? 'Đã chốt lúc ' + classDate(dossier.data.classLockedAt) : 'Cần chốt điểm lớp trước khi lập hồ sơ.'}</td>
                    <td><button type="button" className={drl.tableLink} onClick={() => navigate(sectionUrl('assessment'))}>Kiểm tra chấm điểm</button></td>
                  </tr>
                  <tr>
                    <td>Thông tin họp</td>
                    <td><StatusTag tone={dossier.data.readiness.blockingReasons.includes('MEETING_INCOMPLETE') ? 'warn' : 'ok'} label={dossier.data.readiness.blockingReasons.includes('MEETING_INCOMPLETE') ? 'Còn thiếu' : 'Đã đủ'} /></td>
                    <td>{dossier.data.readiness.missingMeetingFields.length ? 'Cần bổ sung: ' + dossier.data.readiness.missingMeetingFields.map(field => labels[field]).join(', ') + '.' : 'Đã lưu đầy đủ thông tin cuộc họp.'}</td>
                    <td><button type="button" className={drl.tableLink} onClick={() => openMeeting(dossier.data!.readiness!.missingMeetingFields[0] ?? 'startedAt')}>{dossier.data.readiness.blockingReasons.includes('MEETING_INCOMPLETE') ? 'Bổ sung thông tin họp' : 'Xem thông tin họp'}</button></td>
                  </tr>
                  <tr>
                    <td>Điểm danh</td>
                    <td><StatusTag tone={dossier.data.readiness.blockingReasons.includes('ATTENDANCE_INCOMPLETE') ? 'warn' : 'ok'} label={dossier.data.readiness.blockingReasons.includes('ATTENDANCE_INCOMPLETE') ? 'Còn thiếu' : 'Đã đủ'} /></td>
                    <td>{dossier.data.readiness.unmarkedCount ? 'Còn ' + dossier.data.readiness.unmarkedCount + ' sinh viên chưa điểm danh.' : 'Đã điểm danh toàn bộ sinh viên.'}</td>
                    <td><button type="button" className={drl.tableLink} onClick={() => openMeeting(undefined, !!dossier.data!.readiness!.unmarkedCount)}>{dossier.data.readiness.unmarkedCount ? 'Kiểm tra điểm danh' : 'Xem điểm danh'}</button></td>
                  </tr>
                </tbody>
              </table>
            </div>}
            {dossier.data.allowedActions.includes('generateDossier') && <div className={styles.actions}>
              <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || !!needsRead || dirty} onClick={() => setConfirmGeneration(true)}>Lập hồ sơ</button>
            </div>}
          </>)}
        </section>}
      </>}
      {denied && <div role="alert">{classFailure(context.error ?? meeting.error ?? rows.error ?? dossier.error!)} <button type="button" className={kit.btn} onClick={refresh}>Thử đọc lại quyền</button></div>}
    </div>
    {confirmGeneration && !denied && <ModalDialog title="Xác nhận lập hồ sơ" busy={busy} onClose={() => { if (!writing.current) setConfirmGeneration(false); }} footer={<>
      <button className={kit.btn} type="button" disabled={busy} onClick={() => setConfirmGeneration(false)}>Quay lại</button>
      <button className={kit.btn + ' ' + kit.btnPrimary} type="button" disabled={busy || !!needsRead || dirty || !dossier.data?.allowedActions.includes('generateDossier')} onClick={() => void write('dossier')}>{busy ? 'Đang lập hồ sơ…' : 'Xác nhận lập hồ sơ'}</button>
    </>}>
      <p>{context.data?.className ?? context.data?.classCode ?? 'Lớp đánh giá'} · {context.data?.roundName}</p>
      <p>Hệ thống sẽ tạo hai PDF từ dữ liệu đã lưu:</p>
      <ul><li>Biên bản họp lớp</li><li>Bảng tổng hợp kết quả ĐRL</li></ul>
      <p>Sau khi lập thành công, hệ thống sẽ khóa thông tin họp và điểm danh của lớp–đợt.</p>
    </ModalDialog>}
    {leaveUrl && <ModalDialog title="Rời phần họp lớp?" busy={busy} onClose={() => setLeaveUrl(undefined)} footer={<>
      <button className={kit.btn} type="button" onClick={() => setLeaveUrl(undefined)}>Tiếp tục chỉnh sửa</button>
      <button className={kit.btn + ' ' + kit.btnPrimary} type="button" onClick={() => { setApprovedUrl(leaveUrl); setLeaveUrl(undefined); }}>Bỏ thay đổi và rời</button>
    </>}><p>Các thay đổi chưa lưu sẽ không được ghi nhận.</p></ModalDialog>}
  </section>;
}
