import { collectPages } from '../shared/collectPages';
import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { listForms } from '../api/forms';
import { createRound, listSemesters, type CreateRoundPayload, type CreateRoundReceipt, type RoundDetail } from '../api/rounds';
import { focusFirstErrorField, omitErrorField } from '../shared/formErrors';
import { useDrlRead } from '../shared/useDrlRead';
import { parseRoundWriteError } from './roundErrors';
import { checkSchedule, displaySchedule, normalizeRoundTitle, suggestRoundTitle } from './roundPresentation';
import { clearTimeErrors, ROUND_FIELDS, RoundFields } from './RoundFields';
import form from '../shared/DrlForm.module.css';

interface Props {
  client: AuthClient;
  prefill?: RoundDetail;
  onCancel: () => void;
  onCreated: (receipt: CreateRoundReceipt) => void;
}

interface PendingCommand {
  key: string;
  body: CreateRoundPayload;
}

export function RoundCreatePanel({ client, prefill, onCancel, onCreated }: Props) {
  const uid = useId();
  const ref = useRef<HTMLFormElement>(null);
  const [manualTitle, setTitle] = useState(prefill?.title);
  const [semesterId, setSemester] = useState(prefill?.semesterId ?? '');
  const [chosenVersion, setVersion] = useState(prefill?.formVersionId);
  const [schedule, setSchedule] = useState(() => displaySchedule(prefill?.schedule));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState<string>();
  const [pending, setPending] = useState<PendingCommand>();
  const [created, setCreated] = useState<CreateRoundReceipt>();
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  const dirty = Boolean(manualTitle || semesterId || chosenVersion || Object.values(schedule).some(Boolean));
  useDirtyGuard(!created && (dirty || busy || Boolean(pending)));
  const load = useCallback(async (signal: AbortSignal) => {
    const [semesters, forms] = await Promise.all([
      collectPages(index => listSemesters(client, '', index, 100, signal), { signal }),
      collectPages(index => listForms(client, '', index, signal, 100), { signal }),
    ]);
    return { semesters, forms };
  }, [client]);
  const { data, loading, error, retry } = useDrlRead(load);
  const current = data?.semesters.find(term => term.semesterId === semesterId);
  const title = manualTitle ?? suggestRoundTitle(current?.semesterCode);
  const formVersionId = chosenVersion ?? (data?.forms.length === 1 ? data.forms[0].formVersionId : '');
  const semesterAvailable = data?.semesters.some(term => !term.occupied);
  const canCreate = semesterAvailable && Boolean(data?.forms.length) && !current?.occupied;
  const locked = busy || Boolean(created) || Boolean(pending);
  const sent = useRef(false);

  useEffect(() => {
    if (created && !sent.current) {
      sent.current = true;
      onCreated(created);
    }
  }, [created, onCreated]);

  useEffect(() => {
    if (data) ref.current?.querySelector<HTMLSelectElement>('select[name="semesterId"]')?.focus();
  }, [data]);

  function invalid(issues: Record<string, string>) {
    setErrors(issues);
    requestAnimationFrame(() => focusFirstErrorField(ref.current, issues));
  }

  async function execute(command: PendingCommand) {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setFailure(undefined);
    setErrors({});
    try {
      setCreated(await createRound(client, command.key, command.body));
      setPending(undefined);
    } catch (cause) {
      const parsed = parseRoundWriteError(cause, ROUND_FIELDS);
      setPending(parsed.uncertain ? command : undefined);
      setFailure(!parsed.uncertain && Object.values(parsed.fields).includes(parsed.message) ? undefined : parsed.message);
      invalid(parsed.fields);
      if (!parsed.uncertain && cause instanceof ApiError && cause.code === 'DRL_UNPUBLISHED_ROUND_EXISTS') retry();
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!data || locked || !canCreate) return;
    const name = normalizeRoundTitle(title);
    const check = checkSchedule(schedule);
    const issues: Record<string, string> = { ...check.errors };
    if (!name) issues.title = 'Nhập tên đợt đánh giá.';
    if (!current) issues.semesterId = 'Chọn học kỳ.';
    if (!data.forms.some(f => f.formVersionId === formVersionId)) issues.formVersionId = 'Chọn biểu mẫu và phiên bản.';
    setFailure(undefined);
    if (!check.utc || Object.keys(issues).length) return invalid(issues);
    void execute({ key: crypto.randomUUID(), body: { title: name, semesterId, formVersionId, schedule: check.utc } });
  }

  const clear = (path: string) => setErrors(prev => omitErrorField(prev, path));
  return <ModalDialog title="Tạo đợt đánh giá" size="lg" onClose={onCancel} busy={busy} footer={<>
    <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} disabled={busy} onClick={onCancel}>Hủy</button>
    {pending ? (
      <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={busy}
        onClick={() => void execute(pending)}>Gửi lại cùng yêu cầu</button>
    ) : <button type="submit" form={uid} disabled={locked || !canCreate}
      className={`${kit.btn} ${kit.btnPrimary}`}>{busy ? 'Đang tạo…' : <>Tạo đợt <Icon name="arrow" size={16} /></>}</button>}
  </>}>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : (
      <form ref={ref} id={uid} className={form.formStack} onSubmit={submit} noValidate>
        {failure && <NoticeBanner tone={pending ? 'warn' : 'err'}>
          {pending ? 'Chưa xác minh được kết quả. Gửi lại cùng yêu cầu để kiểm tra và tránh tạo trùng.' : failure}
        </NoticeBanner>}
        {!semesterAvailable && <NoticeBanner tone="warn">
          {data.semesters.length ? 'Tất cả học kỳ chính đều có đợt chưa công bố.' : 'Chưa có học kỳ chính để chọn.'}
        </NoticeBanner>}
        {!data.forms.length && <NoticeBanner tone="warn">
          Chưa có biểu mẫu đã niêm phong. <a href="/quan-ly/drl/bieu-mau" target="_blank" rel="noopener noreferrer">Biểu mẫu tiêu chí <Icon name="arrow" size={13} /></a>
        </NoticeBanner>}
        <RoundFields title={title} schedule={schedule} errors={errors} disabled={locked}
          onTitle={v => { setTitle(v); clear('title'); }}
          onTime={(key, value) => {
            setSchedule(s => ({ ...s, [key]: value }));
            setErrors(prev => clearTimeErrors(prev, key));
          }}
          catalog={{
            ...data, semesterId, formVersionId,
            onSemester: value => { setSemester(value); clear('semesterId'); if (manualTitle === undefined) clear('title'); },
            onForm: value => { setVersion(value); clear('formVersionId'); },
          }} />
      </form>
    )}
  </ModalDialog>;
}
