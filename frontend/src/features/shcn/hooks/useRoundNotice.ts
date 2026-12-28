import { useEffect, useRef, useState } from 'react';
import type { RoundNoticesApi } from '../api/round-notices';
import type { RoundNoticeState } from '../types/round-notices';
import type { PdfGeometry } from '../../../shared/ui/pdf';
import { createRoundNoticeSession } from '../model/round-notice.mjs';
const initial = (): RoundNoticeState => ({
  listing: null,
  dossier: null,
  reading: true,
  busy: false,
  blocked: false,
  error: '',
  epoch: 0,
});
export function useRoundNotice(
  api: RoundNoticesApi,
  dotId: string,
  onRefresh: (signal?: AbortSignal) => Promise<unknown>
) {
  const [state, setState] = useState(initial),
    resource = useRef<ReturnType<typeof createRoundNoticeSession> | null>(null),
    refresh = useRef(onRefresh);
  refresh.current = onRefresh;
  useEffect(() => {
    setState(initial());
    const session = createRoundNoticeSession({
      api,
      dotId,
      onChange: setState,
      onRefresh: (signal?: AbortSignal) => refresh.current(signal),
    });
    resource.current = session;
    void session.start();
    return () => {
      session.dispose();
      if (resource.current === session) resource.current = null;
    };
  }, [api, dotId]);
  return {
    state,
    read: () => resource.current?.readLatest(),
    upload: (file: File) => resource.current?.upload(file),
    submit: (key: string) => resource.current?.submit(key),
    remove: () => resource.current?.remove(),
    sign: (box: PdfGeometry, key: string) => resource.current?.sign(box, key),
    returnNotice: (reason: string) => resource.current?.returnNotice(reason),
    reconcile: (reason: string) => resource.current?.reconcile(reason),
  };
}
