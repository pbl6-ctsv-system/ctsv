import { useId } from 'react';
import type {
  FormHTMLAttributes,
  InputHTMLAttributes,
  ReactNode,
  SelectHTMLAttributes,
  TextareaHTMLAttributes,
} from 'react';
import { Icon } from './Icon';
interface FieldProps {
  id: string;
  label: string;
  hint?: string;
  error?: string;
  children: ReactNode;
}

export function Field({ id, label, hint, error, children }: FieldProps) {
  return (
    <div className="ds-field">
      <label htmlFor={id}>{label}</label>
      {children}
      {hint && (
        <small id={`${id}-hint`} className="ds-field-hint">
          {hint}
        </small>
      )}
      {error && (
        <p id={`${id}-error`} className="ds-field-error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
interface ControlLabel {
  label: string;
  error?: string;
  hint?: string;
}
function describedBy(id: string, hint?: string, error?: string) {
  return [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ') || undefined;
}

export function Input({
  label,
  error,
  hint,
  id: supplied,
  ...props
}: InputHTMLAttributes<HTMLInputElement> & ControlLabel) {
  const generated = useId(),
    id = supplied ?? generated;
  return (
    <Field id={id} label={label} hint={hint} error={error}>
      <input
        {...props}
        id={id}
        className="ds-input"
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, hint, error)}
      />
    </Field>
  );
}

export function Select({
  label,
  error,
  hint,
  id: supplied,
  children,
  ...props
}: SelectHTMLAttributes<HTMLSelectElement> & ControlLabel) {
  const generated = useId(),
    id = supplied ?? generated;
  return (
    <Field id={id} label={label} hint={hint} error={error}>
      <select
        {...props}
        id={id}
        className="ds-input ds-select"
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, hint, error)}
      >
        {children}
      </select>
    </Field>
  );
}

export function Textarea({
  label,
  error,
  hint,
  id: supplied,
  ...props
}: TextareaHTMLAttributes<HTMLTextAreaElement> & ControlLabel) {
  const generated = useId(),
    id = supplied ?? generated;
  return (
    <Field id={id} label={label} hint={hint} error={error}>
      <textarea
        rows={3}
        {...props}
        id={id}
        className="ds-input ds-textarea"
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, hint, error)}
      />
    </Field>
  );
}

export function CheckboxRow({
  label,
  description,
  checked,
  onChange,
  disabled,
  adornment,
  id: supplied,
}: {
  label: string;
  description?: ReactNode;
  checked: boolean;
  onChange?: (checked: boolean) => void;
  disabled?: boolean;
  adornment?: ReactNode;
  id?: string;
}) {
  const generated = useId(),
    id = supplied ?? generated;
  return (
    <div className={`ds-checkbox-row${disabled ? ' ds-checkbox-row--disabled' : ''}`}>
      <input
        id={id}
        type="checkbox"
        checked={checked}
        disabled={disabled}
        onChange={event => onChange?.(event.target.checked)}
        aria-describedby={description ? `${id}-hint` : undefined}
      />
      <label htmlFor={id}>
        <span>
          {label}
          {disabled && <Icon name="lock-keyhole" />}
        </span>
        {description && <small id={`${id}-hint`}>{description}</small>}
      </label>
      {adornment}
    </div>
  );
}

export function ReasonField({
  value,
  onChange,
  error,
  disabled,
  required = false,
  label = 'Lý do điều chỉnh',
  maxLength = 4000,
}: {
  value: string;
  onChange: (value: string) => void;
  error?: string;
  disabled?: boolean;
  required?: boolean;
  label?: string;
  maxLength?: number;
}) {
  return (
    <Textarea
      label={label}
      value={value}
      required={required}
      maxLength={maxLength}
      disabled={disabled}
      error={error}
      onChange={event => onChange(event.target.value)}
      hint={`${value.length}/${maxLength} ký tự${required ? '' : ' · Không bắt buộc'}`}
    />
  );
}

export function FilterBar({ children, ...props }: FormHTMLAttributes<HTMLFormElement>) {
  return (
    <form role="search" aria-label="Bộ lọc" {...props} className={`ds-filterbar ${props.className ?? ''}`}>
      {children}
    </form>
  );
}
