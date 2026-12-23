import { useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { confirmReview, downloadReviewPdf, getReviewDetail, listReviewClasses, type ReviewClassItem, type ReviewDetail } from '../api/review';
import { normalizeNetworkError } from '../shared/useDrlRead';

export function ReviewTab({ client, roundId, active }: { client: AuthClient; roundId: string; active: boolean }) {
  const [items, setItems] = useState<ReviewClassItem[]>();
  const [error, setError] = useState<Error>();
  const [busy, setBusy] = useState<string>();
  const [detail, setDetail] = useState<ReviewDetail>();
  const [page, setPage] = useState({ number: 0, totalPages: 0 });
  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    void listReviewClasses(client, roundId, page.number, 20, controller.signal).then(result => { setItems(result.items); setPage({ number: result.page.number, totalPages: result.page.totalPages }); })
      .catch(e => { if (!controller.signal.aborted) setError(normalizeNetworkError(e)); });
    return () => controller.abort();
  }, [active, client, roundId, page.number]);
  async function confirm(classRoundId: string) {
    if (busy) return;
    setBusy(classRoundId);
    try {
      const result = await confirmReview(client, roundId, classRoundId);
      setItems(previous => previous?.map(item => item.classRoundId === classRoundId
        ? { ...item, confirmedAt: result.confirmedAt, confirmerId: result.confirmerId, allowedActions: ['review'] } : item));
    } catch (e) { setError(normalizeNetworkError(e)); } finally { setBusy(undefined); }
  }
  async function openDetail(classRoundId: string) {
    try { setDetail(await getReviewDetail(client, roundId, classRoundId, new AbortController().signal)); }
    catch (e) { setError(normalizeNetworkError(e)); }
  }
  if (error) return <StatePanel error={error} />;
  if (!items) return <StatePanel loading />;
  return <section aria-label="Hồ sơ bàn giao">
    <h2>Hồ sơ bàn giao từng lớp</h2>
    {!items.length && <NoticeBanner tone="warn">Chưa có lớp nào được Khoa ký.</NoticeBanner>}
    {items.map(item => <div key={item.classRoundId} style={{ display: 'flex', gap: 16, alignItems: 'center', padding: '12px 0', borderBottom: '1px solid var(--ed-border)' }}>
      <div style={{ flex: 1 }}><strong>{item.classCode} · {item.className}</strong><div>{item.confirmedAt ? `Đã xác nhận lúc ${new Date(item.confirmedAt).toLocaleString('vi-VN')}` : 'Chờ CTSV xác nhận'}</div></div>
      <button className={kit.btn} onClick={() => void openDetail(item.classRoundId)}>Xem chi tiết</button>
      {item.allowedActions.includes('confirm') && <button className={`${kit.btn} ${kit.btnPrimary}`} disabled={busy === item.classRoundId} onClick={() => void confirm(item.classRoundId)}>{busy === item.classRoundId ? 'Đang lưu…' : 'Xác nhận'}</button>}
    </div>)}
    {page.totalPages > 1 && <nav aria-label="Phân trang hồ sơ bàn giao" style={{ display: 'flex', gap: 8, marginTop: 16 }}>
      <button className={kit.btn} disabled={page.number === 0} onClick={() => setPage(previous => ({ ...previous, number: previous.number - 1 }))}>Trang trước</button>
      <span>Trang {page.number + 1}/{page.totalPages}</span>
      <button className={kit.btn} disabled={page.number + 1 >= page.totalPages} onClick={() => setPage(previous => ({ ...previous, number: previous.number + 1 }))}>Trang sau</button>
    </nav>}
    {detail && <div style={{ marginTop: 20, padding: 16, border: '1px solid var(--ed-border)', borderRadius: 8 }}>
      <h3>{detail.classCode} · {detail.className}</h3>
      <p>Chữ ký đã xác minh {detail.signedCount}/{detail.expectedSignedCount}</p>
      <p>PDF biên bản {detail.minutes ? 'đã kiểm tra metadata' : 'thiếu'} · PDF tổng hợp {detail.summary ? 'đã kiểm tra metadata' : 'thiếu'}</p>
      <div style={{ display: 'flex', gap: 8 }}>
        <button className={kit.btn} onClick={() => void downloadReviewPdf(client, roundId, detail.classRoundId, 'minutes')}>Tải biên bản</button>
        <button className={kit.btn} onClick={() => void downloadReviewPdf(client, roundId, detail.classRoundId, 'summary')}>Tải bảng tổng hợp</button>
      </div>
    </div>}
  </section>;
}
