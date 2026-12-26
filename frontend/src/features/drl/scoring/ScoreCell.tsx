import { useState } from 'react';
import { formatTenths, parseScore } from './scoreModel';
import styles from './Ballot.module.css';

type Props = {
  id: string; prefix: '' | 'class-'; label: string; raw?: string; max: string;
  asText: boolean; editable: boolean; busy: boolean; issue?: string;
  onChange: (id: string, value: string) => void;
};

export function ScoreCell({ id, prefix, label, raw = '', max, asText, editable, busy, issue, onChange }: Props) {
  const [blurred, setBlurred] = useState(false);
  const parsed = raw && blurred ? parseScore(raw, max) : undefined;
  const error = issue ?? parsed?.error;
  const shown = parsed && !parsed.error ? formatTenths(parsed.tenths) : raw;
  const inputId = prefix + 'score-' + id;
  const limitId = prefix + 'limit-' + id;
  const errorId = prefix + 'error-' + id;
  return <td className={asText ? styles.numeric : styles.inputCell}>
    {asText ? <span id={inputId} tabIndex={-1}>{shown.replace('.', ',') || '—'}</span> : <>
      <input id={inputId} type="text" inputMode="decimal" autoComplete="off" spellCheck={false}
        aria-label={label} value={shown} readOnly={!editable} disabled={busy}
        aria-invalid={!!error} aria-describedby={error ? limitId + ' ' + errorId : limitId}
        onChange={event => {
          setBlurred(false);
          onChange(id, event.target.value);
        }}
        onBlur={() => setBlurred(true)} />
      <span id={limitId} className={styles.srOnly}>Tối đa {max.replace('.', ',')} điểm.</span>
    </>}
    {error && <span id={errorId} className={styles.fieldError}>{error}</span>}
  </td>;
}
