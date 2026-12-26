import { useCallback, useEffect, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { adjustmentScores, type ClassRow, type ScoreRow } from '../api/adjustments';
import type { TaggedRound } from '../api/rounds';
import { collectPages } from '../shared/collectPages';
import { foldVietnamese } from '../shared/drlUi';
import { useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import { BallotDialog } from '../results/BallotDialog';
import { displayScore } from './adjustmentView';
import { AdjustmentDialog, type Proposal } from './AdjustmentDialog';
import styles from './AdjustmentTab.module.css';

export type ReloadRound = () => Promise<TaggedRound | undefined>;
export function ClassScores({ client, target, active, reloadRound }: {
  client: AuthClient; target: ClassRow; active: boolean; reloadRound: ReloadRound;
}) {
  const [selected, select] = useState<ScoreRow>();
  const [mode,setMode] = useState<'history'|'adjust'>('history');
  const [notice, setNotice] = useState('');
  const [ballotId, setBallotId] = useState<string>();
  const [lastFile, setLastFile] = useState<Proposal>();
  const [query,setQuery] = useState('');
  const load = useCallback(async (signal: AbortSignal) => {
    const items = await collectPages<ScoreRow>(index => adjustmentScores(client,target,index,signal));
    if (new Set(items.map(row => row.ballotId)).size !== items.length) throw new Error('Danh sách điểm đã thay đổi. Hãy tải lại.');
    return {items};
  }, [client, target]);
  const list = useDrlRead(load, active);
  const term = foldVietnamese(query.trim());
  const visible = list.data?.items.filter(row => !term || foldVietnamese(row.studentCode + ' ' + row.studentName).includes(term));
  const current = list.data?.items.find(row => row.ballotId === selected?.ballotId);
  const lost = list.error instanceof ApiError && [403, 404].includes(list.error.status);
  useEffect(() => {
    if (!active || lost || (list.data && !current)) select(undefined);
    if (!active || lost) {
      setBallotId(undefined);
      setLastFile(undefined);
      setNotice('');
    }
  }, [active, lost, list.data, current]);
  if (!active) return null;
  if (lost) return <section className={styles.stack}>
    <StatePanel error={list.error} />
  </section>;
  return <section className={styles.stack} aria-label="Bảng điểm lớp">
    <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." value={query} onChange={setQuery} maxLength={200}/>
    {notice && <NoticeBanner tone="ok">{notice}</NoticeBanner>}
    {list.data?.items.some(item => !item.published) && <NoticeBanner tone="info">Chưa chính thức</NoticeBanner>}
    {!list.data ? <StatePanel loading={list.loading} error={list.error} onRetry={list.retry} />
      : !visible?.length ? <p>Không có sinh viên phù hợp.</p> : <div className={drl.tableFrame}>
        <table aria-label="Điểm lớp và điểm cuối">
          <thead><tr><th scope="col">Sinh viên</th><th scope="col">Lớp chốt</th><th scope="col">CTSV</th>
            <th scope="col">{visible?.[0]?.published ? 'Điểm cuối' : 'Hiện tại'}</th><th scope="col">Hồ sơ</th></tr></thead>
          <tbody>{visible?.map(row => <tr key={row.ballotId} className={row.officeTotal !== null ? styles.changed : undefined}>
            <th scope="row">{row.studentCode} · {row.studentName}</th>
            <td>{row.lockedClassTotal} · {row.classRating}</td><td>{row.officeTotal ?? '—'}</td>
            <td>{row.finalScore} · {row.finalRating}{row.officeTotal !== null && <strong> · Đã điều chỉnh</strong>}</td>
            <td><button className={kit.btn} onClick={() => setBallotId(row.ballotId)}>Xem phiếu</button>
              {(row.officeTotal !== null || (!row.published && !row.allowedActions.includes('adjust'))) &&
                <button className={kit.btn} onClick={() => {
                  setNotice(''); setMode('history'); select(row);
                }}>Xem lịch sử</button>}
              {row.allowedActions.includes('adjust') &&
                <button className={kit.btn} onClick={() => {
                  setNotice(''); setMode('adjust'); select(row);
                }}>Điều chỉnh</button>}</td>
          </tr>)}</tbody>
        </table>
      </div>}
    {ballotId && <BallotDialog client={client} round={target.roundId} root={target.classRoundId} id={ballotId}
      onLost={() => {
        setBallotId(undefined);
        list.retry();
      }} close={() => setBallotId(undefined)} />}
    {selected && <AdjustmentDialog client={client} roundId={target.roundId} row={selected} lastFile={lastFile}
      className={target.className} initial={mode} reloadRound={reloadRound}
      onLost={() => { select(undefined); list.retry(); }}
      onClose={() => select(undefined)} onSaved={(entry, proposal) => {
        select(undefined);
        setLastFile(proposal);
        setNotice('Đã ghi lần ' + entry.adjustmentNumber + ' cho ' + selected.studentCode + ' · ' + displayScore(entry.finalScore) + ' điểm.');
        list.retry();
      }} />}
  </section>;
}
