import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { Scores } from './scoreModel';

type Draft = { scores: Scores; baseline: Scores; changedElsewhere: boolean };
const empty: Draft = { scores: {}, baseline: {}, changedElsewhere: false };

function differs(scores: Scores, baseline: Scores) {
  return Object.keys(scores).some(id => scores[id] !== baseline[id]);
}

// Each page is keyed by session and ballot. Refreshes preserve unsaved edits until
// the user adopts the saved version or a successful write replaces the draft.
export function useBallotDraft<T extends { serverTime: string }>(
  load: (signal: AbortSignal) => Promise<T>,
  initialScores: (detail: T) => Scores,
  failure: (error: unknown) => string,
) {
  const [detail, setDetail] = useState<T>();
  const [draft, setDraft] = useState(empty);
  const [loading, setLoading] = useState(true);
  const [needsRead, setNeedsRead] = useState(false);
  const [readError, setReadError] = useState<string>();
  const [now, setNow] = useState(Date.now);
  const offset = useRef(0);
  const request = useRef<AbortController | undefined>(undefined);
  const active = useRef(true);
  const writing = useRef(false);

  const read = useCallback(async (replace: boolean) => {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setLoading(true);
    setReadError(undefined);
    try {
      const next = await load(controller.signal);
      if (controller.signal.aborted) return;
      const serverTime = Date.parse(next.serverTime);
      offset.current = serverTime - Date.now();
      setNow(serverTime);
      setDetail(next);
      const baseline = initialScores(next);
      setDraft(current => {
        if (replace || !differs(current.scores, current.baseline)) {
          return { scores: baseline, baseline, changedElsewhere: false };
        }
        return { ...current, baseline, changedElsewhere: current.changedElsewhere || differs(baseline, current.baseline) };
      });
      setNeedsRead(false);
    } catch (error) {
      if (controller.signal.aborted) return;
      setReadError(failure(error));
      if (error instanceof ApiError && [401, 403, 404].includes(error.status)) {
        setDetail(undefined);
        setDraft(empty);
        setNeedsRead(false);
      }
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }, [load, initialScores, failure]);

  useEffect(() => {
    active.current = true;
    void read(true);
    const onFocus = () => {
      if (!writing.current) void read(false);
    };
    window.addEventListener('focus', onFocus);
    const timer = window.setInterval(() => setNow(Date.now() + offset.current), 1000);
    return () => {
      active.current = false;
      request.current?.abort();
      window.removeEventListener('focus', onFocus);
      window.clearInterval(timer);
    };
  }, [read]);

  const changeScore = useCallback((id: string, value: string) => {
    setDraft(current => ({ ...current, scores: { ...current.scores, [id]: value } }));
  }, []);
  function restore() {
    setDraft(current => ({ scores: current.baseline, baseline: current.baseline, changedElsewhere: false }));
  }
  return {
    detail, now, read, loading, readError, needsRead, setNeedsRead, active, writing,
    ...draft, dirty: differs(draft.scores, draft.baseline), changeScore, restore,
  };
}
