import type { ReactNode } from 'react';
import type { ClassItem } from '../api/classes';
import { isPlainClick } from '../shared/drlUi';
import common from '../personal/Personal.module.css';
import styles from './Classes.module.css';

type Props = {
  context: ClassItem;
  listUrl: string;
  onNavigate: (url: string) => void;
  dossierCreatedAt?: string | null;
  children: ReactNode;
};

export function ClassContext({ context, listUrl, onNavigate, dossierCreatedAt, children }: Props) {
  return <div className={styles.classContext} role="region" aria-label="Ngữ cảnh lớp–đợt">
    <header className={common.header}>
      <h1 className={common.title}>Tổng quan lớp–đợt</h1>
      <a href={listUrl} onClick={event => {
        if (isPlainClick(event)) {
          event.preventDefault();
          onNavigate(listUrl);
        }
      }}>Về danh sách lớp</a>
    </header>
    <dl className={styles.identity}>
      <div>
        <dt>Lớp</dt>
        <dd><span translate="no">{context.className ?? context.classCode ?? 'Lớp đánh giá'}</span>
          {context.classCode && context.className && context.className !== context.classCode && <> (<span translate="no">{context.classCode}</span>)</>}
        </dd>
      </div>
      <div>
        <dt>Đợt</dt>
        <dd>{context.roundName}</dd>
      </div>
      <div>
        <dt>Học kỳ</dt>
        <dd>{context.semesterName ?? '—'}</dd>
      </div>
    </dl>
    <div className={styles.contextNavigation}>
      <div className={styles.tabs}>{children}</div>
      <dl className={styles.milestones}>
      <div><dt>Đợt đánh giá</dt><dd>{context.roundStatus === 'PUBLISHED' ? 'Đã công bố' : 'Đang mở'}</dd></div>
      <div><dt>Điểm lớp</dt><dd>{context.classLockedAt ? 'Đã chốt' : 'Chưa chốt'}</dd></div>
      <div><dt>Hồ sơ</dt><dd>{dossierCreatedAt === undefined ? 'Chưa kiểm tra' : dossierCreatedAt === null ? 'Chưa lập' : 'Đã lập'}</dd></div>
      </dl>
    </div>
  </div>;
}
