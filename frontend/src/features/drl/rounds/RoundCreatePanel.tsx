import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { listForms } from '../api/forms';
import { createRound, listSemesters, type CreateRoundPayload, type CreateRoundReceipt, type RoundDetail } from '../api/rounds';
import { focusFirstErrorField, omitErrorField } from '../shared/formErrors';
import { useDrlRead } from '../shared/useDrlRead';
import { parseRoundWriteError } from './roundErrors';
import { checkSchedule, displaySchedule } from './roundPresentation';
import { ROUND_FIELDS, RoundFields } from './RoundFields';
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

// These two small catalogues are needed only while the create dialog is mounted.
async function catalog<T>(page: (index: number) => Promise<{ items: T[]; page: { totalPages: number } }>) {
  const first = await page(0);
  const items = [...first.items];
  for (let n = 1; n < first.page.totalPages; n++) items.push(...(await page(n)).items);
  return items;
}

export function RoundCreatePanel({ client, prefill, onCancel, onCreated }: Props) {
  const uid = useId();
  const ref = useRef<HTMLFormElement>(null);
  const [title, setTitle] = useState(prefill?.title ?? '');
  const [semesterId, setSemester] = useState(prefill?.semesterId ?? '');
  const [formVersionId, setVersion] = useState(prefill?.formVersionId ?? '');
  const [schedule, setSchedule] = useState(() => displaySchedule(prefill?.schedule));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState<string>();
  const [pending, setPending] = useState<PendingCommand>();
  const [created, setCreated] = useState<CreateRoundReceipt>();
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  const dirty = Boolean(title || semesterId || formVersionId || Object.values(schedule).some(Boolean));
  useDirtyGuard(!created && (dirty || busy || Boolean(pending)));
  const load = useCallback(async (signal: AbortSignal) => {
    const [semesters, forms] = await Promise.all([
      catalog(index => listSemesters(client, '', index, 100, signal)),
      catalog(index => listForms(client, '', index, signal, 100)),
    ]);
    return { semesters, forms };
  }, [client]);
  const { data, loading, error, retry } = useDrlRead(load);
  const locked = busy || Boolean(created) || Boolean(pending);
  const sent = useRef(false);

  useEffect(() => {
    if (created && !sent.current) {
      sent.current = true;
      onCreated(created);
    }
  }, [created, onCreated]);

  useEffect(() => {
    if (data) ref.current?.querySelector('input')?.focus();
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
      const parsed = parseRoundWriteError(cause, ROUND_FIELDS, true);
      setPending(parsed.uncertain ? command : undefined);
      setFailure(parsed.message);
      invalid(parsed.fields);
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!data || locked) return;
    const name = title.trim().normalize('NFC').replace(/\s+/gu, ' ');
    const current = data.semesters.find(t => t.semesterId === semesterId);
    const check = checkSchedule(schedule);
    const issues: Record<string, string> = { ...check.errors };
    if (!name) issues.title = 'Nhập tên đợt đánh giá.';
    if (!current) issues.semesterId = 'Chọn học kỳ.';
    else if (current.occupied) issues.semesterId = 'Học kỳ đã có đợt chưa công bố.';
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
    ) : <button type="submit" form={uid} disabled={locked || !data}
      className={`${kit.btn} ${kit.btnPrimary}`}>{busy ? 'Đang tạo…' : 'Tạo đợt'}</button>}
  </>}>
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : (
      <form ref={ref} id={uid} className={form.formStack} onSubmit={submit} noValidate>
        {failure && <NoticeBanner tone={pending ? 'warn' : 'err'}>
          {pending ? 'Chưa xác minh được kết quả. Gửi lại cùng yêu cầu để kiểm tra và tránh tạo trùng.' : failure}
        </NoticeBanner>}
        {(!data.forms.length || !data.semesters.length) && <NoticeBanner tone="warn">
          {!data.semesters.length ? 'Chưa có học kỳ chính để chọn.' : 'Chưa có biểu mẫu đã niêm phong.'}
        </NoticeBanner>}
        <RoundFields title={title} schedule={schedule} errors={errors} disabled={locked}
          onTitle={v => { setTitle(v); clear('title'); }}
          onTime={(key, value) => { setSchedule(s => ({ ...s, [key]: value })); clear('schedule.' + key); }}
          catalog={{
            ...data, semesterId, formVersionId,
            onSemester: value => { setSemester(value); clear('semesterId'); },
            onForm: value => { setVersion(value); clear('formVersionId'); },
          }} />
      </form>
    )}
  </ModalDialog>;
}
