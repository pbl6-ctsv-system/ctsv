import { useState } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { kitStyles as kit } from '../../../shared/ui/kit';
import { DatePicker } from './DatePicker';
import { formatEntry, localInput, normalizeEntry, type TimeLimits } from './roundTime';
import form from './DrlForm.module.css';
import styles from './DateTimeField.module.css';

interface Props extends TimeLimits {
  id: string;
  name?: string;
  label: string;
  pickerLabel?: string;
  value: string;
  onChange: (value: string) => void;
  disabled: boolean;
  readOnly?: boolean;
  monthHint?: string;
  error?: string;
  issue?: string;
  hint?: string;
}

export function DateTimeField({
  id, name, label, pickerLabel, value, onChange, disabled, readOnly, monthHint, error, issue, hint, ...limits
}: Props) {
  const [anchor, setAnchor] = useState<HTMLButtonElement>();
  const [touched, setTouched] = useState(false);
  const message = error || (!readOnly && (touched || localInput(value)) && issue);
  return <>
    <div className={styles.date}>
      <input id={id} name={name} aria-label={label} required={!readOnly} readOnly={readOnly}
        disabled={disabled} value={value} autoComplete="off" placeholder="dd/mm/yyyy hh:mm"
        aria-invalid={!!message} aria-describedby={message || hint ? id + '-hint' : undefined}
        onChange={event => { setTouched(false); onChange(formatEntry(event.target.value)); }}
        onBlur={() => {
          if (readOnly || disabled) return;
          setTouched(true);
          const normalized = normalizeEntry(value);
          if (normalized !== value) onChange(normalized);
        }} />
      {!readOnly && <button type="button" className={kit.btn} disabled={disabled}
        aria-label={pickerLabel ?? 'Chọn lịch · ' + label} aria-haspopup="dialog" aria-expanded={!!anchor}
        onClick={event => setAnchor(anchor ? undefined : event.currentTarget)}>
        <Icon name="calendar" size={16} />
      </button>}
    </div>
    {message ? <p id={id + '-hint'} className={form.fieldError}>{message}</p>
      : hint && <small id={id + '-hint'}>{hint}</small>}
    {anchor && !disabled && !readOnly && <DatePicker {...limits} value={value} monthHint={monthHint}
      anchor={anchor} onChange={onChange} onClose={() => setAnchor(undefined)} />}
  </>;
}
