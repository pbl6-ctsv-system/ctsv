import type { DrlPageMeta } from '../api/codec';

function changed(): never {
  throw new Error('Số liệu giữa các trang chưa khớp. Hãy tải lại để cập nhật.');
}

export async function collectPages<T>(
  read: (page: number) => Promise<{ items: T[]; page: DrlPageMeta }>,
  { key, signal }: { key?: (item: T) => string; signal?: AbortSignal } = {},
) {
  signal?.throwIfAborted();
  const first = await read(0);
  signal?.throwIfAborted();
  const { size, totalPages, totalElements } = first.page;
  if (size <= 0 || totalPages !== Math.ceil(totalElements / size)) changed();
  const seen = key && new Set<string>();
  const items: T[] = [];
  for (let i = 0; i < totalPages || i === 0; i++) {
    const part = i === 0 ? first : await read(i);
    if (i > 0) signal?.throwIfAborted();
    if (part.page.number !== i || part.page.size !== size || part.page.totalElements !== totalElements
        || part.page.totalPages !== totalPages || part.items.length !== Math.min(size, totalElements - items.length)) changed();
    if (key && seen) for (const row of part.items) {
      const id = key(row);
      if (seen.has(id)) changed();
      seen.add(id);
    }
    items.push(...part.items);
  }
  if (items.length !== totalElements) changed();
  return items;
}
