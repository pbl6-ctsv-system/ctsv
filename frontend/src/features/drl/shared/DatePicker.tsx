import { useLayoutEffect, useRef, useState, type KeyboardEvent } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { localInput, timeLimitIssue, utcToVnInput, vnInputToUtc, type TimeLimits } from './roundTime';
import styles from './DateTimeField.module.css';

interface Props extends TimeLimits {
  value: string;
  anchor: HTMLButtonElement;
  onChange: (value: string) => void;
  onClose: () => void;
  monthHint?: string;
}

const pad = (n: number) => String(n).padStart(2, '0');
const vnDay = (utc?: string) => utc ? utcToVnInput(utc).slice(0, 10) : '';
const dayStep: Record<string, number> = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 };

function validInput(value: string) {
  const input = localInput(value);
  return vnInputToUtc(input) ? input : '';
}

function ClockInput({ label, value, onChange }: {
  label: string;
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <label>{label}
      <input inputMode="numeric" autoComplete="off" maxLength={2} placeholder="--" value={value}
        onFocus={event => event.target.select()}
        onChange={event => onChange(event.target.value.replace(/\D/g, ''))}
        onBlur={() => { if (value) onChange(pad(+value)); }} />
    </label>
  );
}

export function DatePicker({ value, anchor, onChange, onClose, monthHint, ...limits }: Props) {
  const ref = useRef<HTMLDivElement>(null);
  const focusDay = useRef(true);
  const today = vnDay(new Date().toISOString());
  const input = validInput(value);
  const [month, setMonth] = useState(() => (input || validInput(monthHint ?? '') || today).slice(0, 7));
  const [selected, setSelected] = useState(input.slice(0, 10));
  const [cursor, setCursor] = useState(selected || today);
  const [hour, setHour] = useState(input.slice(11, 13));
  const [minute, setMinute] = useState(input.slice(14, 16));
  const [expired, setExpired] = useState('');
  const [year, monthNumber] = month.split('-').map(Number);
  const days = new Date(Date.UTC(year, monthNumber, 0)).getUTCDate();
  const offset = (new Date(Date.UTC(year, monthNumber - 1, 1)).getUTCDay() + 6) % 7;
  const first = vnDay(limits.min);
  const last = vnDay(limits.max);
  function disabled(date: string) {
    if (date < first || (last && date > last) || (limits.afterNow && date < today)) return true;
    if (date !== first && !(limits.afterNow && date === today)) return false;
    // The picker can only select whole minutes, except for an unchanged original timestamp.
    const latest = vnInputToUtc(date + 'T23:59', limits.originalUtc);
    return !latest || !!timeLimitIssue(latest, { ...limits, max: undefined });
  }
  const dates = Array.from({ length: days }, (_, i) => month + '-' + pad(i + 1));
  const active = [cursor, selected, today, ...dates].find(date => date.startsWith(month) && !disabled(date));

  const complete = selected && hour && minute;
  const local = complete ? selected + 'T' + pad(+hour) + ':' + pad(+minute) : '';
  const unchanged = local && local === input.slice(0, 16);
  const utc = vnInputToUtc(unchanged ? input : local, limits.originalUtc);
  const issue = +hour > 23 || +minute > 59 ? 'Giờ từ 00 đến 23, phút từ 00 đến 59.'
    : utc ? timeLimitIssue(utc, limits) : '';

  function move(by: number) {
    setMonth(new Date(Date.UTC(year, monthNumber - 1 + by, 1)).toISOString().slice(0, 7));
    setSelected('');
  }

  function navigate(event: KeyboardEvent, date: string) {
    const step = dayStep[event.key];
    if (!step) return;
    event.preventDefault();
    const next = new Date(Date.parse(date) + step * 86400000).toISOString().slice(0, 10);
    if (next.length !== 10 || next < '1000-01-01' || disabled(next)) return;
    focusDay.current = true;
    if (!next.startsWith(month)) {
      setMonth(next.slice(0, 7));
      setSelected('');
    }
    setCursor(next);
  }

  useLayoutEffect(() => {
    const node = ref.current!;
    node.showPopover();
    focusDay.current = true;
    function position() {
      const box = anchor.getBoundingClientRect();
      const below = box.bottom + 6;
      const above = box.top - node.offsetHeight - 6;
      const top = below + node.offsetHeight <= innerHeight - 4 ? below : above;
      node.style.left = Math.max(4, Math.min(box.right - node.offsetWidth, innerWidth - node.offsetWidth - 4)) + 'px';
      node.style.top = Math.max(4, Math.min(top, innerHeight - node.offsetHeight - 4)) + 'px';
    }
    position();
    const observer = new ResizeObserver(position);
    observer.observe(node);
    window.addEventListener('resize', position);
    window.addEventListener('scroll', position, true);
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', position);
      window.removeEventListener('scroll', position, true);
      if (node.matches(':popover-open')) node.hidePopover();
    };
  }, [anchor]);

  useLayoutEffect(() => {
    if (!focusDay.current) return;
    const node = ref.current!;
    const target = node.querySelector('button[tabindex="0"]') ?? node.querySelector('button:enabled');
    if (target instanceof HTMLElement) target.focus({ preventScroll: true });
    focusDay.current = false;
  }, [active]);

  function close() {
    onClose();
    anchor.focus({ preventScroll: true });
  }

  function choose() {
    if (!utc || issue) return;
    if (timeLimitIssue(utc, limits)) {
      // A previously valid minute can expire while the picker is open.
      setExpired(utc);
      return;
    }
    if (!unchanged) onChange(selected.split('-').reverse().join('/') + ' ' + local.slice(11));
    close();
  }

  return (
    <div ref={ref} popover="auto" role="dialog" aria-label="Chọn ngày và giờ" className={styles.calendar}
      onToggle={event => { if (event.newState === 'closed') onClose(); }}
      onKeyDown={event => {
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); close(); }
        if (event.key === 'Enter' && event.target instanceof HTMLInputElement) { event.preventDefault(); choose(); }
      }}>
      <div className={styles.row}>
        <button type="button" className={kit.btn} aria-label="Tháng trước" disabled={month === '1000-01'}
          onClick={() => move(-1)}><Icon name="chevron-left" size={16} /></button>
        <strong aria-live="polite">Tháng {monthNumber} năm {year}</strong>
        <button type="button" className={kit.btn} aria-label="Tháng sau" disabled={month === '9999-12'}
          onClick={() => move(1)}><Icon name="chevron" size={16} /></button>
      </div>
      <div className={styles.days}>
        {['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'].map(label => <span key={label}>{label}</span>)}
        {Array.from({ length: offset }, (_, i) => <i key={i} />)}
        {dates.map((date, i) => (
          <button type="button" className={kit.btn} key={date} aria-label={`Ngày ${i + 1} tháng ${monthNumber} năm ${year}`}
            aria-pressed={selected === date} aria-current={today === date ? 'date' : undefined}
            disabled={disabled(date)} tabIndex={date === active ? 0 : -1}
            onKeyDown={event => navigate(event, date)}
            onClick={() => { setCursor(date); setSelected(date); }}>{i + 1}</button>
        ))}
      </div>
      <div className={styles.clock}>
        <Icon name="clock" size={16} />
        <ClockInput label="Giờ" value={hour} onChange={setHour} />
        <ClockInput label="Phút" value={minute} onChange={setMinute} />
      </div>
      <div className={styles.presets}>
        {['00:00', '08:00', '17:00', '23:59'].map(time => (
          <button type="button" key={time} className={kit.btn} aria-pressed={hour + ':' + minute === time}
            onClick={() => { setHour(time.slice(0, 2)); setMinute(time.slice(3)); }}>{time}</button>
        ))}
      </div>
      {issue && <div role="status" className={styles.issue}>{issue}</div>}
      <div className={styles.actions}>
        <button type="button" className={kit.btn} onClick={close}>Hủy</button>
        <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={!utc || !!issue || utc === expired} onClick={choose}>Chọn</button>
      </div>
    </div>
  );
}
