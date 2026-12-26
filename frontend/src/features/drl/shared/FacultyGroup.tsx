import type { ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import css from './FacultyGroup.module.css';

type Props = {
  title: ReactNode; expanded: boolean; disabled: boolean; toggle: () => void;
  action?: ReactNode; columns?: ReactNode; children: ReactNode;
};

export function FacultyGroup({ title, expanded, disabled, toggle, action, columns, children }: Props) {
  return <section className={css.group}>
    <div className={css.head}>
      <div className={css.faculty}>
        <button type="button" disabled={disabled} aria-expanded={expanded} onClick={event => {
          const parent = event.currentTarget.closest('section');
          if (expanded && parent && parent.getBoundingClientRect().top < event.currentTarget.getBoundingClientRect().top - 1)
            parent.scrollIntoView({ block: 'start' });
          toggle();
        }}>
          {!disabled && <Icon name={expanded ? 'chevron-down' : 'chevron'} size={16}/>}
          {title}
        </button>
        {action}
      </div>
      {expanded && columns}
    </div>
    {expanded && children}
  </section>;
}
