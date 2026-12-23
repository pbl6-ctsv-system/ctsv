import type {MouseEvent, ReactNode} from 'react';
import {SplitWorkspace} from '../../../shared/ui/kit';
import {Icon} from '../../../shared/ui/Icon';
import {mghpPersonalMenus} from '../api/navigation.mjs';
import styles from './StudentWorkspace.module.css';

const icons = ['folder', 'calendar', 'shield', 'file', 'check', 'bell'] as const;

export function StudentWorkspace({selectedSlug, historyOnly, onNavigate, children}: {
  selectedSlug: string;
  historyOnly: boolean;
  onNavigate: (url: string) => void;
  children: ReactNode;
}) {
  function navigate(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    onNavigate(href);
  }

  return <SplitWorkspace wide="full">
    <div className={styles.workspace} data-mghp-personal>
      <nav aria-label="Chức năng MGHP của tôi" className={styles.navigation}>
        {mghpPersonalMenus.map((menu, index) => {
          const href = '/ca-nhan/mghp/' + menu.slug;
          return <a key={menu.id} href={href} aria-current={selectedSlug === menu.slug ? 'page' : undefined}
            onClick={event => navigate(event, href)}>
            <Icon name={icons[index]} size={18}/>{menu.label}
          </a>;
        })}
      </nav>
      {historyOnly && <p role="status" className={styles.historyNotice}>Bạn đang xem hồ sơ và kết quả đã có. Hiện chưa có đợt tiếp nhận hoặc yêu cầu bổ sung đang xử lý.</p>}
      <div className={styles.content}>{children}</div>
    </div>
  </SplitWorkspace>;
}
