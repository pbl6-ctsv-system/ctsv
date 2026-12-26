import { useCallback, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import { isId } from '../api/codec';
import type { RoundDetail } from '../api/rounds';
import { RoundCreatePanel } from './RoundCreatePanel';
import { RoundListView } from './RoundListView';
import { RoundWorkspaceView } from './RoundWorkspaceView';
import styles from './RoundsPage.module.css';

const BASE_PATH = '/quan-ly/drl/dot';
export type WorkspaceTab = 'lich' | 'phan-cong' | 'danh-sach-xet' | 'ban-giao' | 'dieu-chinh' | 'cong-bo';

export interface RoundsPageProps {
  client: AuthClient;
  currentUrl: string;
  canManage: boolean;
  canReview?: boolean;
  canAdjust?: boolean;
  canReadRound?: boolean;
  canApprove?: boolean;
  onNavigate: (path: string, replace?: boolean) => void;
  onRefreshAuthz?: () => void;
}

function buildRoundUrl(roundId: string, tab: WorkspaceTab = 'lich'): string {
  const params = new URLSearchParams({ roundId });
  if (tab !== 'lich') params.set('tab', tab);
  return `${BASE_PATH}?${params}`;
}

function parseTab(raw: string | null, canViewSaved: boolean, canReview: boolean, canAdjust: boolean, canSeeProgress: boolean): WorkspaceTab {
  if (canSeeProgress && raw === 'cong-bo') return raw;
  if (canAdjust && raw === 'dieu-chinh') return raw;
  if (canReview && raw === 'ban-giao') return raw;
  if (canViewSaved && raw === 'phan-cong') return raw;
  if (canViewSaved && (raw === 'chon-sinh-vien' || raw === 'danh-sach-xet')) return 'danh-sach-xet';
  return 'lich';
}

export function RoundsPage({ client, currentUrl, canManage, canReview = false, canAdjust = false, canReadRound = false, canApprove = false, onNavigate, onRefreshAuthz }: RoundsPageProps) {
  const [created, setCreated] = useState<string>();
  const [deleted, setDeleted] = useState<RoundDetail>();
  const [prefill, setPrefill] = useState<RoundDetail>();
  const [returnTo, setReturnTo] = useState(BASE_PATH);
  const scroll = useRef(0);
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const roundId = params.get('roundId');
  const creating = canManage && params.get('mode') === 'new';
  const showCreated = created === roundId;
  const forgetCreated = useCallback(() => setCreated(undefined), []);

  if (roundId && isId(roundId)) {
    const rawTab = params.get('tab');
    return (
      <RoundWorkspaceView
        key={roundId}
        client={client}
        roundId={roundId}
        defaultTab={!rawTab}
        tab={parseTab(rawTab, canManage || (canReadRound && canApprove), canReview || canApprove, canAdjust || canApprove, canReadRound || canApprove)}
        checkOnEntry={canManage && params.get('check') === '1'}
        editOnEntry={canManage && rawTab === 'chon-sinh-vien'}
        canManage={canManage}
        canReview={canReview}
        canAdjust={canAdjust}
        canApprove={canApprove}
        canReadRound={canReadRound}
        basePath={returnTo}
        buildRoundUrl={(id, tab) => tab === 'lich' ? buildRoundUrl(id) + '&tab=lich' : buildRoundUrl(id,tab)}
        initialNotice={showCreated ? 'Đã tạo đợt. Chọn sinh viên theo Khoa, lớp hoặc toàn trường.' : undefined}
        onConsumeInitialNotice={forgetCreated}
        onNavigate={onNavigate}
        onRefreshAuthz={onRefreshAuthz}
        onDeleted={detail => {
          setDeleted(detail);
          onNavigate(returnTo, true);
        }}
      />
    );
  }

  params.delete('mode');
  const listPath = BASE_PATH + (params.size ? '?' + params : '');
  const createPath = listPath + (params.size ? '&' : '?') + 'mode=new';
  return (
    <div className={styles.listPage}>
      {deleted && !creating && (
        <NoticeBanner tone="ok" action={<>
          <button type="button" className={`${kit.btn} ${kit.btnSecondary} ${kit.btnCompact}`}
            onClick={() => { setPrefill(deleted); setDeleted(undefined); onNavigate(createPath); }}>
            Tạo lại từ dữ liệu cũ
          </button>
          <button type="button" className={kit.btn} onClick={() => setDeleted(undefined)}>Đóng</button>
        </>}>Đã xóa đợt. Học kỳ đã được giải phóng.</NoticeBanner>
      )}
      <RoundListView
        client={client}
        params={params}
        canManage={canManage}
        canApprove={canApprove}
        canReadRound={canReadRound}
        createPath={createPath}
        scrollPosition={scroll}
        buildRoundUrl={buildRoundUrl}
        onNavigate={(path, replace) => {
          setDeleted(undefined);
          setPrefill(undefined);
          setReturnTo(listPath);
          onNavigate(path, replace);
        }}
      />
      {creating && (
        <RoundCreatePanel client={client} prefill={prefill}
          onCancel={() => { setPrefill(undefined); onNavigate(listPath, true); }}
          onCreated={receipt => {
            setCreated(receipt.roundId);
            setReturnTo(listPath);
            setPrefill(undefined);
            onNavigate(buildRoundUrl(receipt.roundId, 'danh-sach-xet'), true);
          }}
        />
      )}
    </div>
  );
}
