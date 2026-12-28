import type { ReactNode } from 'react';
import { Icon } from './Icon';
import { Button } from './Button';
export type Tone = 'neutral' | 'success' | 'warning' | 'danger' | 'history';
const toneIcons: Record<Tone, string> = {
  neutral: 'info',
  success: 'circle-check',
  warning: 'triangle-alert',
  danger: 'lock-keyhole',
  history: 'history',
};
export function Badge({
  children,
  tone = 'neutral',
  icon,
}: {
  children: ReactNode;
  tone?: Tone;
  icon?: string;
}) {
  return (
    <span className={`ds-badge ds-badge--${tone}`}>
      <Icon name={icon ?? toneIcons[tone]} />
      <span>{children}</span>
    </span>
  );
}

export function Banner({
  children,
  title,
  tone = 'neutral',
  action,
}: {
  children?: ReactNode;
  title: string;
  tone?: Tone;
  action?: ReactNode;
}) {
  return (
    <div className={`ds-banner ds-banner--${tone}`} role={tone === 'danger' ? 'alert' : 'status'}>
      <Icon name={toneIcons[tone]} />
      <div>
        <strong>{title}</strong>
        {children && <div className="ds-banner-detail">{children}</div>}
      </div>
      {action && <div className="ds-banner-action">{action}</div>}
    </div>
  );
}

export type ViewState = 'loading' | 'empty' | 'error' | 'forbidden' | 'not_found';
const states: Record<ViewState, { title: string; icon: string; detail: string; code?: string }> = {
  loading: { title: 'Đang tải dữ liệu…', icon: 'loader-circle', detail: 'Vui lòng chờ trong giây lát.' },
  empty: { title: 'Chưa có dữ liệu', icon: 'inbox', detail: 'Dữ liệu sẽ xuất hiện tại đây khi có cập nhật.' },
  error: {
    title: 'Không thể tải dữ liệu',
    icon: 'triangle-alert',
    detail: 'Kết nối tạm thời gián đoạn. Vui lòng thử lại.',
  },
  forbidden: {
    title: 'Bạn chưa có quyền truy cập',
    icon: 'lock-keyhole',
    detail: 'Liên hệ quản trị viên nếu bạn cần sử dụng khu vực này.',
    code: '403',
  },
  not_found: {
    title: 'Không tìm thấy tài nguyên',
    icon: 'search-x',
    detail: 'Đường dẫn hoặc tài nguyên này hiện không khả dụng.',
    code: '404',
  },
};
export function StateView({
  state,
  title,
  detail,
  onRetry,
  action,
}: {
  state: ViewState;
  title?: string;
  detail?: string;
  onRetry?: () => void;
  action?: ReactNode;
}) {
  const view = states[state];
  return (
    <section
      className={`ds-state ds-state--${state}`}
      aria-busy={state === 'loading'}
      role={state === 'error' ? 'alert' : 'status'}
    >
      <span className="ds-state-icon">
        <Icon name={view.icon} />
      </span>
      {view.code && <span className="ds-state-code">{view.code}</span>}
      <h2>{title ?? view.title}</h2>
      <p>{detail ?? view.detail}</p>
      {(onRetry || action) && (
        <div className="ds-state-actions">
          {onRetry && (
            <Button icon="refresh-cw" onClick={onRetry}>
              Thử lại
            </Button>
          )}
          {action}
        </div>
      )}
    </section>
  );
}
