import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';
import { kitStyles as k, ModalDialog, NoticeBanner, StatePanel } from '../../../shared/ui/kit';
import { ReasonField } from '../authz/AuthzAdminComponents';
import { validateReason } from '../authz/authzAdminModel';
import { createBatch, preview, reconcile, sourceError } from './userAdminApi';
import {
  chunks,
  countResults,
  createBatchRecoveryStore,
  pendingPairs,
  groups,
  groupKeys,
  formatCount,
  reasonText,
  type ProfileTab,
  type Selection,
  type Preview,
  type Mode,
  type Outcome,
} from './userAdminModel';
import s from './UserAdmin.module.css';
import styles from './UserBatchDialog.module.css';

const secondary = k.btn + ' ' + k.btnSecondary;
interface Progress {
  tab: ProfileTab;
  total: number;
  excluded: Preview['excluded'];
  rows: Outcome[];
  interrupted: boolean;
}
// In-memory recovery only. Keep no credentials, names, contact details or profile versions.
const interrupted = createBatchRecoveryStore<Progress>();
export function pendingBatch(actor: string, sessionGeneration: number) {
  return interrupted.get(actor, sessionGeneration);
}

export function UserBatchDialog({
  client,
  actorId,
  tab,
  selection,
  previous,
  onClose,
  onWritten,
  passwordError,
}: {
  client: AuthClient;
  actorId: string;
  tab: ProfileTab;
  selection?: Selection;
  previous?: Progress;
  onClose: () => void;
  onWritten: () => void;
  passwordError: (value: string) => string;
}) {
  const id = useId();
  const [mode, setMode] = useState<Mode>('PROFILE_CODE');
  const [summary, setSummary] = useState<Preview>();
  const [progress, setProgress] = useState(previous);
  const [tick, retry] = useState(0);
  const [issue, setIssue] = useState<unknown>();
  const [reason, setReason] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({ password: '', reason: '' });
  const [busy, setBusy] = useState(false);
  const mayDiscard = useDirtyGuard(!progress && !busy && (!!reason || !!password || mode !== 'PROFILE_CODE'));
  function closePreview() {
    if (!busy && mayDiscard()) onClose();
  }
  const lock = useRef(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  useEffect(() => {
    if (!selection || previous) {
      return;
    }
    const abort = new AbortController();
    setIssue(undefined);
    setSummary(undefined);
    // StrictMode can tear down the first effect before the request leaves the browser.
    Promise.resolve()
      .then(() => {
        abort.signal.throwIfAborted();
        return preview(client, tab, selection, mode, abort.signal);
      })
      .then((data) => {
        if (!abort.signal.aborted) {
          setSummary(data);
        }
      })
      .catch((err) => {
        if (!abort.signal.aborted) {
          setIssue(err);
        }
      });
    return () => abort.abort();
  }, [client, selection, previous, tab, mode, tick]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (lock.current || progress || !summary?.eligible.length) {
      return;
    }
    const validation = { reason: validateReason(reason), password: mode === 'SHARED' ? passwordError(password) : '' };
    setErrors(validation);
    if (validation.reason || validation.password) {
      const form = event.currentTarget;
      requestAnimationFrame(() => form.querySelector<HTMLElement>('[aria-invalid=true]')?.focus());
      return;
    }
    const sessionGen = client.sessionGeneration();
    lock.current = true;
    setBusy(true);
    setIssue(undefined);
    setPassword('');
    const state = { tab, total: summary.total, excluded: summary.excluded };
    const rows: Outcome[] = [];
    setProgress({ ...state, rows: [], interrupted: false });
    try {
      for (const group of chunks(summary.eligible)) {
        if (!mounted.current || client.sessionGeneration() !== sessionGen) {
          break;
        }
        const items = group.map((item) => ({ ...item, requestId: crypto.randomUUID() }));
        const uncertain = { ...state, interrupted: true, rows: [...rows, ...pendingPairs(items)] };
        interrupted.save(actorId, sessionGen, uncertain);
        try {
          const result = await createBatch(client, tab, items, mode, reason.trim(), password);
          if (client.sessionGeneration() !== sessionGen) {
            interrupted.clear(actorId, sessionGen);
            break;
          }
          rows.push(
            ...result.map(({ profileId, requestId, outcome, code }) => ({ profileId, requestId, outcome, code })),
          );
          interrupted.clear(actorId, sessionGen);
          if (mounted.current) {
            setProgress({ ...state, rows: [...rows], interrupted: false });
          }
        } catch (error) {
          if (client.sessionGeneration() !== sessionGen) {
            interrupted.clear(actorId, sessionGen);
            break;
          }
          if (mounted.current) {
            setIssue(error);
            setProgress(uncertain);
          }
          break;
        }
      }
    } finally {
      lock.current = false;
      if (mounted.current) {
        setBusy(false);
        if (client.sessionGeneration() === sessionGen) {
          onWritten();
        }
      }
    }
  }
  async function check() {
    if (!progress || lock.current) {
      return;
    }
    const sessionGen = client.sessionGeneration();
    lock.current = true;
    setBusy(true);
    setIssue(undefined);
    try {
      const pending = progress.rows.filter((r) => !r.outcome);
      const known = progress.rows.filter((r) => r.outcome);
      for (const part of chunks(pending)) {
        if (!mounted.current || client.sessionGeneration() !== sessionGen) {
          return;
        }
        const resolved = await reconcile(client, tab, part);
        if (client.sessionGeneration() !== sessionGen) {
          interrupted.clear(actorId, sessionGen);
          return;
        }
        known.push(...resolved);
      }
      const unresolved = known.some((r) => !r.outcome);
      const next = { ...progress, rows: known, interrupted: unresolved };
      if (unresolved) {
        interrupted.save(actorId, sessionGen, next);
      } else {
        interrupted.clear(actorId, sessionGen);
      }
      if (mounted.current) {
        setProgress(next);
        onWritten();
      }
    } catch (error) {
      if (mounted.current && client.sessionGeneration() === sessionGen) {
        setIssue(error);
      }
    } finally {
      lock.current = false;
      if (mounted.current) {
        setBusy(false);
      }
    }
  }

  if (progress) {
    const counts = countResults(progress.excluded.length, progress.rows);
    const remaining = progress.total - progress.excluded.length - progress.rows.length;
    return (
      <ModalDialog
        title="Kết quả tạo tài khoản"
        busy={busy}
        onClose={onClose}
        footer={
          <>
            <button type="button" className={secondary} disabled={busy} onClick={onClose}>
              Về danh sách
            </button>
            {progress.interrupted && progress.rows.some((row) => row.state === 'UNKNOWN') && (
              <button
                type="button"
                disabled={busy}
                className={secondary}
                onClick={() => {
                  interrupted.clear(actorId);
                  onClose();
                }}
              >
                Kết thúc đối chiếu
              </button>
            )}
            {progress.interrupted && (
              <button type="button" disabled={busy} className={k.btn + ' ' + k.btnPrimary} onClick={check}>
                {busy ? 'Đang đối chiếu…' : 'Đối chiếu kết quả'}
              </button>
            )}
          </>
        }
      >
        <div className={s.stack}>
          {progress.interrupted && (
            <NoticeBanner tone="warn" title="Lô đã dừng">
              {issue instanceof ApiError && <p>{errorMessage(sourceError(issue))}</p>}
              Chỉ đối chiếu biên nhận. Kết thúc đối chiếu sẽ bỏ các khóa tra cứu chưa rõ. Hãy xem
              trước lại nếu cần tạo tiếp.
            </NoticeBanner>
          )}
          <div role="status" className={s.stack}>
            <strong>
              Đã xử lý {formatCount(progress.total - remaining - counts.unknown)} / {formatCount(progress.total)} hồ sơ
            </strong>
            <progress
              className={s.progress}
              max={progress.total}
              value={progress.total - remaining - counts.unknown}
              aria-label="Tiến độ xử lý"
            />
            <dl className={s.facts}>
              <dt>Đã tạo</dt>
              <dd>{formatCount(counts.created)}</dd>
              <dt>Bỏ qua</dt>
              <dd>{formatCount(counts.skipped)}</dd>
              <dt>Thất bại</dt>
              <dd>{formatCount(counts.failed)}</dd>
              <dt>Chưa rõ kết quả</dt>
              <dd>{formatCount(counts.unknown)}</dd>
              <dt>Chưa gửi</dt>
              <dd>{formatCount(remaining)}</dd>
            </dl>
          </div>
          {progress.excluded.map((r) => (
            <div key={r.profileId}>
              Hồ sơ #{r.profileId} · Bỏ qua · {r.reason}
            </div>
          ))}
          {progress.rows
            .filter((r) => r.outcome !== 'CREATED')
            .map((r) => (
              <div key={r.profileId}>
                Hồ sơ #{r.profileId} ·{' '}
                {r.outcome === 'FAILED' ? 'Thất bại' : r.outcome === 'SKIPPED' ? 'Bỏ qua' : 'Chưa rõ'}
                {r.code && ' · ' + reasonText(r.code)}
              </div>
            ))}
        </div>
      </ModalDialog>
    );
  }

  return (
    <ModalDialog
      title="Tạo tài khoản hàng loạt"
      busy={busy}
      onClose={closePreview}
      footer={
        <>
          <button type="button" className={secondary} onClick={closePreview}>
            Hủy
          </button>
          <button
            type="submit"
            form={id}
            disabled={!summary?.eligible.length || busy}
            className={k.btn + ' ' + k.btnPrimary}
          >
            Xác nhận tạo {summary ? formatCount(summary.eligible.length) + ' ' : ''}tài khoản
          </button>
        </>
      }
    >
      <form className={s.stack + ' ' + styles.preview} id={id} onSubmit={submit} noValidate>
        <strong>
          {tab === 'student' ? 'Sinh viên' : 'Cán bộ'} ·{' '}
          {selection && 'filters' in selection ? 'Mọi kết quả phù hợp trên tất cả các trang' : 'Các hồ sơ đã chọn'}
        </strong>
        <div className={s.field}>
          <label htmlFor={id + '-mode'}>Mật khẩu ban đầu</label>
          <select
            id={id + '-mode'}
            value={mode}
            onChange={(e) => {
              setSummary(undefined);
              setMode(e.target.value as Mode);
              setPassword('');
              setErrors({ reason: '', password: '' });
            }}
          >
            <option value="PROFILE_CODE">{tab === 'student' ? 'Dùng mã sinh viên' : 'Dùng mã cán bộ'}</option>
            <option value="SHARED">Dùng mật khẩu chung</option>
          </select>
        </div>
        {mode === 'SHARED' && (
          <div className={s.field}>
            <label htmlFor={id + '-password'}>Mật khẩu chung</label>
            <input
              id={id + '-password'}
              type="password"
              autoComplete="new-password"
              name="sharedPassword"
              value={password}
              onChange={(e) => {
                setPassword(e.target.value);
                setErrors((prev) => ({ ...prev, password: '' }));
              }}
              aria-invalid={!!errors.password}
              aria-describedby={id + '-password-error'}
            />
            <span id={id + '-password-error'} role="alert" className={s.problem}>
              {errors.password}
            </span>
          </div>
        )}
        {summary ? (
          <dl className={styles.totals}>
            <div><dt>Tổng hồ sơ</dt><dd>{formatCount(summary.total)}</dd></div>
            {groupKeys.map((key) => (
              <div key={key}>
                <dt>{groups[key]}</dt>
                <dd>{formatCount(summary.counts[key])}</dd>
              </div>
            ))}
          </dl>
        ) : (
          <>
            <StatePanel loading={!issue} error={sourceError(issue)} onRetry={() => retry((n) => n + 1)} />
            {!!issue && (
              <span className={s.problem}>Kiểm tra lại bộ lọc và xem trước lại nếu tập hồ sơ đã thay đổi.</span>
            )}
          </>
        )}
        <ReasonField label="Lý do chung" value={reason} disabled={busy} error={errors.reason}
          placeholder="Nhập lý do cấp tài khoản cho lô này"
          onChange={(value) => {
            setReason(value);
            setErrors((prev) => ({ ...prev, reason: '' }));
          }} />
        <p className={s.hint}>Chỉ tạo tài khoản cho hồ sơ đủ điều kiện. Nhà trường bàn giao mật khẩu ngoài CTSV.</p>
      </form>
    </ModalDialog>
  );
}
