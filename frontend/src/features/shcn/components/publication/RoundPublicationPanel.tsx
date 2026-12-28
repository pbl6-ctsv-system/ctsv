import { useCallback, useMemo, useState } from 'react';
import type { AuthClient } from '../../../../shared/types/api';
import type { Round } from '../../types/rounds';
import { roundPublishApi } from '../../api/round-publish';
import { canPublishRound } from '../../model/round-publish.mjs';
import { Button, Card } from '../../ui';
import { PublishRoundDialog } from './PublishRoundDialog';
export function RoundPublicationPanel({
  client,
  round,
  locked,
  onRefresh,
}: {
  client: AuthClient;
  round: Round;
  locked: boolean;
  onRefresh: () => Promise<unknown>;
}) {
  const api = useMemo(() => roundPublishApi(client), [client]);
  const [open, setOpen] = useState(false);
  const published = useCallback(async () => {
    await onRefresh();
  }, [onRefresh]);
  if (!canPublishRound(round, round.tacVu?.phatHanh)) return null;
  return (
    <>
      <Card
        title="Phát hành đợt"
        description="Thông báo đã được Phó phòng duyệt và ký. Kiểm tra tài khoản trước khi gửi lịch và mẫu biên bản."
        action={
          <Button variant="primary" icon="send" disabled={locked} onClick={() => setOpen(true)}>
            Phát hành đợt
          </Button>
        }
      />
      {open && (
        <PublishRoundDialog
          api={api}
          dotId={round.id}
          tenDot={round.tenDot}
          onPublished={published}
          onClose={() => setOpen(false)}
        />
      )}
    </>
  );
}
