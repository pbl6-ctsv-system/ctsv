const number = new Intl.NumberFormat('vi-VN');
export const fmt = (n: number) => number.format(n);

type ClassIdentity = { className?: string | null; classCode?: string | null };

export function classLabel(row: ClassIdentity, fallback = 'Lớp đánh giá') {
  return row.className?.trim() || row.classCode || fallback;
}

// Progress responses can synthesize a placeholder when the source has no name.
export function progressClassLabel(row: ClassIdentity) {
  const name = classLabel(row);
  return row.classCode && name === 'Lớp ' + row.classCode ? row.classCode : name;
}

export const scoreText = (value: string | null) => value?.replace('.', ',') ?? '—';
export const classSourceLabel = (value: string | null) => value === 'LT_CHAM' ? 'LT chấm' : value === 'KHONG_TU_DANH_GIA' ? 'Không tự đánh giá' : '';
