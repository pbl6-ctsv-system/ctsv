import type { HTMLAttributes, ReactNode } from 'react';
export function Card({
  title,
  description,
  action,
  children,
  className = '',
  ...props
}: Omit<HTMLAttributes<HTMLElement>, 'title'> & {
  title?: string;
  description?: string;
  action?: ReactNode;
}) {
  return (
    <section {...props} className={`ds-card ${className}`}>
      {(title || description || action) && (
        <header className="ds-card-header">
          <div>
            {title && <h2>{title}</h2>}
            {description && <p>{description}</p>}
          </div>
          {action}
        </header>
      )}
      {children}
    </section>
  );
}
