import { Component, type ErrorInfo, type ReactNode } from 'react';
import { NoticeBanner, SplitWorkspace, kitStyles } from '../../../shared/ui/kit';

interface Props {
  resetKey?: string;
  children: ReactNode;
}

interface State {
  failed: boolean;
}

export class DrlChunkErrorBoundary extends Component<Props, State> {
  state: State = { failed: false };

  static getDerivedStateFromError(): State {
    return { failed: true };
  }

  componentDidUpdate(prevProps: Props) {
    if (this.state.failed && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ failed: false });
    }
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('DRL lazy route error:', error, info.componentStack);
  }

  render() {
    if (this.state.failed) {
      return (
        <SplitWorkspace>
          <NoticeBanner
            tone="warn"
            title="Không thể tải màn hình Điểm rèn luyện"
            action={(
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
                onClick={() => window.location.reload()}
              >
                Tải lại trang
              </button>
            )}
          >
            Trình duyệt chưa tải được mã giao diện mới nhất. Hãy tải lại trang để tiếp tục.
          </NoticeBanner>
        </SplitWorkspace>
      );
    }
    return this.props.children;
  }
}
