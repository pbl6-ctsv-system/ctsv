import { useId } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import type { FormItem } from '../api/forms';
import type { RoundDetail, SemesterOption } from '../api/rounds';
import { localInput, vnInputToUtc, timeLimitIssue, type ScheduleDraft } from '../shared/roundTime';
import { DateTimeField } from '../shared/DateTimeField';
import { omitErrorField } from '../shared/formErrors';
import { semesterLabel } from '../shared/semester';
import { checkSchedule } from './roundPresentation';
import { useDeadlinePassed } from './useDeadlinePassed';
import form from '../shared/DrlForm.module.css';
import styles from './RoundFields.module.css';

export const TIMES = {
  selfStartAt: 'Bắt đầu tự đánh giá',
  commonSelfDeadline: 'Kết thúc tự đánh giá',
  classStartAt: 'Bắt đầu đánh giá cấp lớp',
  classDeadline: 'Kết thúc đánh giá cấp lớp',
};
export const TIME_KEYS = Object.keys(TIMES) as (keyof ScheduleDraft)[];
export const ROUND_FIELDS = new Set(['title', 'semesterId', 'formVersionId', 'reason', ...TIME_KEYS.map(k => 'schedule.' + k)]);

const mark = <span className={form.requiredMark} aria-hidden="true">*</span>;

export function clearTimeErrors(errors: Record<string, string>, key: keyof ScheduleDraft) {
  const next = TIME_KEYS[TIME_KEYS.indexOf(key) + 1];
  const remaining = omitErrorField(errors, 'schedule.' + key);
  return next ? omitErrorField(remaining, 'schedule.' + next) : remaining;
}

interface Props {
  title: string;
  schedule: ScheduleDraft;
  onTitle: (title: string) => void;
  onTime: (key: keyof ScheduleDraft, value: string) => void;
  errors: Record<string, string>;
  disabled: boolean;
  readOnly?: boolean;
  canPreview?: boolean;
  locked?: boolean;
  classEnded?: boolean;
  detail?: RoundDetail;
  catalog?: {
    semesterId: string; formVersionId: string;
    semesters: SemesterOption[]; forms: FormItem[];
    onSemester: (id: string) => void; onForm: (id: string) => void;
  };
}

function formGroups(forms: FormItem[]) {
  const groups = new Map<string, FormItem[]>();
  for (const item of forms) {
    const group = groups.get(item.formCode) ?? [];
    group.push(item);
    groups.set(item.formCode, group);
  }
  return Array.from(groups, ([code, entries]) => (
    <optgroup key={code} label={code}>
      {entries.sort((a, b) => b.formVersion - a.formVersion).map((item, index) => (
        <option key={item.formVersionId} value={item.formVersionId}>
          {code} · v{item.formVersion} · {item.title} · {item.maxScore.replace('.', ',')} điểm{index === 0 ? ' · Mới nhất' : ''}
        </option>
      ))}
    </optgroup>
  ));
}

export function RoundFields({ title, schedule, onTitle, onTime, errors, disabled, readOnly, canPreview, locked, classEnded, detail, catalog }: Props) {
  const uid = useId();
  const issues = checkSchedule(schedule, detail?.schedule).errors;
  const draft = detail?.status === 'DRAFT';
  const fixed = detail && !draft;
  const end = draft && vnInputToUtc(localInput(schedule.commonSelfDeadline), detail.schedule?.commonSelfDeadline);
  const expired = useDeadlinePassed(end ? Date.parse(end) : 0);
  const changeName = !readOnly && (!detail || detail.status === 'DRAFT');
  const formId = catalog?.formVersionId || detail?.formVersionId;
  function field(key: string) {
    return { id: uid + key, name: key, disabled, 'aria-invalid': Boolean(errors[key]),
      'aria-describedby': errors[key] ? uid + key + '-err' : undefined };
  }
  function error(key: string) {
    return errors[key] && <p id={uid + key + '-err'} className={form.fieldError}>{errors[key]}</p>;
  }
  function time(key: keyof ScheduleDraft, name: string) {
    const frozen = readOnly || (locked && key !== 'classDeadline');
    const path = 'schedule.' + key;
    if (fixed && frozen) return <div className={styles.fixedTime}>
      <span className={styles.narrow}>{name}</span>
      <time aria-label={TIMES[key] + ' ' + schedule[key]} dateTime={detail.schedule?.[key]}>{schedule[key]}</time>
    </div>;
    const prior = TIME_KEYS[TIME_KEYS.indexOf(key) - 1];
    const monthHint = prior ? schedule[prior] : undefined;
    const originalUtc = detail?.schedule?.[key];
    const extend = locked && key === 'classDeadline';
    const min = extend ? originalUtc : monthHint
      ? vnInputToUtc(localInput(monthHint), detail?.schedule?.[prior]) ?? undefined : undefined;
    const current = extend && vnInputToUtc(localInput(schedule[key]), originalUtc);
    const issue = current && current !== originalUtc
      ? timeLimitIssue(current, { min, minExclusive: true }) : issues[path];
    return <div className={form.field}>
      <label className={styles.narrow} htmlFor={uid + path}>{name}</label>
      <DateTimeField id={uid + path} name={path} label={TIMES[key]} disabled={disabled} readOnly={frozen}
        value={schedule[key]} onChange={value => onTime(key, value)} error={errors[path]} issue={issue}
        monthHint={monthHint} min={min} minExclusive={key !== 'classStartAt'} originalUtc={originalUtc}
        afterNow={!!catalog} />
    </div>;
  }
  const titleField = <div className={form.field}>
    <label htmlFor={uid + 'title'}>Tên đợt {changeName && mark}</label>
    <input {...field('title')} maxLength={512} value={title} autoComplete="off"
      placeholder="Nhập tên đợt đánh giá" readOnly={!changeName} required={changeName}
      onChange={e => onTitle(e.target.value)} />
    {error('title')}
  </div>;
  const preview = formId && (catalog || canPreview) && <a className={styles.preview} target="_blank" rel="noopener noreferrer"
    href={'/quan-ly/drl/bieu-mau?formVersionId=' + formId}>Xem biểu mẫu <Icon name="arrow" size={13} /></a>;
  return (
    <div className={styles.fields}>
      {draft && titleField}
      {detail ? <div className={styles.template}>
        <strong>Biểu mẫu</strong>
        <span>{detail.formCode} · v{detail.formVersion} · {detail.formTitle}</span>
        {preview}
      </div> : <div className={styles.pair}>
        <div className={form.field}>
          <label htmlFor={uid + 'semesterId'}>Học kỳ {catalog && mark}</label>
          {catalog && <select {...field('semesterId')} required value={catalog.semesterId} onChange={e => catalog.onSemester(e.target.value)}>
            <option value="">Chọn học kỳ</option>
            {catalog.semesters.map(term => <option key={term.semesterId} value={term.semesterId} disabled={term.occupied}>
              {semesterLabel(term)}{term.occupied ? ' · Có đợt chưa công bố' : ''}
            </option>)}
          </select>}
          {error('semesterId')}
        </div>
        <div className={form.field}>
          <div className={styles.row}>
            <label className={form.fieldLabel} htmlFor={uid + 'formVersionId'}>Biểu mẫu {catalog && mark}</label>
            {preview}
          </div>
          {catalog && <select {...field('formVersionId')} required value={catalog.formVersionId} onChange={e => catalog.onForm(e.target.value)}>
            <option value="">Chọn biểu mẫu và phiên bản</option>{formGroups(catalog.forms)}
          </select>}
          {error('formVersionId')}
        </div>
      </div>}
      {catalog && <>
        <div className={styles.note}><Icon name="lock" size={14} />
          Học kỳ và biểu mẫu không thể thay đổi sau khi tạo đợt.
        </div>
        {titleField}
      </>}
      {(!detail || detail.schedule) && <>
        <div className={`${styles.row} ${styles.stage}`}>
          <h2>Lịch đánh giá {catalog && mark}</h2>
          <span><Icon name="clock" size={14} /> Giờ Việt Nam (UTC+7)</span>
        </div>
        {end && expired && <div className={styles.expired} role="status">
          <Icon name="clock" size={15} /> Hạn tự đánh giá đã qua. Cần điều chỉnh lịch trước khi mở đợt.
        </div>}
        {locked && !readOnly && <div role="status" className={classEnded ? styles.expired : styles.note}>
          <Icon name={classEnded ? 'clock' : 'lock'} size={15} />
          {classEnded ? 'Đã hết hạn đánh giá cấp lớp. Có thể kéo dài hạn cho các lớp chưa chốt điểm.'
            : 'Đã bắt đầu đánh giá cấp lớp. Chỉ có thể kéo dài hạn kết thúc của lớp.'}
        </div>}
        <div className={`${styles.line} ${styles.heading}`}><span>Giai đoạn</span><span>Bắt đầu</span><span>Kết thúc</span></div>
        <div className={styles.line}><span>Sinh viên tự đánh giá</span>{time('selfStartAt', 'Bắt đầu')}{time('commonSelfDeadline', 'Kết thúc')}</div>
        <div className={styles.line}><span>Lớp đánh giá</span>{time('classStartAt', 'Bắt đầu')}{time('classDeadline', 'Kết thúc')}</div>
      </>}
      {catalog && <small className={styles.helper}>Nhập nhanh 050120270800 để điền 05/01/2027 08:00.</small>}
    </div>
  );
}
