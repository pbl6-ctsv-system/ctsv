import { useEffect, useRef, useState } from 'react';
import { ModalDialog, kitStyles as kit } from '../../../shared/ui/kit';
import type { RoundDetail } from '../api/rounds';
import { formatVnDateTime } from '../shared/roundTime';
import { RoundStatusBadge } from '../shared/roundStatus';
import { semesterLabel } from '../shared/semester';
import { scopeLabel } from './roundPresentation';
import { RoundScheduleSummary } from './RoundScheduleSummary';
import { useDeadlinePassed } from './useDeadlinePassed';
import drl from '../shared/DrlChrome.module.css';
import styles from './RoundsPage.module.css';

interface Props {
  showInfo: boolean;
  children?: React.ReactNode;
  detail: RoundDetail;
  canManage: boolean;
  ready: boolean;
  blocked: boolean;
  checking: boolean;
  opening: boolean;
  onCheck: () => void;
}

export function WorkspaceHeader({ showInfo, children, detail, canManage, ready, blocked, checking, opening, onCheck }: Props) {
  const [info, setInfo] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const [clipped, setClipped] = useState(false);
  const draft = detail.status === 'DRAFT' && canManage;
  const end = draft && detail.schedule ? Date.parse(detail.schedule.commonSelfDeadline) : 0;
  const expired = useDeadlinePassed(end);

  useEffect(() => {
    const node = heading.current!;
    const observer = new ResizeObserver(() => {
      if (node !== document.activeElement) setClipped(node.scrollHeight > node.clientHeight);
    });
    observer.observe(node);
    return () => observer.disconnect();
  }, [detail.title]);

  return <div className={styles.workspaceHeader}>
    <div className={styles.workspaceInfo}>
      <div className={styles.workspaceTitleRow}>
        <h1 ref={heading} className={drl.pageTitle} title={clipped ? detail.title : undefined}
          tabIndex={clipped ? 0 : undefined}>{detail.title}</h1>
        <RoundStatusBadge status={detail.status} />
      </div>
      <div className={styles.scope}>
        <span className={styles.term}>{semesterLabel(detail)}</span>
        {canManage && detail.scope && (!draft || detail.scope.studentCount > 0) && <span className={styles.term}>{scopeLabel(detail.scope)}</span>}
        {detail.totals && <span className={styles.term}>{scopeLabel(detail.totals)}</span>}
        {detail.publishedAt && <span>Công bố {formatVnDateTime(detail.publishedAt)}</span>}
        {showInfo && <button type="button" className={styles.infoLink} onClick={() => setInfo(true)}>Thông tin đợt</button>}
      </div>
      {info && showInfo && <ModalDialog title="Thông tin đợt" onClose={() => setInfo(false)}>
        <div className={styles.infoDetails}>
          <strong>{detail.title}</strong>
          <span>{semesterLabel(detail)}</span>
          <span>Biểu mẫu · {detail.formCode} · v{detail.formVersion} · {detail.formTitle}</span>
          {detail.schedule && <>
            <strong>Lịch đánh giá · Giờ Việt Nam (UTC+7)</strong>
            <RoundScheduleSummary schedule={detail.schedule} className={styles.infoDetails} />
          </>}
        </div>
      </ModalDialog>}
    </div>
    {children}
    {draft && <button type="button" disabled={blocked}
      className={`${kit.btn} ${ready && end && !expired ? kit.btnPrimary : kit.btnSecondary}`} onClick={onCheck}>
      {opening ? 'Đang mở đợt…' : checking ? 'Đang kiểm tra…' : 'Kiểm tra và mở đợt'}
    </button>}
  </div>;
}
