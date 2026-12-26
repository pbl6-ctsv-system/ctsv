import { useRefreshOnReturn } from '../shared/useRefreshOnReturn';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { ModalDialog, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getClass } from '../api/classes';
import { generateDossier, getDossier, getMeeting, listAttendance, saveAttendance, saveMeeting, MEETING_FIELDS, type AttendanceFilter, type AttendanceStatus, type Meeting, type MeetingDetail, type MeetingField } from '../api/dossier';
import { classDate, classFailure } from '../classes/classModel';
import { useDrlRead } from '../shared/useDrlRead';
import { useDocumentTitle } from '../shared/drlUi';
import { meetingDraft, meetingPatch, type MeetingDraft } from './meetingModel';
import styles from './Dossier.module.css';
import pageStyles from '../scoring/Ballot.module.css';
import drl from '../shared/DrlChrome.module.css';
import { ClassDocuments } from './AdvisorDossier';
import { DateTimeField } from '../shared/DateTimeField';
import { localInput } from '../shared/roundTime';
import { collectPages } from '../shared/collectPages';
import type { LeaderView } from '../classes/advisorModel';
import table from '../progress/RoundProgress.module.css';
import css from '../classes/Advisor.module.css';

export type ClassSection = 'assessment' | 'meeting' | 'dossier';
type Props = LeaderView & { classId:string; section:'meeting'|'dossier'; sectionUrl:(section:ClassSection)=>string };
function displayTime(value:string) {
  return value.replace(/^(\d{4})-(\d{2})-(\d{2})T(.+)$/, '$3/$2/$1 $4');
}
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
export function ClassDossierPage({client,item,classId,section,sectionUrl,onNavigate,tabs,updated,busy:setSigning,lost,panelId}:Props) {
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
  const [confirmGeneration, setConfirmGeneration] = useState(false);
  const [focusTarget, setFocusTarget] = useState<string>();
  const writing = useRef(false), active = useRef(true), feedback = useRef<HTMLDivElement>(null);
  const bulkSignal=useRef<AbortController | null>(null);
  const adoptSavedMeeting = useRef(false);
  const cachedMeeting = useRef<MeetingDetail | undefined>(undefined);
  const loadContext = useCallback((signal: AbortSignal) => getClass(client, classId, signal), [client, classId]);
  const contextRead = useDrlRead(loadContext, revision>0, revision);
  const context = revision ? contextRead : {...contextRead,data:item};
  const enabled = !!context.data?.scoreVisible && !!context.data.readRoles?.includes('lop_truong');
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
    return () => { active.current = false; bulkSignal.current?.abort(); };
  }, []);
  useRefreshOnReturn(() => {
    // The signing panel refreshes its own document without discarding an unresolved POST.
    if (dossier.data?.dossierCreatedAt && section === 'dossier') return;
    if (!writing.current) setRevision(value => value + 1);
  });
  // Only an in-place meeting/dossier switch or an explicitly confirmed exit may bypass the shell guard.
  useDirtyGuard(!approvedUrl && (dirty || busy || !!needsRead));
  useLayoutEffect(() => {
    if (!approvedUrl) return;
    onNavigate(approvedUrl);
    setApprovedUrl(undefined);
  }, [approvedUrl, onNavigate]);
  useEffect(() => {
    if (denied) { setDraft(undefined); setSaved(undefined); setChanges({}); setConfirmGeneration(false); }
  }, [denied]);
  useEffect(()=>{
    if (denied) lost();
    else if (revision && context.data) updated(context.data);
  },[denied,context.data,updated,lost,revision]);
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
  async function markPresent() {
    if (writing.current || !canAttend || query.keyword || keyword.trim() || query.status!=='ALL') return;
    const controller=new AbortController();
    bulkSignal.current=controller;
    writing.current=true;
    setBusy(true);
    setWriteError(undefined);
    setNotice(undefined);
    try {
      const all=await collectPages(async page=>{
        const batch=await listAttendance(client,classId,'UNMARKED','',page,100,controller.signal);
        if (!batch.allowedActions.includes('update')) throw new Error('Không còn quyền điểm danh');
        return batch;
      });
      if (!active.current) return;
      const next={...changes};
      for (const row of all) {
        if (row.attendanceStatus===null && row.allowedActions.includes('update') && !Object.hasOwn(next,row.ballotId))
          next[row.ballotId]='PRESENT';
      }
      setChanges(next);
    } catch (error) {
      if (active.current) {
        if (error instanceof ApiError && [401,403,404].includes(error.status)) lost();
        else setWriteError('Chưa đọc đủ danh sách lớp. Hãy thử lại.');
      }
    } finally {
      writing.current=false;
      if (active.current) setBusy(false);
    }
  }
  const ready=dossier.data?.readiness;
  const showDocuments=!!dossier.data?.dossierCreatedAt;
  const change=(next:ClassSection)=>navigate(sectionUrl(next),next==='assessment');
  return <>
    {tabs(change)}
    <section className={styles.panel} role="tabpanel" id={panelId+'-panel-'+section} aria-labelledby={panelId+'-tab-'+section}>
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
              <p>GVCN · {meetingData.participants.advisorName ?? 'Chưa có thông tin'}<br />Lớp trưởng · {meetingData.participants.classLeaderName ?? 'Chưa có thông tin'}</p>
              {meetingData.dossierCreatedAt ? <p>Hồ sơ đã lập. Thông tin họp và điểm danh đã khóa.</p> : <p>{meetingWritable ? 'Có thể lưu từng phần. ' : 'Bạn đang xem thông tin đã lưu. '}Giờ Việt Nam (UTC+7). Kiến nghị không bắt buộc.</p>}
              {meetingDirty && !meetingWritable && !meeting.loading && <p role="status">Các thay đổi chưa lưu chưa được ghi nhận. Bạn hiện chỉ được xem.</p>}
              {meetingWritable ? <form noValidate onSubmit={event => { event.preventDefault(); void write('meeting'); }}>
                <div className={styles.formGrid}>
                  {MEETING_FIELDS.map(field => <div key={field} className={styles.field + (!field.endsWith('At') ? ' ' + styles.wide : '')}>
                    <label htmlFor={'drl-meeting-' + field}>{labels[field]}</label>
                    {field==='startedAt' || field==='endedAt'
                      ? <DateTimeField id={'drl-meeting-'+field} label={labels[field]} disabled={!canUpdate}
                          value={displayTime(draft[field])} error={errors[field]}
                          onChange={value=>setDraft({...draft,[field]:localInput(value)||value})}/>
                      : field === 'content' || field === 'recommendations'
                      ? <textarea id={'drl-meeting-' + field} value={draft[field]} readOnly={!canUpdate} rows={field === 'content' ? 5 : 3} aria-invalid={!!errors[field]} aria-describedby={errors[field] ? 'drl-meeting-error-' + field : undefined} onChange={event => setDraft({ ...draft, [field]: event.target.value })} />
                      : <input id={'drl-meeting-' + field} type="text" value={draft[field]} readOnly={!canUpdate} maxLength={field === 'location' ? 512 : undefined} aria-invalid={!!errors[field]} aria-describedby={errors[field] ? 'drl-meeting-error-' + field : undefined} onChange={event => setDraft({ ...draft, [field]: event.target.value })} />}
                    {!field.endsWith('At') && errors[field] && <span id={'drl-meeting-error-' + field} className={styles.fieldError}>{errors[field]}</span>}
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
              {meetingWritable && !keyword.trim() && !query.keyword && query.status==='ALL' && !!meetingData?.attendanceSummary.unmarkedCount &&
                <div className={styles.actions}><button type="button" className={kit.btn} disabled={!canAttend} onClick={()=>void markPresent()}>
                  Đánh dấu có mặt cho SV chưa điểm danh toàn lớp ({meetingData.attendanceSummary.unmarkedCount})
                </button></div>}
              {rows.loading && <StatePanel loading />}
              {rows.error && <div role="alert">{classFailure(rows.error)} <button className={kit.btn} type="button" onClick={refresh}>Thử đọc lại điểm danh</button></div>}
              {rows.data && (rows.data.items.length ? <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Danh sách điểm danh, có thể cuộn ngang" tabIndex={0}>
                <table className={table.table} aria-label="Danh sách điểm danh"><thead><tr><th scope="col">MSSV</th><th scope="col">Họ tên</th>
                  {attendanceOptions.slice(1).map(option=><th key={option.value} scope="col">{option.label}</th>)}</tr></thead><tbody>
                  {rows.data.items.map(row => {
                    const rowDirty = Object.hasOwn(changes, row.ballotId);
                    const status = rowDirty ? changes[row.ballotId] : row.attendanceStatus;
                    const editable=meetingWritable && rows.data!.allowedActions.includes('update') && row.allowedActions.includes('update');
                    return <tr key={row.ballotId}><td translate="no">{row.studentCode ?? '—'}</td><td>{row.studentName ?? '—'}
                      {rowDirty && <small className={styles.unsaved}>Chưa lưu</small>}</td>
                      {editable ? attendanceOptions.slice(1).map(option=><td key={option.value}>
                        <button className={styles.choice} type="button" disabled={!canAttend}
                          aria-label={option.label+' · '+(row.studentName??row.studentCode)} aria-pressed={status===option.value}
                          onClick={()=>setChanges(previous=>{
                            const next={...previous}, value=status===option.value?null:option.value;
                            if (value===row.attendanceStatus) delete next[row.ballotId]; else next[row.ballotId]=value;
                            return next;
                          })}>{status===option.value?'●':'○'}</button></td>)
                        : <td colSpan={3}>{attendanceOptions.find(o=>o.value===status)?.label}</td>}</tr>;
                  })}
                </tbody></table>
              </div> : <StatePanel empty emptyTitle={query.page > 0 ? 'Trang điểm danh ngoài phạm vi' : query.keyword || query.status !== 'ALL' ? 'Không có sinh viên phù hợp' : 'Chưa có sinh viên trong danh sách điểm danh'}
                emptyMessage={query.page > 0 ? 'Danh sách đã thay đổi. Hãy trở về trang đầu.' : query.keyword || query.status !== 'ALL' ? 'Hãy xóa lọc hoặc điều chỉnh từ khóa.' : 'Danh sách sẽ hiển thị khi có sinh viên trong lớp–đợt.'} />)}
              {rows.data && (rows.data.page.totalElements > 20 || query.page > 0) && (query.page >= rows.data.page.totalPages
                ? <button className={kit.btn} type="button" onClick={() => setQuery({ ...query, page: 0 })}>Về trang đầu</button>
                : <PaginationBar page={rows.data.page} pageSizeOptions={[20,50,100]} onPageChange={page=>setQuery({...query,page})}
                    onPageSizeChange={size=>setQuery({...query,page:0,size})}/>)}
              {attendanceDirty && <div className={styles.saveBar}>
                <span role="status">{Object.keys(changes).length} thay đổi điểm danh chưa lưu, gồm cả trang khác.</span>
                {meetingWritable && rows.data?.allowedActions.includes('update') && <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canAttend || !attendanceDirty} onClick={() => void write('attendance')}>Lưu điểm danh</button>}
                {attendanceDirty && <button type="button" className={kit.btn} disabled={busy} onClick={() => setChanges({})}>Bỏ thay đổi điểm danh</button>}
              </div>}
            </section>
          </div>
        </>}
        {section === 'dossier' && <section className={styles.section} aria-labelledby="drl-dossier-title">
          <h2 id="drl-dossier-title" className={showDocuments?styles.visuallyHidden:undefined}>Hồ sơ lớp</h2>
          {dossier.loading && <StatePanel loading />}
          {dossier.error && <div role="alert">{classFailure(dossier.error)} <button type="button" className={kit.btn} onClick={refresh}>Thử đọc lại hồ sơ</button></div>}
          {dirty && <p role="status">Còn thay đổi chưa lưu. Trở lại Họp lớp để lưu hoặc bỏ thay đổi trước khi lập hồ sơ.</p>}
          {dossier.data?.dossierCreatedAt && context.data && <ClassDocuments documents={dossier.data.documents}
            client={client} item={item} busy={setSigning} lost={lost} updated={updated} onNavigate={onNavigate} change={change}/>}
          {ready && <>
            {[
              {name:'Điểm lớp',ok:!!dossier.data?.classLockedAt,detail:dossier.data?.classLockedAt?'Đã chốt '+context.data?.studentCount+' sinh viên':'Cần chốt điểm lớp trước khi lập hồ sơ.',
                action:'Xem điểm',go:()=>change('assessment')},
              {name:'Thông tin cuộc họp',ok:!ready.missingMeetingFields.length,detail:ready.missingMeetingFields.length?'Cần bổ sung '+ready.missingMeetingFields.map(f=>labels[f]).join(', '):'Đã hoàn thành',
                action:ready.missingMeetingFields.length?'Bổ sung thông tin họp':'Xem thông tin họp',go:()=>openMeeting(ready.missingMeetingFields[0]??'startedAt')},
              {name:'Điểm danh',ok:!ready.unmarkedCount,detail:ready.unmarkedCount?'Còn '+ready.unmarkedCount+' sinh viên chưa điểm danh.':'Đã điểm danh toàn bộ sinh viên.',
                action:ready.unmarkedCount?'Kiểm tra điểm danh':'Xem điểm danh',go:()=>openMeeting(undefined,!!ready.unmarkedCount)}
            ].map(row=><div className={css.bar+' '+styles.condition} key={row.name}>
              <div><strong>{row.ok?'✓':'○'} {row.name}</strong><small>{row.detail}</small></div>
              <button type="button" className={drl.tableLink} onClick={row.go}>{row.action} <span aria-hidden="true">→</span></button>
            </div>)}
            {dossier.data?.allowedActions.includes('generateDossier') && <div className={styles.actions}>
              <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || !!needsRead || dirty} onClick={() => setConfirmGeneration(true)}>Lập hồ sơ</button>
            </div>}
          </>}
        </section>}
      </>}
      {denied && <div role="alert">{classFailure(context.error ?? meeting.error ?? rows.error ?? dossier.error!)} <button type="button" className={kit.btn} onClick={refresh}>Thử đọc lại quyền</button></div>}
    </section>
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
  </>;
}
