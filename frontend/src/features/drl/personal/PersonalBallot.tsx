import { LeaveBallot, ScoreConflict } from '../scoring/BallotDialogs';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { getPersonal, writePersonal } from '../api/personal';
import { BackArrow } from '../shared/BackArrow';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { formatShortVnDateTime as date } from '../shared/format';
import { BallotStatus, PersonalResult } from './PersonalResult';
import { CriteriaTable } from '../scoring/CriteriaTable';
import { detailScores, preparePersonal, writable } from './personalModel';
import { evaluateScores, formatTenths, type ScoreIssue } from '../scoring/scoreModel';
import { useBallotDraft } from '../scoring/useBallotDraft';
import drl from '../shared/DrlChrome.module.css';
import styles from '../scoring/Ballot.module.css';

function failure(error: unknown): string {
  if (error instanceof ApiError) {
    const messages: Record<string, string> = {
      DRL_INDIVIDUAL_SCORE_CONFIRMED: 'Phiếu đã được xác nhận. Hãy đọc lại trạng thái mới nhất.',
      DRL_CLASS_RESULT_LOCKED: 'Lớp đã chốt điểm. Hãy đọc lại phiếu.',
      ROUND_READ_ONLY: 'Đợt đã công bố và chỉ được xem.',
      ACTION_FORBIDDEN_IN_STATE: 'Phiếu chưa đến khung hoặc đã hết hạn tự đánh giá. Hãy đọc lại lịch.',
      PERMISSION_DENIED: 'Bạn không còn quyền thực hiện thao tác này.',
      RESOURCE_NOT_FOUND: 'Không tìm thấy phiếu trong phạm vi được phép.',
      DRL_SCORE_DETAIL_INVALID: 'Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.',
      DRL_SCORE_TOTAL_EXCEEDED: 'Tổng điểm vượt trần. Hãy kiểm tra các vị trí được đánh dấu.',
    };
    return messages[error.code] ?? 'Chưa hoàn tất yêu cầu. Hãy kiểm tra quyền hoặc thử đọc lại dữ liệu.';
  }
  return error instanceof Error && !(error instanceof TypeError) ? error.message : 'Không thể kết nối với máy chủ. Hãy thử đọc lại.';
}
export function PersonalBallot({ client, id, back, onNavigate }: { client: AuthClient; id: string; back: string; onNavigate: (href: string) => void }) {
  const load = useCallback((signal: AbortSignal) => getPersonal(client, id, signal), [client, id]);
  const {
    detail, now, read, loading, readError, needsRead, setNeedsRead, active, writing,
    scores, baseline, changedElsewhere, dirty, changeScore, restore,
  } = useBallotDraft(load, detailScores, failure);
  const [busy, setBusy] = useState(false);
  const [writeError, setWriteError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [issues, setIssues] = useState<ScoreIssue[]>([]);
  const [dialog, setDialog] = useState<'confirm' | 'leave'>();
  const [leaving, setLeaving] = useState(false);
  const feedback = useRef<HTMLDivElement>(null);
  useDirtyGuard(!leaving && (dirty || busy || needsRead));
  useDocumentTitle('Phiếu tự đánh giá · Điểm rèn luyện');
  useLayoutEffect(() => {
    if (writeError || notice || readError) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [writeError, notice, readError]);
  useEffect(() => {
    if (leaving) onNavigate(back);
  }, [leaving, onNavigate, back]);
  const canConfirm = !!detail && writable(detail, now, 'submit') && !busy && !needsRead && !loading;
  useEffect(() => {
    if (dialog === 'confirm' && !canConfirm) setDialog(undefined);
  }, [dialog, canConfirm]);

  function prepare() {
    if (!detail) return;
    const result = preparePersonal(detail.form, scores);
    setIssues(result.errors);
    if (result.errors.length) {
      setWriteError('Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.');
    }
    return result.body;
  }
  async function write(confirm: boolean) {
    if (!detail || writing.current || busy || needsRead || loading || !writable(detail, now, confirm ? 'submit' : 'update')) return;
    const body = prepare();
    if (!body) return;
    writing.current = true;
    setBusy(true);
    setDialog(undefined);
    setWriteError(undefined);
    setNotice(undefined);
    setIssues([]);
    try {
      await writePersonal(client, id, confirm, body);
      if (!active.current) return;
      setNotice(confirm ? 'Đã xác nhận tự đánh giá.' : 'Đã lưu nháp.');
      setNeedsRead(true);
      await read(true);
    } catch (error) {
      if (!active.current) return;
      setWriteError(failure(error));
      if (error instanceof ApiError && error.status < 500) {
        const fieldErrors = error.fieldErrors as { column?: string; ballotId?: string; criterionId?: string; groupId?: string; message: string }[];
        setIssues(fieldErrors.filter(issue => issue.column === 'SELF' && (!issue.ballotId || issue.ballotId === id))
          .map(issue => ({ criterionId: issue.criterionId, groupId: issue.groupId, message: issue.message })));
        if ([403, 404, 409].includes(error.status)) {
          setNeedsRead(true);
          await read(false);
        }
      } else {
        setWriteError('Chưa xác định được kết quả ghi. Hãy đọc lại phiếu trước khi quyết định ghi tiếp.');
        setNeedsRead(true);
      }
    } finally {
      writing.current = false;
      if (active.current) setBusy(false);
    }
  }
  const editScore = useCallback((key: string, raw: string) => {
    changeScore(key, raw);
    setIssues([]);
    setWriteError(undefined);
    setNotice(undefined);
  }, [changeScore]);

  if (!detail) return <section className={styles.page}>
    <header className={drl.pageHeader}>
      <h1 className={drl.pageTitle}>Phiếu tự đánh giá</h1>
    </header>
    {loading ? <StatePanel loading /> : <div role="alert" className={styles.message}>
      <p>{readError}</p>
      <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => void read(true)}>Thử đọc lại</button>
    </div>}
    <a href={back} onClick={event => {
      if (isPlainClick(event)) {
        event.preventDefault();
        onNavigate(back);
      }
    }}><BackArrow/> Điểm rèn luyện</a>
  </section>;
  const canEdit = writable(detail, now) && !needsRead && !loading;
  const hidden = detail.draftState === 'HIDDEN';
  const absent = detail.draftState === 'NOT_SAVED' && !dirty;
  const completed = detail.selfConfirmed || detail.published || !!detail.classLockedAt;
  const expiredDraft = !detail.selfConfirmed && detail.draftState === 'SAVED'
    && (detail.selfTotal === '0.0' || now >= Date.parse(detail.effectiveSelfDeadline));
  return <section className={styles.page}>
    <a className={styles.back} href={back} aria-disabled={busy} onClick={event => {
      if (!isPlainClick(event)) return;
      event.preventDefault();
      if (busy) return;
      if (dirty || needsRead) setDialog('leave'); else onNavigate(back);
    }}><BackArrow/> Điểm rèn luyện</a>
    <header className={styles.stack}>
      <div className={styles.line}><h1 className={drl.pageTitle}>{detail.roundName}</h1><BallotStatus item={detail} now={now}/></div>
      <div>{[detail.studentName, detail.studentCode, detail.className].filter(Boolean).join(' · ')}</div>
      {detail.selfConfirmedAt && <span>Đã xác nhận lúc {date(detail.selfConfirmedAt)}</span>}
      {(!completed || hidden) && <div className={styles.line}>
        {hidden && <span>Bắt đầu {date(detail.selfStartAt)}</span>}
        <span>Hạn xác nhận{detail.extendedDeadline ? ' bổ sung' : ''}</span> {date(detail.effectiveSelfDeadline)}
      </div>}
    </header>
    <PersonalResult item={detail}/>
    {expiredDraft && <p className={styles.message}>Bản nháp chưa được xác nhận và chưa được tính điểm.</p>}
    <div className={styles.stack}>
      <span className={styles.context}>{detail.form.title} · Phiên bản {detail.form.formVersion}</span>
      {detail.form.generalInstructions && <p className={styles.guidance}>{detail.form.generalInstructions}</p>}
      {canEdit && <span className={styles.context}>Khi xác nhận, ô chưa nhập được tính là 0.</span>}
    </div>
    <CriteriaTable
      key={String(completed && !dirty)}
      collapsed={completed && !dirty}
      draft={expiredDraft}
      readOnly={!dirty && !writable(detail, now)}
      form={detail.form}
      scores={scores}
      editable={canEdit}
      busy={busy}
      hidden={hidden}
      absent={absent}
      errors={issues}
      onChange={editScore} />
    <div ref={feedback} aria-live="polite">
      {detail.draftState === 'SAVED' && !dirty && canEdit && <p className={styles.context}>Bạn đã lưu nháp và chưa xác nhận tự đánh giá.</p>}
      {dirty && <p className={styles.context}>Thay đổi chưa lưu{!writable(detail, now) ? ' · Các thay đổi chưa lưu chưa được ghi nhận.' : ''}</p>}
      {!hidden && changedElsewhere && dirty && <ScoreConflict form={detail.form} scores={scores} baseline={baseline} restore={restore}/>}
      {notice && <p className={styles.message}>{notice}</p>}
      {writeError && <p role="alert" className={`${styles.message} ${styles.error}`}>{writeError}</p>}
      {readError && <p role="alert" className={`${styles.message} ${styles.error}`}>
        {notice ? 'Đã ghi thành công, nhưng chưa đọc lại được phiếu. ' : ''}
        {readError}
      </p>}
      {(needsRead || readError || (!completed && !writable(detail, now))) && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={busy || loading}
        onClick={() => void read(!!notice)}>Thử đọc lại</button>}
    </div>
    <div className={styles.actions}>
      {!completed && detail.allowedActions.includes('update') && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={!canEdit || busy || (!dirty && detail.draftState === 'SAVED')}
        onPointerDown={event => event.preventDefault()}
        onClick={() => void write(false)}>Lưu nháp</button>}
      {!completed && detail.allowedActions.includes('submit') && <button
        type="button"
        className={`${kit.btn} ${kit.btnPrimary}`}
        disabled={!canConfirm}
        onPointerDown={event => event.preventDefault()}
        onClick={() => {
          if (prepare()) setDialog('confirm');
        }}>Xác nhận</button>}
      {completed && !dirty && !needsRead && !busy && <a className={drl.tableLink} href={back} onClick={e=>{
        if (isPlainClick(e)) { e.preventDefault(); onNavigate(back); }
      }}>Về danh sách</a>}
    </div>
    {dialog === 'confirm' && canConfirm && <ModalDialog
      title="Xác nhận tự đánh giá?"
      busy={busy}
      onClose={() => setDialog(undefined)}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setDialog(undefined)}>Quay lại sửa</button>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={!canConfirm}
          onClick={() => void write(true)}>Xác nhận</button>
      </>}>
      <p>Tổng tự chấm {formatTenths(evaluateScores(detail.form, scores).total)} / {detail.form.maxScore.replace('.', ',')}</p>
      <p>Sau xác nhận, bạn không thể sửa điểm cá nhân.</p>
    </ModalDialog>}
    {dialog === 'leave' && <LeaveBallot onClose={() => setDialog(undefined)} onLeave={() => setLeaving(true)}/>}
  </section>;
}
