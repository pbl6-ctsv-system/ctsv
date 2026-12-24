import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { getClassBallot, saveClassBallot } from '../api/classes';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { type ScoreIssue } from '../personal/personalModel';
import { useBallotDraft } from '../personal/useBallotDraft';
import { classDate, classFailure, classSourceLabel, classWritable, initialClassScores, prepareClassScores, scoreText } from './classModel';
import { ClassCriteriaTable } from './ClassCriteriaTable';
import drl from '../shared/DrlChrome.module.css';
import styles from '../personal/Personal.module.css';
import local from './Classes.module.css';

export function ClassBallotPage({ client, classId, ballotId, back, onNavigate }: {
  client: AuthClient; classId: string; ballotId: string; back: string; onNavigate: (url: string) => void;
}) {
  const load = useCallback((signal: AbortSignal) => getClassBallot(client, classId, ballotId, signal), [client, classId, ballotId]);
  const {
    detail, now, read, loading, readError, needsRead, setNeedsRead, active, writing,
    scores, baseline, changedElsewhere, dirty, changeScore, restore,
  } = useBallotDraft(load, initialClassScores, classFailure);
  const [busy, setBusy] = useState(false);
  const [writeError, setWriteError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [issues, setIssues] = useState<ScoreIssue[]>([]);
  const [leave, setLeave] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const feedback = useRef<HTMLDivElement>(null);
  useDirtyGuard(!leaving && (dirty || busy || needsRead));
  useDocumentTitle('Phiếu chấm điểm lớp · Điểm rèn luyện');
  useLayoutEffect(() => {
    if (notice || writeError || readError) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [notice, writeError, readError]);
  useEffect(() => {
    if (leaving) onNavigate(back);
  }, [leaving, onNavigate, back]);
  async function save() {
    if (!detail || writing.current || needsRead || loading || !classWritable(detail, now)) return;
    const input = prepareClassScores(detail.form, scores);
    setIssues(input.errors);
    if (!input.body) {
      setWriteError('Có điểm lớp chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.');
      return;
    }
    writing.current = true;
    setBusy(true);
    setWriteError(undefined);
    setNotice(undefined);
    setIssues([]);
    try {
      await saveClassBallot(client, classId, ballotId, input.body);
      if (!active.current) return;
      setNotice('Đã lưu điểm lớp.');
      setNeedsRead(true);
      await read(true);
    } catch (error) {
      if (!active.current) return;
      setWriteError(classFailure(error));
      if (!(error instanceof ApiError) || error.status >= 500) {
        setNeedsRead(true);
        setWriteError('Chưa xác định được kết quả ghi. Hãy đọc lại phiếu trước khi quyết định ghi tiếp.');
      } else {
        const errors = error.fieldErrors as { ballotId?: string; column?: string; groupId?: string; criterionId?: string; message: string }[];
        setIssues(errors.filter(issue => issue.column === 'CLASS' && (!issue.ballotId || issue.ballotId === ballotId)).map(issue => ({ groupId: issue.groupId, criterionId: issue.criterionId, message: issue.message })));
        if ([403, 404, 409].includes(error.status)) {
          setNeedsRead(true);
          await read(false);
        }
      }
    } finally {
      writing.current = false;
      if (active.current) setBusy(false);
    }
  }
  const backLink = <a
    href={back}
    onClick={event => {
      if (!isPlainClick(event)) return;
      event.preventDefault();
      if (busy) return;
      if (dirty || needsRead) setLeave(true); else onNavigate(back);
    }}>Về tổng quan lớp</a>;
  if (!detail) return <section className={styles.page}>
    <header className={styles.header}>
      <h1 className={styles.title}>Phiếu chấm điểm lớp</h1>
      {backLink}
    </header>
    {loading ? <StatePanel loading /> : <div role="alert" className={styles.message}>
      {readError}
      <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => void read(true)}>Thử đọc lại</button>
    </div>}
  </section>;
  const editable = classWritable(detail, now) && !needsRead && !loading;
  const hint = !detail.classScored && detail.allowedActions.includes('update') && detail.selfConfirmed;
  return <section className={styles.page}>
    <header className={styles.header}>
      <h1 className={styles.title}>Phiếu chấm điểm lớp</h1>
      {backLink}
    </header>
    <section aria-label="Sinh viên được chấm">
      <dl className={local.identity}>
        <div>
          <dt>Sinh viên</dt>
          <dd>
            <span>{detail.studentName ?? 'Chưa có họ tên'}</span> · <span translate="no">{detail.studentCode ? `MSSV ${detail.studentCode}` : `Phiếu ${detail.ballotId}`}</span>
          </dd>
        </div>
        <div><dt>Lớp</dt><dd translate="no">{detail.classContext.className ?? detail.classContext.classCode ?? '—'}</dd></div>
      </dl>
    </section>
    <dl className={drl.factStrip}>
      <div>
        <dt>Đợt đánh giá</dt>
        <dd>{detail.classContext.roundName}</dd>
      </div>
      <div>
        <dt>Bắt đầu chấm lớp</dt>
        <dd>{classDate(detail.classContext.classStartAt)}</dd>
      </div>
      <div>
        <dt>Hạn chấm lớp</dt>
        <dd>{classDate(detail.classContext.classDeadline)}</dd>
      </div>
    </dl>
    {detail.classContext.classLockedAt ? <p className={styles.message}>Lớp đã chốt điểm và chỉ được xem.</p> : !detail.selfConfirmed ? <p className={styles.message}>Sinh viên chưa xác nhận phần tự đánh giá. Chưa thể chấm điểm lớp.</p>
      : hint ? <p className={styles.message}>Chưa có điểm lớp được lưu. Các ô đang gợi ý từ điểm SV đã xác nhận.</p> : !detail.classScored ? <p className={styles.context}>Chưa có điểm lớp được lưu.</p> : <p className={styles.context}>Điểm lớp đã lưu{detail.classScoredAt ? ` lúc ${classDate(detail.classScoredAt)}` : ''}.</p>}
    {(detail.classTotal !== null || detail.finalScore !== null) && <section aria-label="Kết quả đánh giá">
      <dl className={drl.factStrip}>
        <div>
          <dt>{detail.lockedClassTotal !== null ? 'Điểm lớp chốt' : 'Điểm lớp'}</dt>
          <dd>{scoreText(detail.lockedClassTotal ?? detail.classTotal)}{detail.classRating && ` · ${detail.classRating}`}</dd>
          {detail.lockedClassScoreSource && <dd>{classSourceLabel(detail.lockedClassScoreSource)}</dd>}
        </div>
        <div><dt>Điểm CTSV</dt><dd>{scoreText(detail.officeTotal)}</dd></div>
        <div>
          <dt>Điểm cuối</dt>
          <dd>{scoreText(detail.finalScore)}{detail.finalRating && ` · ${detail.finalRating}`}</dd>
          <dd>{detail.published ? 'Đã công bố' : 'Chưa chính thức'}</dd>
        </div>
      </dl>
    </section>}
    <h2 className={styles.formTitle}>{detail.form.title} · Phiên bản {detail.form.formVersion}</h2>
    {detail.form.generalInstructions && <p className={styles.guidance}>{detail.form.generalInstructions}</p>}
    <ClassCriteriaTable
      detail={detail}
      scores={scores}
      editable={editable}
      busy={busy}
      errors={issues}
      onChange={(id, raw) => {
        changeScore(id, raw);
        setIssues([]);
        setWriteError(undefined);
        setNotice(undefined);
      }} />
    <div ref={feedback} aria-live="polite">
      {dirty && <p className={styles.context}>Thay đổi chưa lưu{!classWritable(detail, now) ? ' · Các thay đổi chưa lưu chưa được ghi nhận.' : ''}</p>}
      {changedElsewhere && dirty && <details className={styles.message}>
        <summary>Bản lưu đã thay đổi ở phiên khác. Đối chiếu với phần đang nhập</summary>
        <dl>
          {detail.form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING' && scores[row.criterionId] !== baseline[row.criterionId])
            .map(row => <div key={row.criterionId}>
              <dt>{row.content}</dt>
              <dd>Đang nhập {scores[row.criterionId] || '—'} · Đã lưu {baseline[row.criterionId] || '—'}</dd>
            </div>))}
        </dl>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={restore}>Dùng bản đã lưu</button>
      </details>}
      {notice && <p className={styles.message}>{notice}</p>}
      {writeError && <p role="alert" className={`${styles.message} ${styles.error}`}>{writeError}</p>}
      {readError && <p role="alert" className={`${styles.message} ${styles.error}`}>
        {notice ? 'Đã ghi thành công, nhưng chưa đọc lại được phiếu. ' : ''}
        {readError}
      </p>}
      {(needsRead || readError || !classWritable(detail, now)) && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={busy || loading}
        onClick={() => void read(!!notice)}>Thử đọc lại</button>}
    </div>
    <div className={styles.actions}>
      {detail.allowedActions.includes('update') && <button
        type="button"
        className={`${kit.btn} ${kit.btnPrimary}`}
        disabled={!editable || busy}
        onPointerDown={event => {
          if (document.activeElement instanceof HTMLInputElement) event.preventDefault();
        }}
        onClick={() => void save()}>Lưu điểm lớp</button>}
    </div>
    {leave && <ModalDialog
      title="Rời phiếu?"
      onClose={() => setLeave(false)}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setLeave(false)}>Tiếp tục chỉnh sửa</button>
        <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} onClick={() => {
          setLeave(false);
          setLeaving(true);
        }}>Bỏ thay đổi và rời</button>
      </>}>
      <p>Các thay đổi chưa lưu sẽ bị bỏ.</p>
    </ModalDialog>}
  </section>;
}
