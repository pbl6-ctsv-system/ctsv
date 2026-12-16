import type { MouseEvent, ReactNode } from 'react';
import styles from './RoundNav.module.css';

const sections = [
  ['setup', 'Cấu hình', ''],
  ['roster', 'Danh sách xét', '&view=danh-sach-xet'],
  ['assignments', 'Phân công', '&view=phan-cong'],
  ['deadlines', 'Hạn tự đánh giá', '&view=han'],
] as const;

type Navigate = (href: string, replace?: boolean) => void;

export function RouteLink({ to, navigate, replace = false, children, selected, className }: {
  to: string; navigate: Navigate; replace?: boolean; children: ReactNode; selected?: boolean; className?: string;
}) {
  function follow(event: MouseEvent<HTMLAnchorElement>) {
    if (event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    navigate(to, replace);
  }
  return (
    <a href={to} className={className} onClick={follow} aria-current={selected ? 'page' : undefined}>
      {children}
    </a>
  );
}

export function RoundNav({ back, active, onNavigate }: {
  back: string; active: (typeof sections)[number][0]; onNavigate: Navigate;
}) {
  return (
    <nav aria-label="Công việc của đợt" className={styles.tabs}>
      {sections.map(([key, label, suffix]) => (
        <RouteLink key={key} to={back + suffix} navigate={onNavigate} selected={key === active}>
          {label}
        </RouteLink>
      ))}
    </nav>
  );
}
