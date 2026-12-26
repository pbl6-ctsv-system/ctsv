import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { adjustmentHistory, currentScore, lookupScores, downloadProposal, saveAdjustment, uploadProposal,
  type HistoryEntry, type ScoreRow } from '../api/adjustments';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import { formatTenths, parseScore } from '../scoring/scoreModel';
import { formatVnDateTime } from '../shared/roundTime';
import { BallotDialog } from '../results/BallotDialog';
import { ReviewDialog } from './ReviewDialog';
import type { ReloadRound } from './AdjustmentTab';
import { AdjustmentHistory } from './AdjustmentHistory';
import { displayScore, difference } from './adjustmentView';
import css from './AdjustmentTab.module.css';

export type Proposal = { classRoundId: string; id: string; name: string };
type Mode = 'adjust' | 'history' | 'correct';
type Props = {
  client: AuthClient; roundId: string; row: ScoreRow; initial: Mode;
  className: string; faculty?: string; maximum?: string; lastFile?: Proposal;
  onClose: () => void; onLost: () => void; reloadRound: ReloadRound;
  onSaved: (entry: HistoryEntry, proposal: Proposal) => void;
};
export function AdjustmentDialog({client, roundId, row, initial, className, faculty, maximum, lastFile,
  onClose, onLost, reloadRound, onSaved}: Props) {
  const {classRoundId, ballotId} = row;
  const target = {roundId,classRoundId,ballotId};
  const [mode,setMode] = useState(initial);
  const [overlay,setOverlay] = useState<'ballot'|'pdf'|'discard'|'history'>();
  const [revision,refresh] = useState(0);
  const [page,setPage] = useState(0);
  const [total,setTotal] = useState<string>();
  const [blurred,setBlurred] = useState(false);
  const [reason,setReason] = useState('');
  const [file,setFile] = useState<File>();
  const [existing,setExisting] = useState<Proposal>();
  const [error,setError] = useState<Error>();
  const [busy,setBusy] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const pending = useRef<AbortController | null>(null);
  const upload = useRef<{file:File;key:string;id?:string} | null>(null);
  const command = useRef<{intent:string;key:string} | null>(null);
  const load = useCallback(async (signal:AbortSignal) => {
    const detail = await currentScore(client,{roundId,classRoundId,ballotId},signal);
    if (detail.studentId !== row.studentId) throw new Error('Sinh viên đã thay đổi. Hãy tải lại danh sách.');
    // The review workspace does not carry the pinned maximum. Only adjusters may read it.
    const limit = maximum ?? (detail.allowedActions.includes('adjust')
      ? (await lookupScores(client,roundId,{page:0,size:1,classRoundId},signal)).meta.maxScore : undefined);
    return { ...detail, limit };
  },[client,roundId,classRoundId,ballotId,row.studentId,maximum]);
  const detail = useDrlRead(load,true,revision);
  const current = detail.data;
  const read = useCallback((signal:AbortSignal) =>
    adjustmentHistory(client,{roundId,classRoundId,ballotId},page,signal),[client,roundId,classRoundId,ballotId,page]);
  const history = useDrlRead(read,!!current,revision);
  useEffect(()=>()=>pending.current?.abort(),[]);
  useEffect(()=>{
    const denied = detail.error ?? history.error;
    if (denied instanceof ApiError && [403,404].includes(denied.status)) onLost();
  },[detail.error,history.error,onLost]);
  const [latest,setLatest] = useState<HistoryEntry>();
  useEffect(()=>{
    if (!page) setLatest(history.data?.items[0]);
  },[history.data,page]);
  const actions = current?.allowedActions ?? [];
  const correction = mode === 'correct';
  const writing = mode !== 'history' && actions.includes(correction ? 'correctAdjustment' : 'adjust');
  const before = current?.finalScore ?? row.finalScore;
  const raw = total ?? displayScore(before);
  const parsed = parseScore(raw,current?.limit ?? before);
  const normalized = formatTenths(parsed.tenths);
  const same = !parsed.error && normalized === displayScore(before);
  const unchanged = correction && latest && existing?.id === latest.supportingFileId && reason.trim() === latest.reason;
  const dirty = correction ? !unchanged : total !== undefined || !!reason || !!existing || !!file;
  const canSave = !!history.data && !!reason.trim() && !!(existing || file)
    && (correction ? !!latest && !unchanged : !parsed.error && !same);
  const body = useRef<HTMLDivElement>(null);
  useEffect(()=>{
    if (!current) return;
    body.current?.parentElement?.scrollTo(0,0);
    if (mode === 'adjust') input.current?.select();
  },[mode,current]);
  function close() {
    if (current && !current.published && (current.finalScore !== row.finalScore || revision)) onLost();
    else onClose();
    if (current?.published && !row.published) void reloadRound();
  }
  function exit() {
    if (dirty && !current?.published && mode !== 'history') setOverlay('discard');
    else close();
  }
  function reuse(item:HistoryEntry) {
    setExisting({id:item.supportingFileId,classRoundId,name:'Tờ trình lần ' + item.adjustmentNumber + ' · ' + formatVnDateTime(item.adjustedAt)});
    setFile(undefined);
    setError(undefined);
  }
  function correct() {
    if (!latest) return;
    const fromForm = mode === 'adjust';
    setMode('correct');
    if (!fromForm || !reason.trim()) setReason(latest.reason);
    if (!fromForm || (!existing && !file)) reuse(latest);
    setPage(0);
  }
  async function run(action:(signal:AbortSignal)=>Promise<void>) {
    if (pending.current) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setError(undefined);
    try {
      await action(request.signal);
    } catch (cause) {
      if (request.signal.aborted) return;
      if (cause instanceof ApiError && [403,404].includes(cause.status)) onLost();
      else if (cause instanceof ApiError && cause.code === 'DRL_ADJUSTMENT_STATE_CONFLICT') {
        setError(new Error('Điểm hoặc trạng thái đợt đã thay đổi. Hãy kiểm tra lại trước khi tiếp tục.'));
        setPage(0);
        refresh(n=>n+1);
      } else setError(normalizeNetworkError(cause));
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }
  async function save(signal:AbortSignal) {
    if (!writing || !canSave) return;
    let proposal = existing;
    if (!proposal && file && actions.includes('uploadDocument')) {
      if (upload.current?.file !== file) upload.current = {file,key:crypto.randomUUID()};
      const item = upload.current;
      item.id ??= await uploadProposal(client,target,file,item.key,signal);
      proposal = {id:item.id,classRoundId,name:file.name};
    }
    if (!proposal || signal.aborted) return;
    const payload = {officeTotal:correction ? before : raw.replace(',','.'),reason:reason.trim(),supportingFileId:proposal.id};
    const intent = JSON.stringify([correction,payload]);
    if (command.current?.intent !== intent) command.current = {intent,key:crypto.randomUUID()};
    const entry = await saveAdjustment(client,target,correction,payload,command.current.key,signal);
    if (!signal.aborted) onSaved(entry,proposal);
  }

  const download = (item:HistoryEntry) => item.allowedActions.includes('downloadPdf') &&
    <button type="button" className={css.link} disabled={busy}
      onClick={()=>void run(signal=>downloadProposal(client,target,item.supportingFileId,signal))}>Tải tờ trình</button>;
  const selectedName = file ? file.name + ' · ' + (file.size < 10000 ? file.size + ' byte'
    : (file.size / 1000000).toLocaleString('vi-VN',{maximumFractionDigits:2}) + ' MB') : existing?.name;
  const timeline = history.data && <AdjustmentHistory history={history.data} busy={busy} setPage={setPage}
    download={download} reuse={writing ? item => { reuse(item); setOverlay(undefined); } : undefined}/>;
  return <ModalDialog title={row.studentName + ' · ' + row.studentCode} placement="end" busy={busy} onClose={exit}
    footer={<>
      {writing && <strong className={css.delta}>{correction ? 'Giữ nguyên ' + displayScore(before) :
        !parsed.error && !same ? displayScore(before) + ' → ' + normalized : ''}</strong>}
      <button className={kit.btn} disabled={busy} onClick={exit}>{writing?'Hủy':'Đóng'}</button>
      {writing ? <button className={kit.btn+' '+kit.btnPrimary} disabled={busy || !canSave}
        onClick={()=>void run(save)}>{correction?'Lưu đính chính':'Lưu điều chỉnh'}</button> :
        <>
          {actions.includes('correctAdjustment') && <button className={kit.btn} disabled={busy || !latest || !history.data} onClick={correct}>Đính chính</button>}
          {actions.includes('adjust') && <button className={kit.btn+' '+kit.btnPrimary} disabled={busy}
            onClick={()=>{setMode('adjust');setPage(0);}}>Điều chỉnh điểm</button>}
        </>}
    </>}>
    {!current ? <StatePanel loading={detail.loading} error={detail.error} onRetry={detail.retry}/> :
      <div className={css.panel} ref={body}>
        <div>{className}{faculty && ' · ' + faculty}</div>
        <div className={css.points}>
          <div>Lớp chốt<strong>{displayScore(current.lockedClassTotal)} · {current.classRating}</strong></div>
          <div>{current.published ? 'Điểm công bố' : current.officeTotal === null ? 'Điểm hiện tại' : 'CTSV điều chỉnh'}
            <strong>{displayScore(before)} · {current.finalRating}</strong></div>
        </div>
        <div className={css.row}>
          <button className={css.link} disabled={busy} onClick={()=>setOverlay('ballot')}>Xem phiếu</button>
          <button className={css.link} disabled={busy} onClick={()=>setOverlay('pdf')}>Hồ sơ đã ký</button>
          {writing && <button className={css.link} disabled={busy}
            onClick={()=>{setPage(0);setOverlay('history');}}>Lịch sử</button>}
        </div>
        {error && <NoticeBanner tone="err">{error.message}</NoticeBanner>}
        {!history.data && <StatePanel loading={history.loading} error={history.error} onRetry={history.retry}/>}
        {writing ? <fieldset disabled={busy} className={css.fields}>
          <legend>{correction ? 'Đính chính' : 'Điều chỉnh điểm'}</legend>
          {correction ? <strong>Giữ nguyên tổng điểm {displayScore(before)}</strong> : <>
            <label className={css.field}>Tổng điểm mới *
              <input ref={input} aria-label="Tổng điểm mới" required inputMode="decimal"
                value={blurred && !parsed.error ? normalized : raw}
                onChange={e=>setTotal(e.target.value)} onFocus={()=>setBlurred(false)} onBlur={()=>setBlurred(true)}
                aria-invalid={!!parsed.error}/>
            </label>
            {parsed.error ? <span role="alert" className={css.invalid}>{parsed.error}</span> :
              same ? <span>Điểm bằng điểm hiện tại. {latest && actions.includes('correctAdjustment') &&
                <button className={css.link} onClick={correct}>Chuyển sang đính chính</button>}</span> :
              <strong>{displayScore(before)} → {normalized}　{difference(before,normalized.replace(',','.'))}</strong>}
          </>}
          <label className={css.field}>Lý do *
            <textarea aria-label="Lý do" required rows={3} maxLength={2000} value={reason} onChange={e=>setReason(e.target.value)}/>
          </label>
          {reason.length >= 1800 && <small>{reason.length}/2.000</small>}
          <div className={css.field}>
            <strong>Tờ trình PDF *</strong>
            {selectedName && <div className={css.row}>{selectedName}
              <button className={css.link} onClick={()=>{setFile(undefined);setExisting(undefined);}}>Bỏ tệp</button>
              {latest && existing?.id === latest.supportingFileId && download(latest)}
            </div>}
            {actions.includes('uploadDocument') && <div className={css.row}>
              <label className={css.pick}>{selectedName?'Thay tệp':'Chọn tệp PDF'}
                <input type="file" accept="application/pdf" onChange={e=>{
                  const chosen = e.target.files?.[0];
                  e.target.value = '';
                  if (!chosen) return;
                  if (!chosen.size || chosen.size > 10000000 || chosen.type !== 'application/pdf') {
                    setError(new Error('Chọn một tệp PDF không quá 10 MB.')); return;
                  }
                  setError(undefined);setFile(chosen);setExisting(undefined);
                }}/>
              </label>
              <small>Tối đa 10 MB</small>
            </div>}
            {lastFile?.classRoundId === classRoundId && lastFile.id !== existing?.id &&
              <button className={css.link} onClick={()=>{setExisting(lastFile);setFile(undefined);setError(undefined);}}>
                Dùng tờ trình vừa lưu của lớp {className}</button>}
            {latest && latest.supportingFileId !== existing?.id && latest.supportingFileId !== lastFile?.id &&
              <button className={css.link} onClick={()=>reuse(latest)}>Dùng lại tờ trình gần nhất</button>}
          </div>
          {unchanged && <span>Đổi lý do hoặc tờ trình để lưu đính chính.</span>}
        </fieldset> : <><strong>Lịch sử điều chỉnh · {history.data?.page.totalElements ?? '…'} lần</strong>{timeline}</>}
      </div>}
    {overlay === 'history' && <ModalDialog title="Lịch sử điều chỉnh" busy={busy} onClose={()=>setOverlay(undefined)}>
      {error && <NoticeBanner tone="err">{error.message}</NoticeBanner>}
      {timeline ?? <StatePanel loading={history.loading} error={history.error} onRetry={history.retry}/>}
    </ModalDialog>}
    {overlay === 'discard' && <ModalDialog title="Bỏ thay đổi chưa lưu?" onClose={()=>setOverlay(undefined)}
      footer={<><button className={kit.btn} onClick={()=>setOverlay(undefined)}>Tiếp tục nhập</button>
        <button className={kit.btn} onClick={close}>Bỏ thay đổi</button></>}>Nội dung đang nhập sẽ bị mất.</ModalDialog>}
    {overlay === 'ballot' && <BallotDialog client={client} round={roundId} root={classRoundId} id={ballotId}
      close={()=>setOverlay(undefined)} onLost={onLost}/>}
    {overlay === 'pdf' && <ReviewDialog client={client} roundId={roundId} classRoundId={classRoundId}
      onClose={()=>setOverlay(undefined)}/>}
  </ModalDialog>;
}
