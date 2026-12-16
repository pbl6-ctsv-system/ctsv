import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, SideInspector, SplitWorkspace, StatePanel } from '../../../shared/ui/kit';
import type { AssignmentOverview } from '../api/assignments';
import { primary, secondary } from '../rounds/RoundEditorFields';
import { RoundNav } from '../rounds/RoundNav';
import { formatCount } from '../shared/format';
import { RoundStatusTag } from '../shared/roundStatus';
import { displayVietnamTime } from '../shared/roundTime';
import { AssignmentEditor, isDraftWritable } from './AssignmentEditor';
import { AssignmentList, CurrentAssignment } from './AssignmentList';
import { assignmentError, scopeName } from './assignmentLabels';
import { initialFilters } from './assignmentView';
import { useAssignments, type AssignmentContext } from './useAssignments';
import styles from './Assignments.module.css';

interface Props extends AssignmentContext {
  back: string;
  listHref?: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

const noFields = {};

function OpeningIssues({ data, fields }: { data: AssignmentOverview; fields: Record<string, string> }) {
  const messages: string[] = [];
  for (const row of data.classScopes) {
    const prefix = 'classAssignments.' + row.evaluationClassId + '.';
    const leader = fields[prefix + 'leaderStudentId'];
    const advisor = fields[prefix + 'advisorStaffId'];
    if (leader) messages.push(scopeName(row) + ' · Lớp trưởng · ' + leader);
    if (advisor) messages.push(scopeName(row) + ' · Giáo viên chủ nhiệm · ' + advisor);
  }
  for (const row of data.facultyScopes) {
    const issue = fields['facultyAssignments.' + row.facultyId + '.representativeStaffId'];
    if (issue) messages.push(scopeName(row) + ' · Đại diện Khoa · ' + issue);
  }
  return messages.map((message, index) => <div key={index}>{message}</div>);
}

export function AssignmentsPage(props: Props) {
  const state = useAssignments(props);
  const { overview, detail, feedback, selected, dirty, busy, draft, key } = state;
  const [filters, setFilters] = useState(initialFilters);
  const [confirm, setConfirm] = useState(false);
  const editorFormId = useId();
  const pageRef = useRef<HTMLDivElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const notice = useRef<HTMLDivElement>(null);
  const lastSelectedKey = useRef('');
  const snapshot = overview.data;
  const round = snapshot?.round;
  const roundsListUrl = props.listHref ?? props.back;

  useEffect(() => {
    const previous = document.title;
    document.title = 'Phân công · Điểm rèn luyện';
    heading.current?.focus();
    return () => { document.title = previous; };
  }, []);
  useEffect(() => {
    if (feedback?.reload || overview.error) notice.current?.focus();
  }, [feedback, overview.error]);
  useLayoutEffect(() => {
    if (key) {
      lastSelectedKey.current = key;
      return;
    }
    if (lastSelectedKey.current && snapshot) {
      const priorKey = lastSelectedKey.current;
      lastSelectedKey.current = '';
      const trigger = pageRef.current?.querySelector<HTMLButtonElement>(`[data-scope-trigger="${priorKey}"]`);
      (trigger ?? heading.current)?.focus();
    }
  }, [key, snapshot]);

  const back = <a className={styles.back} href={roundsListUrl} onClick={event => {
    if (event.button || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
    event.preventDefault();
    props.onNavigate(roundsListUrl);
  }}><Icon name="chevron-left" size={16} /> Danh sách đợt</a>;

  if (state.blocked) return <SplitWorkspace>
    {back}
    <NoticeBanner tone="warn" title="Không đủ quyền truy cập">Không thể xem phân công của đợt này.</NoticeBanner>
  </SplitWorkspace>;

  const retry = <button className={secondary} type="button" onClick={state.retry}>Tải lại</button>;
  const noticePanel = (feedback || overview.error) && <div ref={notice} tabIndex={-1}>
    {overview.error
      ? <NoticeBanner tone="warn" action={retry} title={feedback?.saved ? feedback.message : undefined}>
          Chưa tải được dữ liệu phân công. {assignmentError(overview.error)}
        </NoticeBanner>
      : feedback && <NoticeBanner tone={feedback.saved ? 'ok' : 'warn'} action={feedback.reload && retry}>
          {feedback.message}
          {!selected && snapshot && feedback.fields && <OpeningIssues data={snapshot.data} fields={feedback.fields} />}
        </NoticeBanner>}
  </div>;

  const editorBusy = busy || overview.loading || detail.loading;
  const editorDirty = dirty.includes(key);
  const editorWritable = !!draft && !detail.error && isDraftWritable(draft, state.locked);
  const editorOpen = draft?.original.data.status === 'OPEN';
  const inspectorFooter = (draft && !detail.error && (editorDirty || editorWritable)) ? (
    <div className={styles.footerActions}>
      {editorWritable && (
        <button type="submit" form={editorFormId} className={primary} disabled={editorBusy}>
          {editorBusy ? 'Đang lưu…' : editorOpen ? 'Lưu thay đổi' : 'Lưu phân công'}
        </button>
      )}
      {editorDirty && (
        <button type="button" className={secondary} disabled={editorBusy} onClick={state.discard}>
          Bỏ thay đổi
        </button>
      )}
    </div>
  ) : undefined;

  return <SplitWorkspace wide="full" inspectorOpen={!!selected} inspector={selected &&
    <SideInspector title={scopeName(selected)} ariaLabel="Chi tiết phân công" focusKey={key}
      onClose={() => state.select()} footer={inspectorFooter}>
      <div className={styles.inspector}>
        {noticePanel}
        <StatePanel loading={detail.loading || overview.loading} />
        {detail.error && <NoticeBanner tone="warn" action={retry}>{assignmentError(detail.error)}</NoticeBanner>}
        {state.reviewing && detail.data && <div className={styles.comparison}>
          <strong>Phân công hiện tại</strong>
          <CurrentAssignment row={detail.data.data} />
          <p>Bản nhập bên dưới dùng dữ liệu cũ. Bỏ thay đổi rồi chọn lại nếu cần sửa.</p>
        </div>}
        {draft && !detail.error && <AssignmentEditor key={key} formId={editorFormId} hideActions
          draft={draft} client={props.client}
          dirty={editorDirty} busy={editorBusy}
          locked={state.locked} fields={feedback?.fields ?? noFields} onChange={state.change}
          onSave={state.write} onForbidden={state.onForbidden} onConflict={state.onConflict} onDiscard={state.discard} />}
      </div>
    </SideInspector>
  }>
    <div className={styles.page} ref={pageRef}>
      <header className={styles.header}>
        <div>
          {back}
          <h1 tabIndex={-1} ref={heading}>Phân công</h1>
          {round && <div className={styles.context}>
            <span translate="no">{round.roundCode}</span><span>{round.title}</span>
            <RoundStatusTag status={round.status} />
          </div>}
        </div>
        {state.canOpen && <button type="button" className={primary} aria-haspopup="dialog"
          disabled={state.paused || dirty.length > 0} onClick={() => {
            state.select();
            setConfirm(true);
          }}>Mở đợt</button>}
      </header>
      {round && <RoundNav back={props.back} active="assignments" onNavigate={props.onNavigate} />}
      {!selected && noticePanel}
      <StatePanel loading={overview.loading} />
      {snapshot && <>
        {dirty.length > 0 && <NoticeBanner tone="info">
          Còn {formatCount(dirty.length)} bản nhập chưa lưu. Hãy lưu hoặc bỏ thay đổi
          {round?.status === 'DRAFT' ? ' trước khi mở đợt.' : ' trước khi rời trang.'}
        </NoticeBanner>}
        <AssignmentList overview={snapshot.data} filters={filters} onFilter={setFilters} selected={key}
          dirty={dirty} disabled={state.paused} onEdit={state.select} />
      </>}
      {confirm && state.canOpen && snapshot && !dirty.length && <ModalDialog title="Xác nhận mở đợt"
        onClose={() => setConfirm(false)} footer={<>
          <button type="button" className={secondary} onClick={() => setConfirm(false)}>Quay lại</button>
          <button type="button" className={primary} onClick={() => {
            setConfirm(false);
            void state.write();
          }}>Xác nhận mở</button>
        </>}>
        <strong>{snapshot.round.title} · {snapshot.round.roundCode}</strong>
        <div className={styles.checklist}>
          <div>Toàn đợt <b>{formatCount(snapshot.data.ballotCount)} sinh viên</b></div>
          <div>Đại diện Khoa <b>{snapshot.data.facultyScopes.length} Khoa</b></div>
          <div>Đủ lớp trưởng và giáo viên chủ nhiệm <b>{snapshot.data.classScopes.length} lớp</b></div>
          {snapshot.round.schedule && <>
            <div>Bắt đầu tự đánh giá <b>{displayVietnamTime(snapshot.round.schedule.selfStartAt)}</b></div>
            <div>Hạn tự đánh giá chung <b>{displayVietnamTime(snapshot.round.schedule.commonSelfDeadline)}</b></div>
            <span className={styles.muted}>Giờ Việt Nam</span>
          </>}
        </div>
        <p>Phân công sẽ có hiệu lực. Sinh viên tự đánh giá theo lịch đã lập.
          Sau khi mở, việc thay người cần lý do và phụ thuộc vào trạng thái ký.</p>
      </ModalDialog>}
    </div>
  </SplitWorkspace>;
}
