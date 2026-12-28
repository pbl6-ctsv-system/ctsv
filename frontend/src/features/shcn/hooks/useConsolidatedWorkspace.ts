import { useShcnInitialAccess } from '../initialAccess';
import { useCallback, useEffect, useRef, useState } from 'react';
import type { ConsolidatedAssignmentsApi } from '../api/consolidated-assignments';
import type {
  ConsolidatedCapabilities,
  ConsolidatedDetail,
  ConsolidatedSelection,
  ConsolidatedSnapshot,
} from '../types/consolidated-assignments';
import {
  consolidatedError,
  initialConsolidatedStatus,
  latestAcademicYear,
  readConsolidatedSnapshot,
  requiresReadBack,
} from '../model/consolidated-assignments.mjs';

const locationId = () =>
  typeof window === 'undefined' ? null : new URLSearchParams(window.location.search).get('tongHopId');
function writeLocation(id: string | null) {
  const url = new URL(window.location.href);
  if (id) url.searchParams.set('tongHopId', id);
  else url.searchParams.delete('tongHopId');
  if (url.href !== window.location.href) window.history.pushState(null, '', url);
}

export function useConsolidatedWorkspace(api: ConsolidatedAssignmentsApi) {
  const takeInitial = useShcnInitialAccess();
  const [selection, setSelection] = useState<ConsolidatedSelection>(() => ({
    id: locationId(),
    year: '',
    status: '',
    page: 0,
  }));
  const selectionRef = useRef(selection);
  selectionRef.current = selection;
  const defaultFilterApplied = useRef(false);
  const [capabilities, setCapabilities] = useState<ConsolidatedCapabilities | null>(null),
    [years, setYears] = useState<string[]>([]);
  const [snapshot, setSnapshot] = useState<ConsolidatedSnapshot | null>(null),
    [loading, setLoading] = useState(false),
    [booting, setBooting] = useState(true);
  const [busy, setBusy] = useState(false),
    [blocked, setBlocked] = useState(false),
    [error, setError] = useState(''),
    [notice, setNotice] = useState('');
  const [errorCode, setErrorCode] = useState<string | undefined>();
  const [errorStatus, setErrorStatus] = useState<number | undefined>(),
    [fields, setFields] = useState<string[]>([]),
    [accessRevision, setAccessRevision] = useState(0),
    [readRevision, setReadRevision] = useState(0);
  const mounted = useRef(true),
    writing = useRef(false),
    pendingRead = useRef<AbortController | null>(null),
    skipRead = useRef<string | null>(null),
    recovery = useRef<ConsolidatedSelection | null>(null);
  const lastLocation = useRef(typeof window === 'undefined' ? '' : window.location.href);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      pendingRead.current?.abort();
    };
  }, []);
  const publish = useCallback((value: ConsolidatedSnapshot) => {
    setSnapshot(value);
    setCapabilities(value.list.capabilities);
    setError('');
    setErrorCode(undefined);
    setErrorStatus(undefined);
    setFields([]);
    setBlocked(false);
    recovery.current = null;
  }, []);
  useEffect(() => {
    const abort = new AbortController();
    setBooting(true);
    void (async () => {
      try {
        const access = await (takeInitial()?.consolidated ?? api.list({ page: 0, size: 1 }, abort.signal));
        if (abort.signal.aborted) return;
        if (access.capabilities?.canRead !== true)
          throw Object.assign(new Error('FORBIDDEN'), { status: 403, code: 'FORBIDDEN' });
        if (!defaultFilterApplied.current) {
          defaultFilterApplied.current = true;
          setSelection(old => ({ ...old, status: initialConsolidatedStatus(access.capabilities) }));
        }
        setCapabilities(access.capabilities);
        const data = await api.years(abort.signal);
        if (abort.signal.aborted) return;
        const known = [...new Set(data.items.filter(value => typeof value === 'string' && value.length > 0))];
        setYears(known);
        setSelection(old => (old.year || old.id ? old : { ...old, year: latestAcademicYear(known) }));
      } catch (e) {
        if (!abort.signal.aborted) {
          const failure = e as { status?: number; code?: string };
          setError(consolidatedError(e));
          setErrorStatus(failure.status);
          setErrorCode(failure.code);
          if (failure.status === 401 || failure.status === 403) {
            setCapabilities(null);
            setSnapshot(null);
          }
          setBlocked(true);
        }
      } finally {
        if (!abort.signal.aborted) setBooting(false);
      }
    })();
    return () => abort.abort();
  }, [api, takeInitial, accessRevision]);
  const readable = capabilities?.canRead === true;
  useEffect(() => {
    if (!readable || writing.current || (!selection.id && !selection.year)) return;
    const key = JSON.stringify(selection);
    if (skipRead.current === key) {
      skipRead.current = null;
      return;
    }
    const abort = new AbortController();
    pendingRead.current?.abort();
    pendingRead.current = abort;
    setLoading(true);
    setError('');
    setErrorCode(undefined);
    setErrorStatus(undefined);
    void readConsolidatedSnapshot(api, selection, abort.signal)
      .then(value => {
        if (!abort.signal.aborted) publish(value as ConsolidatedSnapshot);
      })
      .catch(e => {
        if (!abort.signal.aborted) {
          const failure = e as { status?: number; code?: string };
          setError(consolidatedError(e));
          setErrorStatus(failure.status);
          setErrorCode(failure.code);
          setBlocked(true);
          if (failure.status === 401 || failure.status === 403) {
            setCapabilities(null);
            setSnapshot(null);
          }
        }
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
    return () => abort.abort();
  }, [api, readable, selection, readRevision, publish]);
  const select = useCallback((next: ConsolidatedSelection, history = true) => {
    if (writing.current) return;
    pendingRead.current?.abort();
    setSnapshot(null);
    setError('');
    setErrorCode(undefined);
    setNotice('');
    setSelection(next);
    if (history) writeLocation(next.id);
    lastLocation.current = window.location.href;
  }, []);
  useEffect(() => {
    const pop = () => {
      if (!window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))) {
        window.history.pushState(null, '', lastLocation.current);
        return;
      }
      select({ ...selectionRef.current, id: locationId() }, false);
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, [select]);
  const readLatest = useCallback(() => {
    if (writing.current) return;
    skipRead.current = null;
    if (recovery.current) {
      writeLocation(recovery.current.id);
      lastLocation.current = window.location.href;
      setSelection(recovery.current);
    }
    setReadRevision(v => v + 1);
    setAccessRevision(v => v + 1);
  }, []);
  // Signing can change metadata while the same PDF remains visible. Publish a complete snapshot
  // without replacing the detail with a loading screen (which would destroy the shared viewer).
  const refreshAfterSigning = useCallback(async () => {
    const selected = selectionRef.current;
    if (!selected.id || writing.current) throw new Error('Không thể đồng bộ bản tổng hợp lúc này.');
    const abort = new AbortController();
    pendingRead.current?.abort();
    pendingRead.current = abort;
    try {
      const fresh = (await readConsolidatedSnapshot(api, selected, abort.signal)) as ConsolidatedSnapshot;
      if (
        abort.signal.aborted ||
        !mounted.current ||
        JSON.stringify(selected) !== JSON.stringify(selectionRef.current)
      )
        throw new DOMException('Read superseded', 'AbortError');
      publish(fresh);
      setNotice('');
    } catch (error) {
      if (!abort.signal.aborted && mounted.current) {
        const failure = error as { status?: number; code?: string };
        setBlocked(true);
        setError(consolidatedError(error));
        setErrorStatus(failure.status);
        setErrorCode(failure.code);
        if (failure.status === 401 || failure.status === 403) {
          setCapabilities(null);
          setSnapshot(null);
        }
      }
      throw error;
    } finally {
      if (pendingRead.current === abort) pendingRead.current = null;
    }
  }, [api, publish]);
  async function mutate(write: () => Promise<ConsolidatedDetail | void>, message: string, year?: string) {
    if (writing.current || blocked || loading || booting) return false;
    writing.current = true;
    pendingRead.current?.abort();
    setBusy(true);
    setLoading(false);
    setError('');
    setErrorCode(undefined);
    setNotice('');
    setFields([]);
    // A create may time out after committing. Recovery must inspect the submitted year even when
    // the user changed year inside the modal, rather than accidentally inspecting the old list.
    if (year) recovery.current = { ...selectionRef.current, id: null, year, page: 0 };
    let committed = false;
    try {
      const result = await write();
      committed = true;
      const next = {
        ...selectionRef.current,
        id: result?.id ?? null,
        year: result?.namHoc ?? year ?? selectionRef.current.year,
        page: 0,
      };
      recovery.current = next;
      const fresh = (await readConsolidatedSnapshot(api, next)) as ConsolidatedSnapshot;
      if (!mounted.current) return true;
      skipRead.current = JSON.stringify(next);
      setSelection(next);
      writeLocation(next.id);
      lastLocation.current = window.location.href;
      publish(fresh);
      setNotice(message);
      return true;
    } catch (e) {
      if (mounted.current) {
        const failure = e as { status?: number; code?: string; fields?: string[] };
        setError(
          committed
            ? 'Thao tác đã được ghi nhận nhưng chưa đọc đủ dữ liệu mới. Hãy đọc lại trước khi tiếp tục. ' +
                consolidatedError(e)
            : consolidatedError(e)
        );
        setErrorStatus(failure.status);
        setErrorCode(failure.code);
        setFields(failure.fields ?? []);
        setBlocked(committed || requiresReadBack(e));
        if (!committed && !requiresReadBack(e)) recovery.current = null;
        if (failure.status === 401 || failure.status === 403) {
          setCapabilities(null);
          setSnapshot(null);
        }
      }
      return false;
    } finally {
      writing.current = false;
      if (mounted.current) setBusy(false);
    }
  }
  const showError = useCallback((message: string) => {
    setError(message);
    setErrorCode(undefined);
    setNotice('');
  }, []);
  return {
    selection,
    capabilities,
    years,
    snapshot,
    loading,
    booting,
    busy,
    blocked,
    error,
    errorStatus,
    errorCode,
    notice,
    fields,
    readLatest,
    refreshAfterSigning,
    mutate,
    showError,
    open: (id: string) => select({ ...selectionRef.current, id }),
    back: () =>
      select({
        ...selectionRef.current,
        id: null,
        year: snapshot?.detail?.namHoc ?? selectionRef.current.year,
      }),
    setYear: (year: string) => select({ ...selectionRef.current, id: null, year, page: 0 }),
    setStatus: (status: string) => select({ ...selectionRef.current, status, page: 0 }),
    setPage: (page: number) => select({ ...selectionRef.current, page }),
  };
}
