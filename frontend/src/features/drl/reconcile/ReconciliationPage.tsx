import { useCallback, useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Alert } from '../../../shared/ui/Alert';
import { Button } from '../../../shared/ui/Button';
import { SplitWorkspace, StatePanel } from '../../../shared/ui/kit';
import { getReconciliation, listReconciliation, decideReconciliation, type ReconciliationDetail, type ReconciliationPhase, type ReconciliationRow } from '../api/reconciliation';
import styles from './ReconciliationPage.module.css';

const actionLabels: Record<string, string> = { recordUploadedDocument: 'Ghi nhận tệp đã tải', acceptSigningReceipt: 'Tiếp nhận biên nhận', confirmNotExecuted: 'Xác nhận chưa thực hiện', retrySave: 'Thử lưu lại' };
const stateLabels: Record<string, string> = { IN_PROGRESS: 'Đang xử lý', PENDING_RECONCILIATION: 'Chờ đối soát', PENDING_SAVE: 'Chờ lưu' };
const phaseLabels: Record<string, string> = { UPLOAD: 'Tải lên', SIGN: 'Ký', SAVE: 'Lưu' };
const idempotencyKey = () => crypto.randomUUID();

export function ReconciliationPage({ client }: { client: AuthClient }) {
  const [rows, setRows] = useState<ReconciliationRow[]>([]);
  const [detail, setDetail] = useState<ReconciliationDetail | null>(null);
  const [phase, setPhase] = useState<ReconciliationPhase | ''>('');
  const [reason, setReason] = useState('');
  const [evidenceRef, setEvidenceRef] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [etag, setEtag] = useState<string | null>(null);

  const reload = useCallback(async (signal?: AbortSignal) => {
    setLoading(true); setError('');
    try { const result = await listReconciliation(client, 0, 20, phase || undefined, signal); setRows(result.data.items); }
    catch (failure) { if (!(failure instanceof DOMException && failure.name === 'AbortError')) setError(failure instanceof Error ? failure.message : 'Không tải được hàng đợi đối soát.'); }
    finally { setLoading(false); }
  }, [client, phase]);
  useEffect(() => { const controller = new AbortController(); void reload(controller.signal); return () => controller.abort(); }, [reload]);

  async function openRow(row: ReconciliationRow) {
    setError(''); setDetail(null);
    try { const result = await getReconciliation(client, row.attemptId); setDetail(result.data); setEtag(result.etag); setReason(''); setEvidenceRef(''); }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'Không tải được chi tiết đối soát.'); }
  }
  async function decide(action: string) {
    if (!detail || !etag || reason.trim().length < 5) { setError('Lý do phải có ít nhất 5 ký tự.'); return; }
    if (action !== 'retrySave' && !/^[A-Za-z0-9_-]{1,100}$/.test(evidenceRef.trim())) { setError('Mã tham chiếu căn cứ không hợp lệ.'); return; }
    setBusy(true); setError('');
    try { await decideReconciliation(client, detail.attemptId, action, detail.fence, etag, reason, action === 'retrySave' ? undefined : evidenceRef, idempotencyKey()); setDetail(null); await reload(); }
    catch (failure) { setError(failure instanceof Error ? failure.message : 'Không thực hiện được quyết định đối soát.'); }
    finally { setBusy(false); }
  }

  return <SplitWorkspace><main className={styles.page} aria-labelledby="reconcile-title">
    <header className={styles.header}><div><h1 id="reconcile-title" className={styles.title}>Đối soát ký số</h1><p className={styles.intro}>Chỉ hiển thị lượt xử lý cần đối soát, không hiển thị nội dung tệp hoặc điểm.</p></div><Button variant="secondary" onClick={() => void reload()} disabled={loading}>Tải lại</Button></header>
    {error && <Alert>{error}</Alert>}
    <div className={styles.toolbar}><div className={styles.field}><label htmlFor="reconcile-phase">Giai đoạn</label><select id="reconcile-phase" value={phase} onChange={event => setPhase(event.target.value as ReconciliationPhase | '')}><option value="">Tất cả</option><option value="UPLOAD">Tải lên</option><option value="SIGN">Ký</option><option value="SAVE">Lưu</option></select></div></div>
    {loading ? <StatePanel loading /> : rows.length === 0 ? <StatePanel empty emptyTitle="Không có lượt cần đối soát" emptyMessage="Hàng đợi hiện không có lượt xử lý phù hợp." /> : <div className={styles.tableWrap}><table className={styles.table}><caption className="sr-only">Hàng đợi đối soát ký số</caption><thead><tr><th scope="col">Lượt xử lý</th><th scope="col">Giai đoạn</th><th scope="col">Trạng thái</th><th scope="col">Cập nhật</th><th scope="col">Cảnh báo</th></tr></thead><tbody>{rows.map(row => <tr key={row.attemptId}><td><button className={styles.link} type="button" onClick={() => void openRow(row)}>#{row.attemptId}</button></td><td>{phaseLabels[row.phase]}</td><td className={styles.status}>{stateLabels[row.state]}</td><td>{new Date(row.updatedAt).toLocaleString('vi-VN')}</td><td className={row.anomaly ? styles.anomaly : ''}>{row.anomaly ? 'Cần kiểm tra' : '—'}</td></tr>)}</tbody></table></div>}
    {detail && <section className={styles.detail} aria-labelledby="reconcile-detail-title"><h2 id="reconcile-detail-title">Chi tiết lượt #{detail.attemptId}</h2><dl className={styles.facts}><div><dt>Giai đoạn</dt><dd>{phaseLabels[detail.phase]}</dd></div><div><dt>Trạng thái</dt><dd>{stateLabels[detail.state]}</dd></div><div><dt>Bắt đầu</dt><dd>{new Date(detail.startedAt).toLocaleString('vi-VN')}</dd></div><div><dt>Cảnh báo</dt><dd>{detail.anomaly ? 'Có' : 'Không'}</dd></div></dl><label htmlFor="reconcile-reason">Lý do quyết định</label><textarea id="reconcile-reason" className={styles.reason} value={reason} maxLength={500} onChange={event => setReason(event.target.value)} />{detail.allowedActions.some(action => action !== 'retrySave') && <><label htmlFor="reconcile-evidence">Mã tham chiếu căn cứ</label><input id="reconcile-evidence" className={styles.reason} value={evidenceRef} maxLength={100} onChange={event => setEvidenceRef(event.target.value)} /></>}<div className={styles.actions}>{detail.allowedActions.map(action => <Button key={action} variant={action === 'confirmNotExecuted' ? 'secondary' : 'primary'} disabled={busy} onClick={() => void decide(action)}>{actionLabels[action] ?? action}</Button>)}</div></section>}
  </main></SplitWorkspace>;
}
