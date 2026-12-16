import { useState } from 'react';
import { systemAccountUrl } from '../../../shared/authz/adminPaths.mjs';
import { SideInspector, kitStyles as k } from '../../../shared/ui/kit';
import {
  auditActionLabel, auditActorLabel, auditChanges, auditSnapshotFacts, auditSubject,
  formatViDateTime, isAuthzUserId, parseAuditSnapshot,
} from './authzAdminModel';
import type { AuditEntryResponse } from './authzAdminTypes';
import s from './AuthzAdminEditorial.module.css';
import styles from './AuditTab.module.css';

const uuid = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i;

function Snapshot({ raw, title }: { raw: string | null; title: string }) {
  const facts = auditSnapshotFacts(raw);
  return (
    <section aria-label={title}>
      <h3 className={styles.snapshotTitle}>{title}</h3>
      {facts.length > 0 ? (
        <dl className={k.inspectorDl}>
          {facts.map(({ label, value }) => (
            <div key={label} className={k.inspectorDlRow}>
              <dt>{label}</dt>
              <dd className={k.tabular} translate="no">{value}</dd>
            </div>
          ))}
        </dl>
      ) : (
        <p className={s.inspectorMuted}>
          {parseAuditSnapshot(raw).kind === 'empty' ? 'Chưa có dữ liệu.' : 'Không có trường được phép hiển thị.'}
        </p>
      )}
    </section>
  );
}

export function AuditInspector({ entry, canManageUsers, onClose, onShowGrant, onNavigate }: {
  entry: AuditEntryResponse;
  canManageUsers: boolean;
  onClose: () => void;
  onShowGrant: (grantId: string) => void;
  onNavigate: (href: string) => void;
}) {
  const [expandedId, setExpandedId] = useState('');
  const changes = auditChanges(entry.beforeSnapshot, entry.afterSnapshot);
  const accountHref = canManageUsers && entry.targetType === 'ACCOUNT' && uuid.test(entry.targetId)
    ? systemAccountUrl(entry.targetId) : undefined;
  const reference = entry.correlationId;
  const linkedGrant = entry.targetType === 'GRANT' && isAuthzUserId(entry.targetId);
  const actionClass = `${k.btn} ${k.btnSecondary} ${k.btnFull}`;
  return (
    <SideInspector
      ariaLabel={`Chi tiết nhật ký phân quyền #${entry.id}`}
      focusKey={entry.id}
      title={auditActionLabel(entry.action)}
      subtitle={auditSubject(entry)}
      onClose={onClose}
      footer={linkedGrant ? (
        <button type="button" className={actionClass} onClick={() => onShowGrant(entry.targetId)}>
          Xem lượt cấp hiện tại
        </button>
      ) : accountHref && (
        <a className={actionClass} href={accountHref} onClick={(event) => {
          if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
            event.preventDefault();
            onNavigate(accountHref);
          }
        }}>Xem tài khoản</a>
      )}
    >
      <dl className={k.inspectorDl}>
        <div className={k.inspectorDlRow}>
          <dt>Thời điểm</dt>
          <dd className={k.tabular}>{formatViDateTime(entry.createdAt)}</dd>
        </div>
        <div className={k.inspectorDlRow}>
          <dt>Người thực hiện</dt>
          <dd>{auditActorLabel(entry)}</dd>
        </div>
      </dl>

      <section className={k.inspectorSection} aria-label="Trước và sau">
        <div className={k.inspectorSectionHead}>Nội dung thay đổi</div>
        {changes.length === 0 && (
          <p className={s.inspectorMuted}>
            {entry.targetType === 'IDENTITY' ? 'Thông tin cá nhân được ẩn.'
              : entry.action === 'PASSWORD_RESET' ? 'Mật khẩu đã được đặt lại. Giá trị mật khẩu được bảo mật.'
              : 'Không có thay đổi ở các trường được phép hiển thị.'}
          </p>
        )}
        {changes.map(({ label, before, after }, index) => (
          <div key={index} className={s.changeRow}>
            <strong translate="no">{label}</strong>
            <div className={s.changeValues}>
              <span><span className={k.srOnly}>Trước </span>{before}</span>
              <span aria-hidden="true">→</span>
              <strong><span className={k.srOnly}>Sau </span>{after}</strong>
            </div>
          </div>
        ))}
      </section>

      <section className={k.inspectorSection}>
        <div className={k.inspectorSectionHead}>Lý do ghi nhận</div>
        <p className={s.inspectorNote}>{entry.reason || 'Không có lý do ghi nhận.'}</p>
      </section>

      <details key={entry.id} className={s.technical}
        onToggle={(event) => setExpandedId(event.currentTarget.open ? entry.id : '')}>
        <summary tabIndex={0}>Thông tin kỹ thuật</summary>
        <p>Số nhật ký <span className={k.mono} translate="no">#{entry.id}</span></p>
        {entry.actorUserId && (
          <p>Người thực hiện <span className={k.mono} translate="no">#{entry.actorUserId}</span></p>
        )}
        {reference && (
          <p>Mã tra cứu <span className={k.mono} translate="no">
            {uuid.test(reference) ? `…${reference.slice(-8)}` : reference}
          </span></p>
        )}
        {expandedId === entry.id && <>
          <Snapshot raw={entry.beforeSnapshot} title="Trạng thái trước" />
          <Snapshot raw={entry.afterSnapshot} title="Trạng thái sau" />
        </>}
      </details>
    </SideInspector>
  );
}
