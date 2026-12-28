import { Select } from '../../ui';
export function YearCombobox({
  label,
  value,
  onChange,
  known = [],
  required = false,
  disabled = false,
  allowAll = false,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  known?: string[];
  required?: boolean;
  disabled?: boolean;
  allowAll?: boolean;
}) {
  return (
    <Select
      label={label}
      value={value}
      required={required}
      disabled={disabled}
      onChange={e => onChange(e.target.value)}
    >
      <option value="">{allowAll ? 'Tất cả năm học' : 'Chọn năm học'}</option>
      {value && !known.includes(value) && (
        <option value={value} disabled>
          {value} (lịch sử)
        </option>
      )}
      {known.map(y => (
        <option key={y} value={y}>
          {y}
        </option>
      ))}
    </Select>
  );
}
