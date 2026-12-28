import { useShcnInitialAccess } from '../initialAccess';
import { useEffect, useMemo, useState } from 'react';
import type { FeaturePageProps } from '../../../shared/types/module';
import { recommendationsApi } from '../api/recommendations';
import type { ProcessingUnit, RecommendationAccess, RecommendationRound } from '../types/recommendations';
import { recommendationError } from '../model/recommendations.mjs';
import { RecommendationWorkspace } from '../components/recommendations/RecommendationWorkspace';
import { Select, StateView } from '../ui';
import styles from './Recommendations.module.css';

export function RecommendationsPage({ client }: FeaturePageProps) {
  const takeInitial = useShcnInitialAccess();
  const api = useMemo(() => recommendationsApi(client), [client]);
  const [access, setAccess] = useState<RecommendationAccess | null>(null),
    [units, setUnits] = useState<ProcessingUnit[]>([]),
    [rounds, setRounds] = useState<RecommendationRound[]>([]),
    [dot, setDot] = useState(''),
    [loading, setLoading] = useState(true),
    [error, setError] = useState(''),
    [status, setStatus] = useState(0),
    [revision, setRevision] = useState(0),
    [busy, setBusy] = useState(false);
  useEffect(() => {
    const abort = new AbortController();
    setLoading(true);
    setError('');
    setAccess(null);
    void (async () => {
      const rights = await api.access(abort.signal, takeInitial()?.units);
      if (abort.signal.aborted) return;
      const choices = await api.rounds(abort.signal);
      if (abort.signal.aborted) return;
      setAccess(rights);
      setUnits(rights.units);
      setRounds(choices);
      const requested = new URLSearchParams(location.search).get('dotId');
      setDot(choices.some(r => r.id === requested) ? requested! : choices.length === 1 ? choices[0].id : '');
    })()
      .catch(e => {
        if (!abort.signal.aborted) {
          setError(recommendationError(e));
          setStatus(e.status ?? 0);
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, takeInitial, revision]);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) return;
      const id = new URLSearchParams(location.search).get('dotId') ?? '';
      setDot(rounds.some(r => r.id === id) ? id : '');
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, [rounds]);
  function choose(id: string) {
    if (busy || !window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) return;
    setDot(id);
    const url = new URL(location.href);
    if (id) url.searchParams.set('dotId', id);
    else url.searchParams.delete('dotId');
    history.pushState(null, '', url);
  }
  return (
    <div className="shcn-dut page-stack">
      <header className={styles.heading}>
        <div>
          <h1>Tiếp nhận & Phân loại kiến nghị</h1>
          <p>Theo dõi báo cáo Khoa, tổng hợp kiến nghị và xuất Excel theo đơn vị xử lý.</p>
        </div>
      </header>
      {loading ? (
        <StateView state="loading" />
      ) : error ? (
        <StateView
          state={status === 401 || status === 403 ? 'forbidden' : 'error'}
          detail={error}
          onRetry={() => setRevision(v => v + 1)}
        />
      ) : !access?.read ? (
        <StateView state="forbidden" />
      ) : !rounds.length ? (
        <StateView
          state="empty"
          title="Chưa có đợt SHCN đã phát hành"
          detail="Báo cáo và kiến nghị sẽ xuất hiện sau khi Khoa ký gửi CTSV."
        />
      ) : (
        <>
          <div className={styles.roundPicker}>
            <Select label="Đợt SHCN" value={dot} disabled={busy} onChange={e => choose(e.target.value)}>
              <option value="">Chọn đợt SHCN</option>
              {rounds.map(r => (
                <option key={r.id} value={r.id}>
                  {r.tenDot}
                </option>
              ))}
            </Select>
          </div>
          {dot ? (
            <RecommendationWorkspace
              key={dot}
              api={api}
              client={client}
              dot={dot}
              units={units}
              access={access}
              onBusy={setBusy}
              onAccessLost={() => {
                setAccess(null);
                setStatus(403);
                setError('Quyền truy cập đã thay đổi. Tải lại quyền để tiếp tục.');
              }}
            />
          ) : (
            <StateView state="empty" title="Chọn đợt để tiếp nhận báo cáo Khoa" />
          )}
        </>
      )}
    </div>
  );
}
