import { useCallback, useEffect, useRef, useState } from 'react';
import type { PdfGeometry } from '../../../shared/ui/pdf';
import type { ClassMinutesApi } from '../api/class-minutes';
import type { MinutesSigningState } from '../types/class-minutes';
import { createMinutesSigningSession } from '../model/class-minutes.mjs';

const initial = (): MinutesSigningState => ({
  dossier: null,
  reading: true,
  busy: false,
  blocked: false,
  error: '',
});
export function useClassMinutesSigning(api: ClassMinutesApi, id: string, onRefresh: () => Promise<unknown>) {
  const [state, setState] = useState<MinutesSigningState>(initial);
  const current = useRef<ReturnType<typeof createMinutesSigningSession> | null>(null),
    refresh = useRef(onRefresh);
  refresh.current = onRefresh;
  useEffect(() => {
    setState(initial());
    const session = createMinutesSigningSession({
      api,
      id,
      onChange: setState,
      onRefresh: () => refresh.current(),
    });
    current.current = session;
    void session.start();
    return () => {
      session.dispose();
      if (current.current === session) current.current = null;
    };
  }, [api, id]);
  const readLatest = useCallback(() => current.current?.readLatest() ?? Promise.resolve(false), []);
  const preview = useCallback(
    (version: string) => current.current?.preview(version) ?? Promise.resolve(false),
    []
  );
  const sign = useCallback(
    (step: number, box: PdfGeometry, key: string) =>
      current.current?.sign(step, box, key) ?? Promise.resolve(false),
    []
  );
  const reconcile = useCallback(() => current.current?.reconcile() ?? Promise.resolve(false), []);
  return {
    state: state.dossier && state.dossier.id !== id ? initial() : state,
    readLatest,
    preview,
    sign,
    reconcile,
  };
}
