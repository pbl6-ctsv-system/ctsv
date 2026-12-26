import { Suspense, lazy, useEffect, useRef, type MouseEvent } from 'react';
import { NoticeBanner, SplitWorkspace, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import type { SubsystemAreaPageProps } from '../../../shared/authz/authzTypes';
import { DrlChunkErrorBoundary } from '../shared/DrlChunkErrorBoundary';
import styles from './DrlAreaPage.module.css';

const ResultsPage = lazy(() => import('../results/ResultsPage').then(module => ({ default: module.ResultsPage })));
const FormsPage = lazy(() => import('../forms/FormsPage').then(module => ({ default: module.FormsPage })));
const RoundsPage = lazy(() => import('../rounds/RoundsPage').then(module => ({ default: module.RoundsPage })));
const PersonalPage = lazy(() => import('../personal/PersonalPage').then(module => ({ default: module.PersonalPage })));
const ClassPage = lazy(() => import('../classes/ClassPage').then(module => ({ default: module.ClassPage })));
const FacultyPage = lazy(() => import('../faculty/FacultyPage').then(module => ({ default: module.FacultyPage })));
const ReconciliationPage = lazy(() => import('../reconcile/ReconciliationPage').then(module => ({ default: module.ReconciliationPage })));

export type DrlAreaPageProps = SubsystemAreaPageProps;

const SCOPE_TITLES: Record<DrlAreaPageProps['scope'], string> = {
  CA_NHAN: 'Điểm rèn luyện của tôi',
  LOP: 'Quản lý Điểm rèn luyện cấp Lớp',
  DON_VI: 'Quản lý Điểm rèn luyện cấp Khoa',
  QUAN_LY: 'Quản lý Điểm rèn luyện toàn trường',
};

const lazyFallback = (
  <SplitWorkspace>
    <StatePanel loading />
  </SplitWorkspace>
);

export function DrlAreaPage({
  client,
  currentUrl,
  managementPermissions,
  scope,
  area,
  activeSubMenu,
  subPath,
  degraded,
  onNavigate,
  onRetryDegraded,
}: DrlAreaPageProps) {
  const missing = subPath !== '';
  const title = missing ? 'Không tìm thấy trang' : activeSubMenu?.label ?? SCOPE_TITLES[scope];
  const statusTitle = useRef<HTMLHeadingElement>(null);
  const restoreRetryFocus = useRef(false);

  useEffect(() => {
    if (!degraded && restoreRetryFocus.current) {
      restoreRetryFocus.current = false;
      if (document.activeElement === document.body) {
        statusTitle.current?.focus();
      }
    }
  }, [degraded]);

  function retry(event: MouseEvent<HTMLButtonElement>) {
    restoreRetryFocus.current = document.activeElement === event.currentTarget;
    onRetryDegraded();
  }

  function backToOverview(event: MouseEvent<HTMLAnchorElement>) {
    if (event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    onNavigate('/');
  }

  if (!missing && !degraded && client && scope === 'QUAN_LY'
      && activeSubMenu?.id === 'drl-config' && managementPermissions.includes('drl.round.manage')) {
    return (
      <DrlChunkErrorBoundary resetKey={currentUrl}>
        <Suspense fallback={lazyFallback}>
          <div className={styles.management}>
            <FormsPage key={client.sessionGeneration()} client={client} currentUrl={currentUrl} onNavigate={onNavigate} />
          </div>
        </Suspense>
      </DrlChunkErrorBoundary>
    );
  }

  if (!missing && !degraded && client && scope === 'QUAN_LY'
      && activeSubMenu?.id === 'drl-reconcile' && managementPermissions.includes('drl.signing.reconcile')) {
    return (
      <DrlChunkErrorBoundary resetKey={currentUrl}>
        <Suspense fallback={lazyFallback}>
          <div className={styles.management}>
            <ReconciliationPage key={client.sessionGeneration()} client={client} />
          </div>
        </Suspense>
      </DrlChunkErrorBoundary>
    );
  }

  if (!missing && !degraded && client && scope === 'QUAN_LY'
      && activeSubMenu?.id === 'drl-results' && managementPermissions.includes('drl.round.read')) {
    return <DrlChunkErrorBoundary resetKey={currentUrl}><Suspense fallback={lazyFallback}>
      <div className={styles.management}>
        <ResultsPage key={client.sessionGeneration()} client={client} currentUrl={currentUrl} onNavigate={onNavigate} />
      </div>
    </Suspense></DrlChunkErrorBoundary>;
  }

  if (!missing && !degraded && client && scope === 'LOP') {
    return <DrlChunkErrorBoundary resetKey={currentUrl}><Suspense fallback={lazyFallback}>
      <ClassPage key={client.sessionGeneration()} client={client} currentUrl={currentUrl}
        historyOnly={area?.mode === 'HISTORY_ONLY'} canRead={!!area?.navPermissions.includes('drl.class.read')}
        onNavigate={onNavigate} />
    </Suspense></DrlChunkErrorBoundary>;
  }
  if (!missing && !degraded && client && scope === 'DON_VI') {
    return <DrlChunkErrorBoundary resetKey={currentUrl}><Suspense fallback={lazyFallback}><FacultyPage key={client.sessionGeneration()} client={client} currentUrl={currentUrl} onNavigate={onNavigate} /></Suspense></DrlChunkErrorBoundary>;
  }

  if (!missing && !degraded && client && scope === 'CA_NHAN') {
    return (
      <DrlChunkErrorBoundary resetKey={currentUrl}>
        <Suspense fallback={lazyFallback}>
          <PersonalPage key={client.sessionGeneration()} client={client} currentUrl={currentUrl}
            historyOnly={area?.mode === 'HISTORY_ONLY'} canRead={!!area?.navPermissions.includes('drl.self.read')}
            onNavigate={onNavigate} />
        </Suspense>
      </DrlChunkErrorBoundary>
    );
  }

  if (!missing && !degraded && client && scope === 'QUAN_LY' && activeSubMenu?.id === 'drl-rounds'
      && activeSubMenu.requiredPermissions.some(permission => managementPermissions.includes(permission))) {
    const access = activeSubMenu.requiredPermissions.filter(permission => managementPermissions.includes(permission));
    const key = `${client.sessionGeneration()}:${access.join(',')}`;
    return (
      <DrlChunkErrorBoundary resetKey={currentUrl}>
        <Suspense fallback={lazyFallback}>
          <div className={styles.management}>
            <RoundsPage
              key={key}
              client={client}
              currentUrl={currentUrl}
              canManage={managementPermissions.includes('drl.round.manage')}
              canReview={managementPermissions.includes('drl.record.review')}
              canApprove={managementPermissions.includes('drl.round.approve')}
              canReadRound={managementPermissions.includes('drl.round.read')}
              canAdjust={managementPermissions.includes('drl.record.adjust')}
              onNavigate={onNavigate}
              onRefreshAuthz={onRetryDegraded}
            />
          </div>
        </Suspense>
      </DrlChunkErrorBoundary>
    );
  }

  return (
    <SplitWorkspace>
      <div className={styles.page}>
        <header className={styles.pageHeader}>
          <h1 className={styles.pageTitle}>{title}</h1>
          {!missing && !degraded && area?.mode === 'HISTORY_ONLY' && (
            <StatusTag tone="warn" label="Chỉ xem lịch sử" />
          )}
        </header>

        {!missing && (degraded ? (
          <NoticeBanner
            tone="warn"
            title="Phân hệ Điểm rèn luyện tạm thời gián đoạn"
            action={(
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
                onClick={retry}
              >
                Thử lại
              </button>
            )}
          >
            Không thể kiểm tra thông tin phân công vào lúc này.
          </NoticeBanner>
        ) : (
          <section className={styles.status} aria-labelledby="drl-status-title">
            <h2 id="drl-status-title" ref={statusTitle} tabIndex={-1}>Chưa mở</h2>
            <p>Mục này sẽ xuất hiện trong menu khi bạn có thể sử dụng.</p>
          </section>
        ))}

        <a href="/" className={styles.backLink} onClick={backToOverview}>Về tổng quan</a>
      </div>
    </SplitWorkspace>
  );
}
