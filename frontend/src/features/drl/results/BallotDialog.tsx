import { useCallback } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ballot } from '../api/results';
import { scoreText } from '../shared/display';
import { useDrlRead, useScopeCheck } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import styles from './Results.module.css';

type Props = { client: AuthClient };
export function BallotDialog({ client, root, id, round, close, onLost, actions }: Props & {
  actions?: React.ReactNode; root: string; id: string; round?: string; close: () => void; onLost: () => void;
}) {
  const load = useCallback((signal: AbortSignal) => ballot(client, root, id, signal, round), [client, root, id, round]);
  const { data, error, loading, retry } = useDrlRead(load);
  useScopeCheck(error, onLost);
  return <ModalDialog title="Chi tiết phiếu" onClose={close} size="lg"
    footer={<>{actions}<button className={kit.btn} onClick={close}>Đóng</button></>}>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : <section className={styles.stack}>
      <h3>{data.result.studentCode} · {data.result.studentName}</h3>
      <p>Điểm lớp {scoreText(data.result.classTotal)}{data.result.classRating && ' · ' + data.result.classRating}
        {' · '}Điểm lớp chốt {scoreText(data.result.lockedClassTotal)} · CTSV {scoreText(data.result.officeTotal)}</p>
      <strong>Điểm cuối {scoreText(data.result.finalScore)} · {data.result.finalRating}
        {!data.result.published && ' · Chưa chính thức'}</strong>
      <div className={`${drl.tableFrame} ${styles.tableScroll}`} role="region" aria-label="So sánh điểm cá nhân và lớp, có thể cuộn ngang" tabIndex={0}>
        <table><thead><tr><th scope="col">Tiêu chí</th><th scope="col">Cá nhân</th><th scope="col">Lớp</th></tr></thead>
          <tbody>{data.scores.map(row => <tr key={row.criterionId}>
            <th scope="row">{row.content}</th><td>{scoreText(row.selfScore)}</td><td>{scoreText(row.classScore)}</td>
          </tr>)}</tbody>
        </table>
      </div>
    </section>}
  </ModalDialog>;
}
