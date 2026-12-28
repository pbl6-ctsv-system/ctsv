import { useCallback, useEffect, useRef, useState } from 'react';
import type { PdfGeometry } from '../../../shared/ui/pdf';
import type { ConsolidatedAssignmentsApi } from '../api/consolidated-assignments';
import type { BghSigningState } from '../types/bgh-signing';
import { createBghSigningSession } from '../model/bgh-signing.mjs';

const initial = (): BghSigningState => ({
  dossier: null,
  reading: true,
  busy: false,
  blocked: false,
  synced: false,
  error: '',
  fields: [],
});
export function useBghSigning(
  api: ConsolidatedAssignmentsApi,
  id: string,
  onRefresh: () => Promise<unknown>
) {
  const [state, setState] = useState<BghSigningState>(initial);
  const resource = useRef<ReturnType<typeof createBghSigningSession> | null>(null);
  const refresh = useRef(onRefresh);
  refresh.current = onRefresh;
  useEffect(() => {
    setState(initial());
    const session = createBghSigningSession({
      api,
      id,
      onChange: setState,
      onRefresh: () => refresh.current(),
    });
    resource.current = session;
    void session.start();
    return () => {
      session.dispose();
      if (resource.current === session) resource.current = null;
    };
  }, [api, id]);
  const readLatest = useCallback(() => resource.current?.readLatest() ?? Promise.resolve(false), []);
  const sign = useCallback(
    (box: PdfGeometry, key: string) => resource.current?.sign(box, key) ?? Promise.resolve(false),
    []
  );
  const reconcile = useCallback(
    (reason: string) => resource.current?.reconcile(reason) ?? Promise.resolve(false),
    []
  );
  const clearError = useCallback(() => resource.current?.clearError(), []);
  return {
    state: state.dossier && state.dossier.id !== id ? initial() : state,
    readLatest,
    sign,
    reconcile,
    clearError,
  };
}
