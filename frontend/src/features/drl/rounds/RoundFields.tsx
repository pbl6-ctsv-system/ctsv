import { useId, useLayoutEffect, useRef, useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles as kit } from '../../../shared/ui/kit';
import type { FormItem } from '../api/forms';
import type { RoundDetail, SemesterOption } from '../api/rounds';
import type { ScheduleDraft } from '../shared/roundTime';
import { formatEntry, semesterLabel } from './roundPresentation';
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
const pad = (n: number) => String(n).padStart(2, '0');
const timeOptions = (length: number) => Array.from({ length }, (_, n) =>
  <option key={n} value={pad(n)}>{pad(n)}</option>);
const hours = timeOptions(24);
const minutes = timeOptions(60);

export function DatePicker({ value, anchor, onChange, onClose }: {
  value: string;
  anchor: HTMLButtonElement;
  onChange: (value: string) => void;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const now = new Date(Date.now() + 7 * 3600_000);
  const date = /^(\d{1,2})\/(\d{1,2})\/(\d{4})(?:\s|$)/.exec(value.trim());
  const time = /(?:^|\s)(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(value.trim());
  const [month, setMonth] = useState(() => date && +date[2] > 0 && +date[2] <= 12
    ? new Date(Date.UTC(+date[3], +date[2] - 1, 1))
    : new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 1)));
  const [day, setDay] = useState(date ? +date[1] : 0);
  const [hour, setHour] = useState(time && +time[1] < 24 ? pad(+time[1]) : '');
  const [minute, setMinute] = useState(time && +time[2] < 60 ? time[2] : '');
  const y = month.getUTCFullYear();
  const m = month.getUTCMonth();
  const days = new Date(Date.UTC(y, m + 1, 0)).getUTCDate();
  const current = now.getUTCFullYear() === y && now.getUTCMonth() === m ? now.getUTCDate() : 0;
  const canChoose = day > 0 && day <= days && hour !== '' && minute !== '';
  function move(by: number) {
    setMonth(new Date(Date.UTC(y, m + by, 1)));
    setDay(0);
  }
  useLayoutEffect(() => {
    const node = ref.current!;
    node.showPopover();
    function position() {
      const box = anchor.getBoundingClientRect();
      node.style.left = Math.max(2, Math.min(box.right - node.offsetWidth, innerWidth - node.offsetWidth - 4)) + 'px';
      node.style.top = (box.bottom + node.offsetHeight + 6 <= innerHeight
        ? box.bottom + 6 : Math.max(4, box.top - node.offsetHeight - 6)) + 'px';
    }
    position();
    const observer = new ResizeObserver(position);
    observer.observe(node);
    window.addEventListener('resize', position);
    node.querySelector<HTMLElement>('button[aria-pressed="true"],button[aria-current="date"],button[aria-label^="Ngày"]')?.focus({ preventScroll: true });
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', position);
      if (node.matches(':popover-open')) node.hidePopover();
    };
  }, [anchor]);
  function close() {
    onClose();
    anchor.focus({ preventScroll: true });
  }
  return (
    <div ref={ref} popover="auto" role="dialog" aria-label="Chọn ngày và giờ" className={styles.calendar}
      onToggle={event => { if (event.newState === 'closed') onClose(); }}
      onKeyDown={event => {
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); close(); }
      }}>
      <div className={styles.row}>
        <button type="button" className={kit.btn} aria-label="Tháng trước" onClick={() => move(-1)}><Icon name="chevron-left" size={16} /></button>
        <strong aria-live="polite">Tháng {m + 1} năm {y}</strong>
        <button type="button" className={kit.btn} aria-label="Tháng sau" onClick={() => move(1)}><Icon name="chevron" size={16} /></button>
      </div>
      <div className={styles.days}>
        {['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'].map(label => <span key={label}>{label}</span>)}
        {Array.from({ length: (month.getUTCDay() + 6) % 7 }, (_, i) => <i key={i} />)}
        {Array.from({ length: days }, (_, i) => (
          <button type="button" className={kit.btn} key={i + 1} aria-label={`Ngày ${i + 1} tháng ${m + 1} năm ${y}`}
            aria-pressed={day === i + 1} aria-current={current === i + 1 ? 'date' : undefined}
            onClick={() => setDay(i + 1)}>{i + 1}</button>
        ))}
      </div>
      <div className={styles.clock}>
        <Icon name="clock" size={15} />
        <label>Giờ <select value={hour} onChange={e => setHour(e.target.value)}><option value="">--</option>{hours}</select></label>
        <label>Phút <select value={minute} onChange={e => setMinute(e.target.value)}><option value="">--</option>{minutes}</select></label>
      </div>
      <div className={styles.pickerActions}>
        <button type="button" className={kit.btn} onClick={close}>Hủy</button>
        <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={!canChoose}
          onClick={() => { onChange(`${pad(day)}/${pad(m + 1)}/${y} ${hour}:${minute}`); close(); }}>Chọn</button>
      </div>
    </div>
  );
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

export function RoundFields({ title, schedule, onTitle, onTime, errors, disabled, readOnly, canPreview, locked, detail, catalog }: Props) {
  const uid = useId();
  const [picker, setPicker] = useState<{ key: keyof ScheduleDraft; anchor: HTMLButtonElement }>();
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
    return <div className={form.field}>
      <label className={styles.narrow} htmlFor={uid + path}>{name}</label>
      <div className={styles.date}>
        <input {...field(path)} aria-label={TIMES[key]} required={!frozen} readOnly={frozen}
          value={schedule[key]} autoComplete="off" placeholder="dd/mm/yyyy hh:mm"
          onChange={e => onTime(key, formatEntry(e.target.value))} />
        {!frozen && <button type="button" className={kit.btn} disabled={disabled}
          aria-label={'Chọn lịch · ' + TIMES[key]} aria-haspopup="dialog" aria-expanded={picker?.key === key}
          onClick={e => setPicker(picker?.key === key ? undefined : { key, anchor: e.currentTarget })}>
          <Icon name="calendar" size={16} />
        </button>}
      </div>
      {error(path)}
    </div>;
  }
  return (
    <div className={styles.fields}>
      {detail && <h2>Thông tin đợt</h2>}
      <div className={form.field}>
        <label htmlFor={uid + 'title'}>Tên đợt {changeName && mark}</label>
        <input {...field('title')} maxLength={512} value={title} autoComplete="off"
          placeholder="Nhập tên đợt đánh giá" readOnly={!changeName} required={changeName}
          onChange={e => onTitle(e.target.value)} />
        {error('title')}
      </div>
      <div className={styles.pair}>
        <div className={form.field}>
          <label htmlFor={uid + 'semesterId'}>Học kỳ {catalog && mark}</label>
          {catalog ? <select {...field('semesterId')} required value={catalog.semesterId} onChange={e => catalog.onSemester(e.target.value)}>
            <option value="">Chọn học kỳ</option>
            {catalog.semesters.map(term => <option key={term.semesterId} value={term.semesterId} disabled={term.occupied}>
              {semesterLabel(term)}{term.occupied ? ' · Có đợt chưa công bố' : ''}
            </option>)}
          </select> : <input {...field('semesterId')} readOnly value={detail && semesterLabel(detail)} />}
          {error('semesterId')}
        </div>
        <div className={form.field}>
          <div className={styles.row}>
            <label className={form.fieldLabel} htmlFor={uid + 'formVersionId'}>Biểu mẫu {catalog && mark}</label>
            {formId && (catalog || canPreview) && <a className={styles.preview} target="_blank" rel="noopener noreferrer"
              href={'/quan-ly/drl/bieu-mau?formVersionId=' + formId}>Xem biểu mẫu <Icon name="arrow" size={13} /></a>}
          </div>
          {catalog ? <select {...field('formVersionId')} required value={catalog.formVersionId} onChange={e => catalog.onForm(e.target.value)}>
            <option value="">Chọn biểu mẫu và phiên bản</option>{formGroups(catalog.forms)}
          </select> : <input {...field('formVersionId')} readOnly value={detail && `${detail.formCode} · v${detail.formVersion} · ${detail.formTitle}`} />}
          {error('formVersionId')}
        </div>
      </div>
      {(!detail || detail.schedule) && <>
        <div className={`${styles.row} ${styles.stage}`}>
          <h2>Lịch đánh giá {catalog && mark}</h2>
          <span><Icon name="clock" size={14} /> Giờ Việt Nam (UTC+7)</span>
        </div>
        {locked && !readOnly && <div className={styles.note}><Icon name="lock" size={14} />
          Đã đến giờ đánh giá cấp lớp. Chỉ có thể kéo dài hạn kết thúc của lớp.</div>}
        <div className={`${styles.line} ${styles.heading}`}><span>Giai đoạn</span><span>Bắt đầu</span><span>Kết thúc</span></div>
        <div className={styles.line}><span>Sinh viên tự đánh giá</span>{time('selfStartAt', 'Bắt đầu')}{time('commonSelfDeadline', 'Kết thúc')}</div>
        <div className={styles.line}><span>Đánh giá cấp lớp</span>{time('classStartAt', 'Bắt đầu')}{time('classDeadline', 'Kết thúc')}</div>
      </>}
      {picker && !disabled && !readOnly && <DatePicker key={picker.key} value={schedule[picker.key]} anchor={picker.anchor}
        onChange={value => onTime(picker.key, value)} onClose={() => setPicker(undefined)} />}
    </div>
  );
}
