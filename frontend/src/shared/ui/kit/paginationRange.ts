export type PageRangeItem = number | 'ellipsis-start' | 'ellipsis-end';

export function buildPageRange(current: number, totalPages: number): PageRangeItem[] {
  const safeTotal = Math.max(1, totalPages);
  const safeCurrent = Math.min(Math.max(0, current), safeTotal - 1);
  if (safeTotal <= 5) {
    return Array.from({ length: safeTotal }, (_, i) => i);
  }
  const items: PageRangeItem[] = [0];
  let windowStart = Math.max(1, safeCurrent - 1);
  let windowEnd = Math.min(safeTotal - 2, safeCurrent + 1);
  if (windowStart === 2) {
    windowStart = 1;
  }
  if (windowEnd === safeTotal - 3) {
    windowEnd = safeTotal - 2;
  }
  if (windowStart > 2) {
    items.push('ellipsis-start');
  }
  for (let i = windowStart; i <= windowEnd; i += 1) {
    items.push(i);
  }
  if (windowEnd < safeTotal - 3) {
    items.push('ellipsis-end');
  }
  items.push(safeTotal - 1);
  return items;
}
