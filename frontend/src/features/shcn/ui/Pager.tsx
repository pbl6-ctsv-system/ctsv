import { Button } from './Button';
export function Pager({
  page,
  total,
  size = 25,
  onChange,
  disabled = false,
  label = 'kết quả',
}: {
  page: number;
  total: number;
  size?: number;
  onChange: (page: number) => void;
  disabled?: boolean;
  label?: string;
}) {
  return (
    <nav className="dr-pager" aria-label="Phân trang">
      <span>
        Trang {page + 1} / {Math.max(1, Math.ceil(total / size))} · {total} {label}
      </span>
      <div>
        <Button
          size="sm"
          icon="arrow-left"
          disabled={disabled || page === 0}
          onClick={() => onChange(page - 1)}
        >
          Trước
        </Button>
        <Button
          size="sm"
          icon="arrow-right"
          disabled={disabled || (page + 1) * size >= total || (page + 1) * size > 100000}
          onClick={() => onChange(page + 1)}
        >
          Sau
        </Button>
      </div>
    </nav>
  );
}
