import { useEffect, useRef, useState } from 'react';
import type { SchedulesApi } from '../api/schedules';
import type { ScheduleAccepted, SchedulePage, ScheduleQuery } from '../types/schedules';
import { canSchedule, isSchedulingActive, startSchedulePolling } from '../model/schedule.mjs';

export type ScheduleFailure = { status?: number; code?: string; message?: string; fields?: string[] };
type Options = {
  api: SchedulesApi;
  roundId: string;
  active: boolean;
  onSnapshot: (page: SchedulePage) => void;
  refreshRound: (signal?: AbortSignal) => Promise<unknown>;
  onLock: (locked: boolean) => void;
  onAccepted: () => void;
};
export function useRoundSchedule(options: Options) {
  const { api, roundId, active } = options;
  const [data, setData] = useState<SchedulePage | null>(null),
    [query, setQuery] = useState<ScheduleQuery>({ page: 0, size: 50, sort: 'maLop,asc' }),
    [epoch, setEpoch] = useState(0);
  const [loading, setLoading] = useState(false),
    [writing, setWriting] = useState(false),
    [blocked, setBlocked] = useState(false),
    [reconciled, setReconciled] = useState(false),
    [denied, setDenied] = useState(false),
    [error, setError] = useState<ScheduleFailure | null>(null),
    [notice, setNotice] = useState(''),
    [knownScheduler, setKnownScheduler] = useState(false);
  const latest = useRef(options);
  latest.current = options;
  const alive = useRef(true),
    latch = useRef(false),
    poll = useRef<{ stop: () => void } | null>(null),
    readback = useRef<AbortController | null>(null);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      poll.current?.stop();
      readback.current?.abort();
    };
  }, []);
  useEffect(() => {
    latest.current.onLock(writing || blocked);
  }, [writing, blocked]);
  function accept(page: SchedulePage) {
    if (page.dotId !== roundId) throw new Error('Kết quả không thuộc đợt đang mở.');
    setData(page);
    setKnownScheduler(previous => page.canSchedule || (isSchedulingActive(page) && previous));
    latest.current.onSnapshot(page);
  }
  useEffect(() => {
    if (!active || writing || denied) return;
    setLoading(true);
    const current = startSchedulePolling(
      signal => api.list(roundId, query, signal),
      page => {
        accept(page);
        setLoading(false);
        setError(null);
      },
      failure => {
        setLoading(false);
        setError(failure);
        if (failure.status === 403) {
          setDenied(true);
          setData(null);
          setKnownScheduler(false);
        }
      }
    );
    poll.current = current;
    return () => current.stop();
  }, [api, roundId, query, epoch, active, writing, denied]);
  useEffect(() => {
    if (!active) readback.current?.abort();
  }, [active]);
  async function reconcile() {
    if (latch.current) return false;
    latch.current = true;
    poll.current?.stop();
    readback.current?.abort();
    const controller = new AbortController();
    readback.current = controller;
    setLoading(true);
    setError(null);
    setReconciled(false);
    try {
      const [page] = await Promise.all([
        api.list(roundId, query, controller.signal),
        latest.current.refreshRound(controller.signal),
      ]);
      if (!alive.current || controller.signal.aborted) return false;
      accept(page);
      setReconciled(true);
      setDenied(false);
      return true;
    } catch (failure) {
      if (alive.current && !controller.signal.aborted) {
        setError(failure as ScheduleFailure);
        if ((failure as ScheduleFailure).status === 403) {
          setDenied(true);
          setData(null);
        }
      }
      return false;
    } finally {
      latch.current = false;
      if (alive.current && !controller.signal.aborted) {
        setLoading(false);
        setEpoch(n => n + 1);
      }
    }
  }
  async function command<T>(write: () => Promise<T>, success: string, startsRun = false): Promise<T> {
    if (latch.current || blocked || loading || error || !active || !canSchedule(data))
      throw new Error('Đọc lại lịch và kiểm tra quyền trước khi thao tác.');
    latch.current = true;
    poll.current?.stop();
    setWriting(true);
    setError(null);
    setNotice('');
    setReconciled(false);
    let committed = false;
    try {
      const value = await write();
      committed = true;
      if (startsRun && alive.current) latest.current.onAccepted();
      const controller = new AbortController();
      readback.current = controller;
      const [page] = await Promise.all([
        api.list(roundId, query, controller.signal),
        latest.current.refreshRound(controller.signal),
      ]);
      if (!alive.current || controller.signal.aborted)
        throw Object.assign(new Error('Đã rời đợt đang xử lý.'), { code: 'READBACK_REQUIRED' });
      accept(page);
      setNotice(success);
      return value;
    } catch (failure) {
      const original = failure as ScheduleFailure;
      const result = committed
        ? Object.assign(new Error('Cần đọc lại kết quả.'), { code: 'READBACK_REQUIRED' })
        : original;
      if (alive.current) {
        setError(result);
        if (committed || !original.status || original.status >= 500) {
          setBlocked(true);
          setReconciled(false);
        }
        if (original.status === 403) {
          setDenied(true);
          setData(null);
          setKnownScheduler(false);
        }
      }
      throw result;
    } finally {
      latch.current = false;
      if (alive.current) {
        setWriting(false);
        setEpoch(n => n + 1);
      }
    }
  }
  const start = (mode: Parameters<SchedulesApi['start']>[1]) =>
    command<ScheduleAccepted>(
      () => api.start(roundId, mode),
      'Đã nhận yêu cầu xếp lịch. Kết quả sẽ tự cập nhật.',
      true
    );
  const retry = (input: Parameters<SchedulesApi['retry']>[1]) =>
    command<ScheduleAccepted>(
      () => api.retry(roundId, input),
      'Đã nhận yêu cầu chạy lại. Lịch đã xếp thành công được giữ nguyên.',
      true
    );
  return {
    data,
    query,
    setQuery,
    loading,
    writing,
    blocked,
    reconciled,
    denied,
    error,
    notice,
    knownScheduler,
    mayWrite: !blocked && !writing && !loading && !error && canSchedule(data),
    start,
    retry,
    manual: (meetingId: string, input: Parameters<SchedulesApi['manual']>[2]) =>
      command(() => api.manual(roundId, meetingId, input), 'Đã lưu lịch thủ công và cập nhật tiến độ.'),
    reconcile,
    acknowledge() {
      if (reconciled) {
        setBlocked(false);
        setReconciled(false);
        setError(null);
        setNotice('Đã đối chiếu kết quả. Bạn có thể tiếp tục theo trạng thái hiện tại.');
      }
    },
    reload() {
      setDenied(false);
      setEpoch(n => n + 1);
    },
  };
}
