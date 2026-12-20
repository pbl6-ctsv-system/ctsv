import { useEffect, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import { saveForm, type FormDetail, type FormPayload, type FormReceipt } from '../api/forms';
import { extractFieldErrors, formatScore, requestErrorMessage } from '../shared/format';
import { FormFields } from './FormFields';
import { deriveForm, newForm, newFormCode, prepareForm, type FormDraft } from './formModel';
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
  const group = target.closest('details');
  if (group) {
    group.open = true;
  }
  target.focus({ preventScroll: true });
  target.scrollIntoView({ block: 'center' });
}

export function FormEditor({ client, base, onCancel, onSaved }: Props) {
  const [draft, setDraft] = useState(() => base ? deriveForm(base) : newForm());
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

  useEffect(() => {
    if (focusTick > 0 || uncertain) {
      const invalids = form.current?.querySelectorAll<HTMLElement>('[aria-invalid="true"], [data-invalid="true"]');
      if (invalids && invalids.length > 0) {
        for (const node of invalids) {
          const group = node.closest('details');
          if (group) {
            group.open = true;
          }
        }
        reveal(invalids[0]);
      } else if (notice.current) {
        reveal(notice.current);
      }
    }
  }, [focusTick, uncertain]);

  useLayoutEffect(() => {
    if (focusAfterAdd.current) {
      const target = form.current?.elements.namedItem(focusAfterAdd.current);
      if (target instanceof HTMLElement) {
        reveal(target);
      }
      focusAfterAdd.current = '';
    }
  }, [draft]);

  function change(mutate: (next: FormDraft) => void, focus = '', fieldPath?: string) {
    const next = structuredClone(draft);
    mutate(next);
    focusAfterAdd.current = focus;
    setDraft(next);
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

  function check(event: FormEvent) {
    event.preventDefault();
    if (busy || blocked || uncertain || receipt || confirm) {
      return;
    }
    const { body } = prepareForm(draft, !!base);
    if (!body) {
      setChecking(true);
      setIssues(undefined);
      setFocusTick(tick => tick + 1);
      return;
    }
    setChecking(false);
    setIssues(undefined);
    setConfirm(body);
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
        setIssues(rejected(error));
        setFocusTick(tick => tick + 1);
      }
    } finally {
      sending.current = false;
      setConfirm(undefined);
      setBusy(false);
    }
  }

  const locked = busy || !!receipt || !!uncertain || blocked;
  const clientErrors = checking ? prepareForm(draft, !!base).errors : {};
  const errors = { ...clientErrors, ...(issues?.fields ?? {}) };
  const bannerMessage = issues?.message ?? (Object.keys(clientErrors).length > 0 ? 'Kiểm tra các trường được đánh dấu.' : undefined);
  return (
    <div className={styles.workspace}>
      <form className={styles.editor} ref={form} noValidate autoComplete="off" onSubmit={check}
        onKeyDown={event => {
          if (event.key === 'Enter' && (event.ctrlKey || event.metaKey) && event.target instanceof HTMLTextAreaElement) {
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
          <div className={styles.actions}>
            <button type="button" disabled={busy} className={secondary} onClick={() => {
              if (discard()) {
                onCancel();
              }
            }}><Icon name="chevron-left" size={16} />Quay lại</button>
            {!locked && <button type="submit" className={primary}><Icon name="check" size={16} />Kiểm tra và tạo</button>}
            {busy && <span role="status">Đang tạo biểu mẫu…</span>}
          </div>
        </header>
        <div className={styles.scroll}>
          <div className={styles.content}>
            {(bannerMessage || uncertain) && (
              <div ref={notice} tabIndex={-1}>
                {uncertain ? (
                  <NoticeBanner tone="warn" title="Chưa xác định được kết quả tạo biểu mẫu"
                    action={<button type="button" className={primary}
                      onClick={() => void submit(uncertain)}>Xác nhận lại</button>}>
                    Hệ thống đã giữ nguyên nội dung. Xác nhận lại để kiểm tra cùng một yêu cầu.
                  </NoticeBanner>
                ) : <NoticeBanner tone="err">{bannerMessage}</NoticeBanner>}
              </div>
            )}
            <fieldset className={styles.fields} disabled={locked}>
              <legend className={kit.srOnly}>Nội dung biểu mẫu</legend>
              <FormFields draft={draft} errors={errors} update={change} />
            </fieldset>
          </div>
        </div>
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
                {busy ? 'Đang tạo…' : 'Xác nhận tạo'}
              </button>
            </>
          )}>
          <div className={styles.confirm}>
            <strong>{confirm.title}</strong>
            <p>{base ? `Kế thừa ${base.formCode} phiên bản ${base.formVersion}` : 'Phiên bản 1'}</p>
            <p>{confirm.groups.length} nhóm · {confirm.groups.reduce((n, g) => n + g.criteria.length, 0)} dòng
              {' · '}{confirm.ratingThresholds.length} ngưỡng · Tối đa {formatScore(confirm.maxScore)} điểm</p>
            <p>Sau khi niêm phong, bạn chỉ có thể điều chỉnh bằng cách tạo phiên bản mới.</p>
          </div>
        </ModalDialog>
      )}
    </div>
  );
}
