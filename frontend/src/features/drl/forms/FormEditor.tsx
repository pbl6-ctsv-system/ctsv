import { BackArrow } from '../shared/BackArrow';
import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { EditorialTabs, ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import { saveForm, type FormDetail, type FormPayload, type FormReceipt } from '../api/forms';
import { extractFieldErrors, formatScore, requestErrorMessage } from '../shared/format';
import { FormPreview } from './FormPreview';
import { formChanges } from './formChanges';
import workspace from '../rounds/RoundsPage.module.css';
import { FormFields } from './FormFields';
import { deriveForm, formCounts, newForm, newFormCode, prepareForm, type FormDraft } from './formModel';
import styles from './FormEditor.module.css';

interface Props {
  client: AuthClient;
  base: FormDetail | null;
  onCancel: () => void;
  onSaved: (receipt: FormReceipt) => void;
}

interface Command {
  key: string;
  body: FormPayload;
}

type Errors = Record<string, string>;
const secondary = `${kit.btn} ${kit.btnSecondary}`;
const primary = `${kit.btn} ${kit.btnPrimary}`;

const visibleField = /^(title|maxScore|generalInstructions|groups|groups\[\d+\]\.(name|maxScore|criteria)|groups\[\d+\]\.criteria\[\d+\]\.(content|maxScore)|ratingThresholds|ratingThresholds\[\d+\]\.(minScore|label))$/;

function rejected(error: ApiError) {
  const allFields: Errors = error.code === 'VALIDATION_ERROR' || error.code === 'DRL_GUIDANCE_PARENT_INVALID'
    ? extractFieldErrors(error) : {};
  const fields: Errors = {};
  const unmapped: string[] = [];
  for (const [path, detail] of Object.entries(allFields)) {
    if (visibleField.test(path)) {
      fields[path] = detail;
    } else {
      unmapped.push(detail);
    }
  }
  let message = errorMessage(error);
  if (error.code === 'DRL_FORM_CODE_EXISTS') {
    message = 'Mã biểu mẫu bị trùng. Hệ thống đã cấp mã khác và giữ nguyên nội dung. Vui lòng xác nhận lại.';
  } else if (error.code === 'DRL_FORM_IMMUTABLE') {
    message = 'Biểu mẫu đã niêm phong. Hãy mở lại phiên bản nguồn để tạo phiên bản mới.';
  } else if (error.code === 'DRL_GUIDANCE_PARENT_INVALID') {
    message = unmapped[0] ?? 'Dòng hướng dẫn phải liên kết với tiêu chí chấm cùng nhóm.';
  } else if (error.code === 'VALIDATION_ERROR') {
    const requestMsg = requestErrorMessage(error);
    if (requestMsg) {
      message = requestMsg;
    } else if (Object.keys(fields).length === 0 && unmapped[0]) {
      message = unmapped[0];
    }
  }
  return { fields, message };
}

function reveal(target: HTMLElement) {
  for (let group = target.closest('details'); group; group = group.parentElement?.closest('details') ?? null) {
    group.open = true;
  }
  target.focus({ preventScroll: true });
  target.scrollIntoView({ block: 'center' });
}

const tabs = [
  { id: 'general', label: 'Thông tin chung' }, { id: 'groups', label: 'Nhóm tiêu chí' }, { id: 'preview', label: 'Xem trước' },
] as const;
type Tab = typeof tabs[number]['id'];

function fieldName(path: string) {
  const indexes = [...path.matchAll(/\[(\d+)\]/g)].map(m => Number(m[1]) + 1);
  if (path.startsWith('groups')) return indexes.length ? 'Nhóm ' + indexes[0] + (indexes[1] ? ' · Dòng ' + indexes[1] : '') : 'Nhóm tiêu chí';
  if (path.startsWith('ratingThresholds')) return 'Ngưỡng xếp loại ' + (indexes[0] ?? '');
  return path === 'title' ? 'Tên biểu mẫu' : path === 'maxScore' ? 'Điểm tối đa' : 'Hướng dẫn chung';
}

export function FormEditor({ client, base, onCancel, onSaved }: Props) {
  const [draft, setDraft] = useState(() => base ? deriveForm(base) : newForm());
  const [original] = useState(draft);
  const uid = useId();
  const [tab, setTab] = useState<Tab>('general');
  const [preview, setPreview] = useState<FormPayload>();
  const scroll = useRef<HTMLDivElement>(null);
  const offsets = useRef({ general: 0, groups: 0, preview: 0 });
  const previous = useRef<Tab>('general');
  const [dirty, setDirty] = useState(false);
  const [checking, setChecking] = useState(false);
  const [issues, setIssues] = useState<{ fields: Errors; message: string }>();
  const [focusTick, setFocusTick] = useState(0);
  const [confirm, setConfirm] = useState<FormPayload>();
  const [uncertain, setUncertain] = useState<Command>();
  const [busy, setBusy] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const [receipt, setReceipt] = useState<FormReceipt>();
  const form = useRef<HTMLFormElement>(null);
  const notice = useRef<HTMLDivElement>(null);
  const focusAfterAdd = useRef('');
  const sending = useRef(false);
  const discard = useDirtyGuard(!receipt && !blocked && (dirty || busy || !!uncertain));

  useLayoutEffect(() => {
    const first = form.current?.querySelector<HTMLInputElement>('input:not(:disabled)');
    first?.focus({ preventScroll: true });
    first?.setSelectionRange(0, 0);
  }, []);

  // Navigation is safe only once the dirty guard has been released after a 201.
  useEffect(() => {
    if (receipt) {
      onSaved(receipt);
    }
  }, [receipt, onSaved]);

  useLayoutEffect(() => {
    if (scroll.current) scroll.current.scrollTop = offsets.current[tab];
  }, [tab]);

  useLayoutEffect(() => {
    if (!focusTick && !uncertain) return;
    if (notice.current) reveal(notice.current);
  }, [focusTick, uncertain]);

  function go(next: Tab) {
    if (next === tab) return;
    offsets.current[tab] = scroll.current?.scrollTop ?? 0;
    if (tab !== 'preview') previous.current = tab;
    setTab(next);
  }

  function jump(path: string) {
    focusAfterAdd.current = path;
    go(path.startsWith('groups') ? 'groups' : 'general');
    setFocusTick(n => n + 1);
  }

  useLayoutEffect(() => {
    if (focusAfterAdd.current) {
      const target = document.getElementById('drl-' + focusAfterAdd.current);
      if (target instanceof HTMLElement) {
        reveal(target);
      }
      focusAfterAdd.current = '';
    }
  }, [draft, tab, focusTick]);

  function change(mutate: (next: FormDraft) => void, focus = '', fieldPath?: string) {
    const next = structuredClone(draft);
    mutate(next);
    focusAfterAdd.current = focus;
    setDraft(next);
    setPreview(undefined);
    offsets.current.preview = 0;
    setDirty(true);
    setIssues(previous => {
      if (!previous) return undefined;
      if (!fieldPath) return undefined;
      if (!(fieldPath in previous.fields)) return previous;
      const remaining = { ...previous.fields };
      delete remaining[fieldPath];
      return Object.keys(remaining).length ? { ...previous, fields: remaining } : undefined;
    });
  }

  function check(event?: FormEvent) {
    event?.preventDefault();
    if (busy || blocked || uncertain || receipt || confirm || tab === 'preview') return;
    const { body, errors } = prepareForm(draft, !!base);
    setIssues(undefined);
    setChecking(!body);
    if (!body) {
      jump(Object.keys(errors)[0]);
      return;
    }
    setPreview(body);
    go('preview');
  }

  async function submit(command: Command) {
    if (sending.current) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setUncertain(undefined);
    try {
      const saved = await saveForm(client, base?.formVersionId ?? null, command.key, command.body);
      setReceipt(saved);
    } catch (error) {
      // A truncated 409 may still mean the original request is in progress.
      if (!(error instanceof ApiError) || error.status >= 500 || error.status === 408
        || error.code === 'IDEMPOTENCY_IN_PROGRESS' || (error.status === 409 && error.code === 'REQUEST_FAILED')) {
        setUncertain(command);
      } else {
        setBlocked([401, 403, 404].includes(error.status) || error.code === 'IDEMPOTENCY_KEY_REUSED');
        if (!base && error.code === 'DRL_FORM_CODE_EXISTS') {
          setDraft({ ...draft, formCode: newFormCode() });
        }
        const result = rejected(error);
        setIssues(result);
        const path = Object.keys(result.fields)[0];
        if (path) jump(path);
        else {
          go('general');
          setFocusTick(tick => tick + 1);
        }
      }
    } finally {
      sending.current = false;
      setConfirm(undefined);
      setBusy(false);
    }
  }

  const locked = busy || !!receipt || !!uncertain || blocked;
  const changes = base && tab === 'preview' ? formChanges(original, draft) : [];
  const clientErrors = checking ? prepareForm(draft, !!base).errors : {};
  const errors = { ...clientErrors, ...(issues?.fields ?? {}) };
  const bannerMessage = issues?.message ?? (Object.keys(clientErrors).length > 0 ? 'Kiểm tra các trường được đánh dấu.' : undefined);
  return (
    <div className={styles.workspace}>
      <form className={styles.editor} ref={form} noValidate autoComplete="off" onSubmit={check}
        onKeyDown={event => {
          if (!event.nativeEvent.isComposing && event.key === 'Enter' && event.target instanceof HTMLInputElement) {
            event.preventDefault();
            check();
          } else if (event.key === 'Enter' && (event.ctrlKey || event.metaKey) && event.target instanceof HTMLTextAreaElement) {
            event.preventDefault();
            form.current?.requestSubmit();
          }
        }}>
        <header className={styles.header}>
          <div>
            <h1>{base ? 'Tạo phiên bản mới' : 'Tạo biểu mẫu tiêu chí'}</h1>
            <p>{base ? `Kế thừa ${base.formCode} phiên bản ${base.formVersion}. Bản gốc được giữ nguyên.`
              : 'Phiên bản đầu tiên sẽ được niêm phong sau khi xác nhận.'}</p>
          </div>
        </header>
        <div className={workspace.tabs + ' ' + styles.tabs} inert={locked}>
          <EditorialTabs baseId={uid} ariaLabel="Soạn biểu mẫu" tabs={tabs} activeTab={tab}
            onSelect={next => next === 'preview' ? check() : go(next)} />
        </div>
        <div className={styles.scroll} ref={scroll}>
          <div className={styles.content}>
            {(bannerMessage || uncertain) && (
              <div ref={notice} tabIndex={-1}>
                {uncertain ? (
                  <NoticeBanner tone="warn" title="Chưa xác định được kết quả tạo biểu mẫu"
                    action={<button type="button" className={primary}
                      onClick={() => void submit(uncertain)}>Xác nhận lại</button>}>
                    Hệ thống đã giữ nguyên nội dung. Xác nhận lại để kiểm tra cùng một yêu cầu.
                  </NoticeBanner>
                ) : <NoticeBanner tone="err">{bannerMessage}
                  {Object.keys(errors).length > 0 && <ul className={styles.errors}>{Object.entries(errors).map(([path, text]) =>
                    <li key={path}><button type="button" onClick={() => jump(path)}>{fieldName(path)} · {text}</button></li>)}</ul>}
                </NoticeBanner>}
              </div>
            )}
            <fieldset className={styles.fields} disabled={locked} hidden={tab === 'preview'}>
              <legend className={kit.srOnly}>Nội dung biểu mẫu</legend>
              <FormFields draft={draft} errors={errors} update={change} groups={tab === 'groups'} derived={!!base} uid={uid} />
            </fieldset>
            {tab === 'preview' && preview && <div role="tabpanel" id={uid + '-panel-preview'} aria-labelledby={uid + '-tab-preview'}>
              <FormPreview model={preview}>
                {base && (changes.length ? <details className={styles.changes}>
                  <summary>Thay đổi so với phiên bản {base.formVersion} ({changes.length})</summary>
                  <ul>{changes.map((c, i) => <li key={i}><strong>{c.kind}</strong> · {c.location}
                    {c.kind === 'Sửa' && <div>{c.before || 'Trống'} → {c.after || 'Trống'}</div>}
                  </li>)}</ul>
                </details> : <p>Chưa có thay đổi so với phiên bản nguồn.</p>)}
              </FormPreview>
            </div>}
          </div>
        </div>
        <footer className={styles.actions}>
          {!locked && tab !== 'general' && <button type="button" className={styles.back}
            onClick={() => go(tab === 'groups' ? 'general' : previous.current)}>
            <BackArrow />{tab === 'groups' ? 'Quay lại' : 'Tiếp tục chỉnh sửa'}
          </button>}
          {busy && <span role="status">Đang tạo biểu mẫu…</span>}
          <button type="button" disabled={busy} className={secondary} onClick={() => { if (discard()) onCancel(); }}>Hủy</button>
          {!locked && (tab === 'general' ? <button type="button" className={primary} onClick={() => go('groups')}>Tiếp tục</button> :
            tab === 'groups' ? <button type="button" className={primary} onClick={() => check()}>Kiểm tra và xem trước</button> :
              <button type="button" className={primary} onClick={() => setConfirm(preview)}>Xác nhận tạo</button>)}
        </footer>
      </form>
      {confirm && (
        <ModalDialog title={base ? 'Tạo phiên bản mới?' : 'Tạo biểu mẫu?'} busy={busy}
          onClose={() => setConfirm(undefined)}
          footer={(
            <>
              <button type="button" disabled={busy} className={secondary} onClick={() => setConfirm(undefined)}>
                Tiếp tục nhập
              </button>
              <button type="button" disabled={busy} className={primary}
                onClick={() => void submit({ key: crypto.randomUUID(), body: confirm })}>
                {busy ? 'Đang tạo…' : base ? 'Tạo phiên bản' : 'Tạo biểu mẫu'}
              </button>
            </>
          )}>
          <div className={styles.confirm}>
            <strong>{confirm.title}</strong>
            <p>{base ? `Kế thừa ${base.formCode} phiên bản ${base.formVersion}` : 'Phiên bản 1'}</p>
            <p>{formCounts(confirm)} · {confirm.ratingThresholds.length} ngưỡng · Tối đa {formatScore(confirm.maxScore)} điểm</p>
            <p>{base ? 'Phiên bản nguồn và các đợt đã sử dụng sẽ được giữ nguyên.' : 'Sau khi niêm phong, bạn chỉ có thể điều chỉnh bằng cách tạo phiên bản mới.'}</p>
          </div>
        </ModalDialog>
      )}
    </div>
  );
}
