import { useEffect, useState } from 'react';
import type { RoundPublishApi } from '../../api/round-publish';
import type { PublishCheck, PublishState } from '../../types/round-publish';
import { createPublishSession, publishError, hasBlockingRecipientIssues } from '../../model/round-publish.mjs';
import { Banner, Button, Modal, StateView, Table } from '../../ui';

export function PublishEligibility({ check }: { check: PublishCheck }) {
  const blocked = hasBlockingRecipientIssues(check);
  return (
    <>
      {!check.duocPhatHanh && (
        <Banner tone="warning" title="Đợt chưa đủ điều kiện phát hành">
          {check.lyDo.length
            ? check.lyDo.map(code => publishError({ code })).join(' ')
            : 'Đọc lại trạng thái đợt để kiểm tra điều kiện.'}
        </Banner>
      )}
      {check.lopLoi.length > 0 ? (
        <>
          <Banner
            tone={blocked ? 'danger' : 'warning'}
            title={blocked ? 'Cần kiểm tra GVCN và Lớp trưởng' : 'Một số lớp chưa có Lớp trưởng hợp lệ'}
          >
            {blocked
              ? 'Bổ sung tài khoản GVCN còn thiếu và đối chiếu các lớp có nhiều Lớp trưởng trước khi phát hành.'
              : 'Thiếu tài khoản hoặc phân công Lớp trưởng không chặn phát hành. Lịch họp và mẫu biên bản vẫn được gửi đến GVCN và Sinh viên có tài khoản hợp lệ.'}
          </Banner>
          <Table
            caption="Lớp cần đối chiếu người nhận"
            rows={check.lopLoi}
            rowKey={r => r.maLop}
            columns={[
              { key: 'class', label: 'Lớp', render: r => r.tenLop || r.maLop },
              { key: 'faculty', label: 'Khoa', render: r => r.maKhoa },
              {
                key: 'teacher',
                label: 'GVCN',
                render: r => (r.thieuTaiKhoanGvcn ? 'Thiếu tài khoản' : 'Đã có'),
              },
              {
                key: 'president',
                label: 'Lớp trưởng',
                render: r =>
                  r.trungLopTruong
                    ? 'Nhiều Lớp trưởng'
                    : r.thieuTaiKhoanLopTruong
                      ? 'Chưa có Lớp trưởng hợp lệ'
                      : 'Đã có',
              },
              {
                key: 'status',
                label: 'Tình trạng',
                render: r =>
                  r.thieuTaiKhoanGvcn || r.trungLopTruong
                    ? 'Cần xử lý trước phát hành'
                    : 'Cảnh báo, vẫn được phát hành',
              },
            ]}
          />
        </>
      ) : check.duocPhatHanh ? (
        <Banner tone="success" title={`${check.tongSoLop}/${check.tongSoLop} lớp đủ điều kiện phát hành`}>
          Tất cả lớp đã có tài khoản GVCN và đúng một Lớp trưởng.
        </Banner>
      ) : null}
      {check.soSinhVienChuaCoTaiKhoan > 0 && (
        <Banner tone="warning" title={`${check.soSinhVienChuaCoTaiKhoan} sinh viên chưa có tài khoản`}>
          Các sinh viên này chưa nhận được thông báo qua hộp thư. Việc này không chặn phát hành.
        </Banner>
      )}
    </>
  );
}

export function PublishRoundDialog({
  api,
  dotId,
  tenDot,
  onPublished,
  onClose,
}: {
  api: RoundPublishApi;
  dotId: string;
  tenDot: string;
  onPublished: () => Promise<unknown>;
  onClose: () => void;
}) {
  const [state, setState] = useState<PublishState | null>(null),
    [session, setSession] = useState<ReturnType<typeof createPublishSession> | null>(null);
  useEffect(() => {
    const current = createPublishSession({ api, dotId, onChange: setState, onPublished });
    setSession(current);
    setState(current.getState());
    void current.read();
    return () => current.dispose();
  }, [api, dotId, onPublished]);
  const busy = !!state?.busy || !!state?.reading;
  useEffect(() => {
    const leave = (event: Event) => {
      if (busy) event.preventDefault();
    };
    const unload = (event: BeforeUnloadEvent) => {
      if (busy) event.preventDefault();
    };
    window.addEventListener('shcn-leave', leave);
    window.addEventListener('beforeunload', unload);
    return () => {
      window.removeEventListener('shcn-leave', leave);
      window.removeEventListener('beforeunload', unload);
    };
  }, [busy]);
  return (
    <Modal
      open
      title="Phát hành đợt SHCN"
      size="lg"
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            {state?.complete ? 'Đóng' : 'Để sau'}
          </Button>
          {!state?.complete && !state?.forbidden && (
            <Button disabled={busy} onClick={() => void session?.read()}>
              Kiểm tra lại
            </Button>
          )}
          {!state?.complete && (
            <Button
              variant="primary"
              loading={!!state?.busy}
              disabled={
                busy ||
                !state?.check?.duocPhatHanh ||
                hasBlockingRecipientIssues(state.check) ||
                state.blocked ||
                state.published ||
                state.forbidden
              }
              onClick={() => void session?.publish()}
            >
              Xác nhận phát hành
            </Button>
          )}
        </>
      }
    >
      <p>
        <strong>{tenDot}</strong>
      </p>
      <Banner
        tone="warning"
        title="Sau khi phát hành, toàn bộ đợt và lịch họp sẽ khóa cứng không thể sửa hay hủy"
      >
        Lịch họp và mẫu biên bản sẽ được gửi đến hộp thư của GVCN, Lớp trưởng và Sinh viên có tài khoản.
      </Banner>
      {!state || state.reading ? (
        <StateView state="loading" title="Đang kiểm tra điều kiện phát hành…" />
      ) : state.complete ? (
        <Banner tone="success" title="Đã phát hành đợt">
          Đợt và lịch họp đã khóa. Xem tiến độ thông báo trong chi tiết đợt.
        </Banner>
      ) : (
        <>
          {state.error && (
            <Banner
              tone="danger"
              title={state.forbidden ? 'Bạn không còn quyền phát hành' : 'Chưa hoàn tất phát hành'}
            >
              {state.error}
              {state.blocked && !state.forbidden && (
                <p>Kiểm tra lại kết quả trước khi tiếp tục. Hệ thống không tự gửi lại lệnh phát hành.</p>
              )}
            </Banner>
          )}
          {state.check && !state.published && <PublishEligibility check={state.check} />}
        </>
      )}
    </Modal>
  );
}
