import { DossierPdf } from '../dossier/DossierPdf';
import { classLabel } from '../shared/display';
import { BackArrow } from '../shared/BackArrow';
import type { Progress } from '../api/results';
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { type PdfReadingView } from '../../../shared/ui/pdf';
import { confirmReview, downloadReviewPdf, getReviewDetail, type ReviewConfirmation, type ReviewDetail } from '../api/review';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import { minute, type Queue } from './ReviewList';
import css from '../dossier/DossierLayout.module.css';

type Props = { client: AuthClient; roundId: string; classRoundId: string; onClose: () => void };
const labels = { summary: 'Bảng tổng hợp', minutes: 'Biên bản' };
type DocumentType = keyof typeof labels;

function Documents({ client, data, workspace, children }: {
  client: AuthClient; data: ReviewDetail; workspace?: Workspace;
  children?: (controls: ReactNode, content: ReactNode) => ReactNode;
}) {
  const types = (['summary','minutes'] as const).filter(type => data[type].allowedActions.length);
  const saved = workspace?.position.current;
  const [selected, select] = useState<DocumentType>(() => types.find(t => data[t].fileId === saved?.fileId) ??
    types.find(t => data[t].allowedActions.includes('viewAttachment')) ?? types[0]);
  const [compare,setCompare] = useState(false);
  const [visited,setVisited] = useState(false);
  const [localViews,setViews] = useState<Record<DocumentType,PdfReadingView>>({
    summary:{fit:'auto',zoom:1}, minutes:{fit:'page',zoom:1},
  });
  const positions = useRef({ summary:0, minutes:0 });
  const [error, setError] = useState<Error>();
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  const type = types.includes(selected) ? selected : types[0];

  const file = data[type];
  async function download() {
    if (pending.current) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setError(undefined);
    try {
      await downloadReviewPdf(client, data.roundId, data.classRoundId, type, request.signal);
    } catch (cause) {
      if (!request.signal.aborted) setError(normalizeNetworkError(cause));
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }
  const controls = <div className={css.documents} role="group" aria-label="Nội dung hồ sơ">
    {workspace && <h3>Tài liệu đã ký</h3>}
    {types.map(t => <button className={css.document} key={t} disabled={busy} aria-pressed={!compare && type === t}
      onClick={() => { setCompare(false); select(t); setError(undefined); }}>
      <Icon name="file" size={18}/>
      <span>{labels[t]}{workspace && data[t].pageCount && <small aria-hidden>PDF · {data[t].pageCount} trang</small>}</span>
      {workspace && <span className={css.signed} aria-hidden>✓ {t === 'summary' ? '3/3' : '2/2'}</span>}
    </button>)}
    {workspace && <>
      <small className={css.signedAt}>Khoa ký {minute(data.facultySignedAt)}</small>
      <button className={css.document} aria-pressed={compare} disabled={busy}
        onClick={() => { setCompare(true); setVisited(true); setError(undefined); }}>
        <Icon name="grid" size={18}/>Đối chiếu điểm
      </button>
    </>}
  </div>;
  const downloadButton = file?.allowedActions.includes('downloadPdf') &&
    <button className={css.link} disabled={busy} onClick={download}>Tải PDF</button>;
  const content = <>
    {error && <NoticeBanner tone="warn">{error.message}</NoticeBanner>}
    {visited && <div hidden={!compare} className={css.scores}>{workspace?.scores}</div>}
    {!compare && (file?.allowedActions.includes('viewAttachment') ?
      <div className={workspace ? css.viewer : css.preview}>
        <DossierPdf key={file.fileId} client={client} fileId={file.fileId} title={labels[type]} fileName={file.fileName}
          showDownload={false}
          reading={{view:(workspace?.views ?? localViews)[type],
            change:view => workspace ? workspace.changeView(type,view) : setViews(old=>({...old,[type]:view})),
            tools:downloadButton, initialScroll:saved?.fileId === file.fileId ? saved.top : positions.current[type],
            onScroll:top => {
              positions.current[type] = top;
              if (workspace) workspace.position.current = {fileId:file.fileId,top};
            }}}
          expectedSha256={file.sha256}/>
      </div> : <div className={css.empty}>Không có tài liệu được phép xem.{downloadButton}</div>)}
  </>;
  return children ? children(controls,content) : <>{controls}{content}</>;
}

type Workspace = {
  readOnly: boolean;
  progress?: Progress;
  position: {current:{fileId:string;top:number}};
  semester: string;
  views: Record<DocumentType,PdfReadingView>;
  changeView: (type: DocumentType, view: PdfReadingView) => void;
  notice: string;
  queue: Queue; faculty?: string; next?: number; direct: boolean;
  move: (index: number) => void; scores: ReactNode;
  confirmed: (result: ReviewConfirmation, code: string) => void;
  sync: (detail: ReviewDetail) => void;
};

export function ReviewDialog({ client, roundId, classRoundId, onClose, workspace }: Props & { workspace?: Workspace }) {
  const back = useRef<HTMLButtonElement>(null);
  const load = useCallback((signal: AbortSignal) => getReviewDetail(client, roundId, classRoundId, signal),
    [client, roundId, classRoundId]);
  const { data, error, loading, retry } = useDrlRead(load);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Error>();
  const pending = useRef<AbortController | null>(null);
  const inline = !!workspace;
  useLayoutEffect(() => { back.current?.focus({preventScroll:true}); }, [data]);
  useEffect(() => {
    if (!inline) return;
    function escape(event: KeyboardEvent) {
      if (event.key === 'Escape' && !event.defaultPrevented && !busy && !document.querySelector('dialog[open]')) onClose();
    }
    document.addEventListener('keydown', escape);
    return () => document.removeEventListener('keydown', escape);
  }, [inline, busy, onClose]);
  const sync = workspace?.sync;
  useEffect(() => { if (data?.confirmedAt) sync?.(data); }, [data, sync]);
  useEffect(() => () => pending.current?.abort(), []);
  const allowed = workspace && !workspace.readOnly && data?.allowedActions.includes('review');
  async function submit() {
    if (pending.current || !workspace || !data || !allowed) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setFailure(undefined);
    try {
      const result = await confirmReview(client, roundId, classRoundId, request.signal);
      if (!request.signal.aborted) workspace.confirmed(result, data.classCode);
    } catch (cause) {
      if (!request.signal.aborted) {
        setFailure(normalizeNetworkError(cause));
        retry();
      }
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }

  const title = data ? 'Hồ sơ lớp ' + data.classCode : 'Hồ sơ lớp';
  const state = <StatePanel loading={loading} error={error} onRetry={retry}/>;
  if (!workspace) return <ModalDialog title={title} size="lg" onClose={onClose}
    footer={<button className={kit.btn} onClick={onClose}>Đóng</button>}>
    <div className={css.section}>
      {data && <span>{data.className} · Đã xác minh {data.signedCount}/{data.expectedSignedCount} chữ ký
        {data.confirmedAt && ' · CTSV đã xác nhận lúc ' + minute(data.confirmedAt)}</span>}
      {data ? <Documents client={client} data={data}/> : state}
    </div>
  </ModalDialog>;

  const { queue:{ index, ids }, move, next, direct, faculty, notice, semester, progress } = workspace;
  function layout(controls: ReactNode, content: ReactNode) {
    return <section className={css.reader} aria-label={title}>
      <div className={css.sidebar}>
        <button ref={back} className={css.link} disabled={busy} onClick={onClose}>
          <BackArrow />{direct ? 'Quay lại Tiến độ' : 'Danh sách hồ sơ'}
        </button>
        {data && <div className={css.identity}>
          <h2>{classLabel(data)}</h2>
          {faculty && <span>{faculty}</span>}
          <span>{semester}</span>
          {data.confirmedAt ? <span className={css.done}>CTSV đã xác nhận lúc {minute(data.confirmedAt)}</span>
            : <span className={css.pending}>Chờ xác nhận</span>}
        </div>}
        {progress && <details>
          <summary>Quá trình đánh giá</summary>
          <div>SV xác nhận · {progress.selfConfirmedCount}/{progress.studentCount}</div>
          <div>LT đã chấm · {progress.classScoredCount}/{progress.studentCount}</div>
          <div>Lớp chốt điểm · {progress.locked ? 'Hoàn tất' : '—'}</div>
          <div>Chữ ký · {progress.signedCount}/5</div>
          {progress.advisorConfirmedAt && <div>GVCN xác nhận · {minute(progress.advisorConfirmedAt)}</div>}
          {progress.submittedAt && <div>Chuyển Khoa · {minute(progress.submittedAt)}</div>}
        </details>}
        {controls}
        {notice && <div role="status" className={css.notice}>{notice}</div>}
        {failure && !data?.confirmedAt && <NoticeBanner tone="warn">{failure.message}</NoticeBanner>}
        <div className={css.footer}>
          {!workspace?.readOnly && data && !data.confirmedAt && !allowed && <div className={css.actions}>
            Hồ sơ hiện chưa thể xác nhận. <button className={css.link} onClick={retry}>Kiểm tra lại</button>
          </div>}
          {ids.length > 1 && <div className={css.pager}>
            <button className={kit.btn} aria-label="Lớp trước" title="Hồ sơ trước" disabled={busy || !index}
              onClick={() => move(index-1)}><Icon name="chevron-left" size={16}/></button>
            {index + 1} / {ids.length}
            <button className={kit.btn} aria-label="Lớp tiếp theo" title="Hồ sơ tiếp theo, giữ nguyên trạng thái lớp này"
              disabled={busy || index === ids.length-1} onClick={() => move(index+1)}><Icon name="chevron" size={16}/></button>
          </div>}
          {allowed && <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy} onClick={submit}>
            {busy ? 'Đang xác nhận…' : next !== undefined ? 'Xác nhận và tiếp tục' : 'Xác nhận hồ sơ'}
          </button>}
        </div>
      </div>
      <div className={css.content}>{content}</div>
    </section>;
  }
  return data ? <Documents client={client} data={data} workspace={workspace}>{layout}</Documents> : layout(null,state);
}
