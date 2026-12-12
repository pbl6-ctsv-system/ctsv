import { useContext, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../shared/types/api';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../shared/ui/kit';
import { command, explanation, nameOf, overlap, preview, unreadyParents, type Intent } from './syncAdminModel';
import type { Resource } from './syncAdminTypes';
import { AccessFailure } from './useSyncAdmin';
import { dispatch } from './syncAdminApi';
import { discard, issue, matches, remember, type Ticket } from './syncPendingCommand';
import css from './SyncAdmin.module.css';

export function SyncCommandDialog({ client, accountId, intent, rows, enabled, ticket, pending, onClose, accepted }: {
  client: AuthClient;
  accountId: string;
  intent: Intent;
  rows: Resource[];
  enabled: boolean;
  ticket: Ticket | null;
  pending: (value: Ticket | null) => void;
  onClose: () => void;
  accepted: (id: string) => void;
}) {
  const failClosed = useContext(AccessFailure);
  const [reason, setReason] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (message) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [message]);
  const request = useRef<AbortController | null>(null);
  const input = useRef<HTMLTextAreaElement>(null);
  const selected = preview(rows, intent);
  const missing = unreadyParents(rows, selected);
  const blocked = !ticket && (!enabled || overlap(selected));
  const retry = intent.scope === 'RETRY';
  useEffect(() => () => request.current?.abort(), []);

  async function submit() {
    if (request.current || blocked) return;
    let payload;
    try {
      payload = command(rows, intent, reason);
    } catch (e) {
      setMessage((e as Error).message);
      input.current?.focus();
      return;
    }
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setMessage('');
    let receipt: Ticket | undefined;
    let saved = false;
    try {
      if (ticket && !await matches(ticket, accountId, payload)) {
        setMessage('Nội dung không khớp. Nhập lại đúng phạm vi, nhóm gốc và lý do của yêu cầu trước.');
        return;
      }
      receipt = ticket ?? await issue(accountId, payload);
      if (controller.signal.aborted) return;
      saved = remember(receipt);
      const id = await dispatch(client, payload, receipt.key, controller.signal);
      if (controller.signal.aborted) return;
      discard(receipt);
      pending(null);
      accepted(id);
    } catch (error) {
      if (controller.signal.aborted) return;
      const { status, code } = error as { status?: number; code?: string };
      if (status === 403) {
        discard(receipt ?? null);
        failClosed?.(error);
      } else if (!receipt) {
        setMessage('Không thể tạo khóa an toàn. Kiểm tra kết nối HTTPS của ứng dụng.');
      } else if (!status || status >= 500 || code === 'IDEMPOTENCY_IN_PROGRESS') {
        pending(receipt);
        setMessage('Chưa rõ kết quả. ' + (code ? explanation(code) + ' ' : '') + 'Kiểm tra nhóm trước khi gửi lại cùng yêu cầu.' +
          (saved ? '' : ' Trình duyệt không lưu được khóa. Hãy giữ trang này mở.'));
      } else {
        if (!ticket) discard(receipt);
        setMessage(status === 401 ?
          'Phiên đăng nhập đã hết hạn.' : explanation(code) || 'Không thể gửi yêu cầu. Hãy kiểm tra lại.');
      }
    } finally {
      request.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  }
  return <ModalDialog title={retry ? 'Xác nhận chạy lại' : 'Xác nhận đồng bộ'} busy={busy} onClose={onClose}
    footer={<>
      <button className={kit.btn + ' ' + kit.btnSecondary} disabled={busy} onClick={onClose}>Hủy</button>
      <button className={kit.btn + ' ' + kit.btnPrimary} disabled={blocked || busy} onClick={submit}>
        {busy ? 'Đang gửi…' : ticket ? 'Xác nhận gửi lại' : 'Xác nhận chạy'}
      </button>
    </>}>
    <div className={css.dialog}>
      <strong>{retry ? 'Phần chưa đạt của nhóm ' + intent.parent.groupId.slice(0,8)
        : intent.scope === 'ALL' ? 'Toàn bộ' : 'Tùy chọn'} · {selected.length} tài nguyên</strong>
      {retry && <p>Máy chủ xác định lại phạm vi và bổ sung tài nguyên cha cần phục hồi tại thời điểm chạy.</p>}
      <p>Thứ tự thực hiện theo các tài nguyên phụ thuộc</p>
      <ol tabIndex={0} aria-label="Thứ tự đồng bộ">{selected.map(r => <li key={r.resource}>
        <strong>{nameOf(r.resource)}</strong>
        {!!r.parents.length && <small>Cần có trước · {r.parents.map(nameOf).join(', ')}</small>}
      </li>)}</ol>
      {missing.length > 0 && <NoticeBanner tone="warn">Cần kiểm tra tài nguyên cha trước khi chạy · {missing.map(nameOf).join(', ')}</NoticeBanner>}
      <NoticeBanner tone="warn" title="Ảnh hưởng đến dữ liệu đang sử dụng">
        Các tác vụ dùng chung dữ liệu có thể phải chờ. Thay đổi từ nguồn có thể cần đánh giá lại hồ sơ
        hoặc tạm chặn xử lý khi thiếu liên kết. Hãy tải lại danh sách và kiểm tra phân công sau khi chạy.
      </NoticeBanner>
      {ticket && <p>Chỉ gửi lại nếu đây là cùng yêu cầu. Nếu lần trước chưa được tiếp nhận, thao tác này sẽ khởi chạy đồng bộ.</p>}
      <label htmlFor="sync-reason">Lý do đồng bộ *</label>
      <textarea id="sync-reason" ref={input} required rows={3} placeholder="Ít nhất 5 ký tự" value={reason}
        aria-invalid={message.startsWith('Nhập lý do') || undefined}
        aria-describedby={message ? 'sync-reason-hint sync-message' : 'sync-reason-hint'} disabled={busy} onChange={e => { setReason(e.target.value); setMessage(''); }} />
      <small id="sync-reason-hint">{reason.trim().length}/500</small>
      {blocked && <p role="alert">{enabled ? explanation('SYNC_SCOPE_OVERLAP') : explanation('SYNC_SOURCE_NOT_OPEN')}</p>}
      {message && <div ref={feedback} id="sync-message"><NoticeBanner tone="err">{message}</NoticeBanner></div>}
    </div>
  </ModalDialog>;
}
