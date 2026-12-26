import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type RefObject } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import type { PdfReadingView } from '../../../shared/ui/pdf';
import { ReviewDialog } from './ReviewDialog';
import { ReviewList, type Queue, type FacultyIndex } from './ReviewList';
import { ClassScores, type ReloadRound } from './AdjustmentTab';
import { listReviewClasses, type ReviewClassItem, type ReviewConfirmation } from '../api/review';
import { progress, type Progress } from '../api/results';
import { useDrlRead } from '../shared/useDrlRead';
import { collectPages } from '../shared/collectPages';
import css from '../dossier/DossierLayout.module.css';

type Props = {
  client: AuthClient; roundId: string; reloadRound: ReloadRound;
  readOnly: boolean; published: boolean; active: boolean; canReadRound: boolean; semester: string; root: RefObject<HTMLElement | null>;
  initialTarget?: string; source?: Progress[]; onProgress?: (message?: string) => void;
};
type Confirmation = Pick<ReviewClassItem, 'classRoundId' | 'confirmedAt' | 'confirmerId'>;

export function ReviewTab({ readOnly, client, roundId, reloadRound, active, published, initialTarget, source, onProgress, canReadRound, semester, root }: Props) {
  const previous = useRef<{ top: number; focus: HTMLElement | null } | undefined>(undefined);
  const direct = !published && !!initialTarget && initialTarget !== 'pending';
  const [queue, setQueue] = useState<Queue | undefined>(() => direct
    ? { ids: [initialTarget], index: 0 } : undefined);
  const position = useRef({fileId:'', top:0});
  const [views,setViews] = useState<Record<'summary'|'minutes',PdfReadingView>>({
    summary:{fit:'auto',zoom:1}, minutes:{fit:'page',zoom:1},
  });
  const [notice, setNotice] = useState('');
  const [revision, setRevision] = useState(0);
  const [changes, setChanges] = useState(new Map<string, Confirmation>());
  const load = useCallback(async (signal: AbortSignal) => {
    const rows = await collectPages<ReviewClassItem>(index => listReviewClasses(client, roundId, index, 100, signal));
    if (new Set(rows.map(row => row.classRoundId)).size !== rows.length)
      throw new Error('Danh sách hồ sơ đã thay đổi. Hãy tải lại.');
    return rows.sort((a,b) => Date.parse(a.facultySignedAt)-Date.parse(b.facultySignedAt));
  }, [client, roundId]);
  const list = useDrlRead(load, active, revision);
  const loadFaculties = useCallback(async (signal: AbortSignal) => {
    const rows = source && !revision ? source : await collectPages<Progress>(index =>
      progress(client, roundId, index, signal, '', '', 100));
    const result: FacultyIndex = new Map();
    for (const row of rows) {
      if (row.roundId !== roundId || result.has(row.classRoundId)) throw new Error('Cần tải lại thông tin Khoa.');
      result.set(row.classRoundId,row);
    }
    return result;
  }, [client, roundId, source, revision]);
  const faculties = useDrlRead(loadFaculties, active && canReadRound);
  const rows = useMemo(() => (list.data ?? []).map(row => {
    const update = changes.get(row.classRoundId);
    return update ? {...row,...update} : row;
  }).sort((a,b) => Number(!!a.confirmedAt) - Number(!!b.confirmedAt) ||
    (a.confirmedAt && b.confirmedAt ? Date.parse(b.confirmedAt)-Date.parse(a.confirmedAt) : 0)), [list.data, changes]);
  const byId = useMemo(() => new Map(rows.map(row => [row.classRoundId,row])), [rows]);
  const id = queue?.ids[queue.index];
  const current = id && byId.get(id);
  useLayoutEffect(() => {
    if (!queue && previous.current && active && root.current) {
      root.current.scrollTop = previous.current.top;
      previous.current.focus?.focus({preventScroll:true});
      previous.current = undefined;
    }
  }, [queue,active,root]);
  function open(value: Queue) {
    position.current = {fileId:'',top:0};
    previous.current = {
      top: root.current?.scrollTop ?? 0,
      focus: document.activeElement instanceof HTMLElement ? document.activeElement : null,
    };
    setNotice('');
    setQueue(value);
  }
  const sync = useCallback(({classRoundId, confirmedAt, confirmerId}: Confirmation) => {
    setChanges(old => new Map(old).set(classRoundId,{classRoundId,confirmedAt,confirmerId}));
  }, []);
  useEffect(() => {
    if (!active) {
      setChanges(new Map());
      setNotice('');
      if (!published) setQueue(undefined);
    }
  }, [active,published]);
  function refresh() {
    setChanges(new Map());
    setRevision(value => value+1);
    setNotice('');
  }
  function close() {
    if (direct && onProgress) onProgress();
    else setQueue(undefined);
  }
  function move(index: number) {
    setNotice('');
    if (queue) setQueue({...queue,index});
  }
  const next = queue ? queue.ids.findIndex((key,i) => i > queue.index && byId.get(key)?.confirmedAt === null) : -1;
  function confirmed(result: ReviewConfirmation, code: string) {
    sync(result);
    const message = 'Đã xác nhận hồ sơ lớp ' + code + '.';
    if (direct && onProgress) return onProgress(message);
    if (next >= 0) move(next);
    else close();
    setNotice(message);
  }

  return <div className={css.panel} data-reading={!!current}>
    {notice && !queue && <NoticeBanner tone="ok">{notice}</NoticeBanner>}
    {active && list.data && faculties.loading && <StatePanel loading/>}
    {active && !list.data && <StatePanel loading={list.loading} error={list.error} onRetry={list.retry}/>}
    <div hidden={!active || !list.data || faculties.loading || !!queue}>
      {faculties.error && <NoticeBanner tone="warn">Chưa tải được thông tin Khoa. Bạn vẫn có thể rà soát hồ sơ.</NoticeBanner>}
      <ReviewList readOnly={readOnly} published={published} pending={initialTarget === 'pending' && !published} rows={rows} faculties={faculties.data}
        refresh={refresh} progress={onProgress && (() => onProgress())} open={open}/>
    </div>
    {active && queue && list.data && (current ?
      <ReviewDialog key={current.classRoundId} client={client} roundId={roundId} classRoundId={current.classRoundId}
        onClose={close} workspace={{ readOnly: published || readOnly, position, progress:published ? faculties.data?.get(current.classRoundId) : undefined, queue, direct, semester, faculty:faculties.data?.get(current.classRoundId)?.facultyName,
          next:next < 0 ? undefined : next, move, confirmed, sync, notice, views,
          changeView:(type,view) => setViews(prev => ({...prev,[type]:view})),
          scores:<ClassScores client={client} target={current} active reloadRound={reloadRound}/> }}/>
      : <div className={css.empty}>Không tìm thấy hồ sơ lớp trong đợt này.
        <button className={css.link} onClick={close}>Quay lại</button></div>)}
  </div>;
}
