import { DRL_PAGE_SIZES } from './drlUi';
import { PaginationBar, kitStyles as kit } from '../../../shared/ui/kit';

export function Paging({ page, size, total, pages, change }: { page: number; size: number; total: number; pages: number; change: (page: number, size: number) => void }) {
  if (total <= DRL_PAGE_SIZES[0] && page === 0) return null;
  if (page >= pages) return <button
    type="button"
    className={`${kit.btn} ${kit.btnSecondary}`}
    onClick={() => change(0, size)}>Về trang đầu</button>;
  return <PaginationBar
    page={{ number: page, size, totalElements: total, totalPages: pages }}
    pageSizeOptions={DRL_PAGE_SIZES}
    onPageChange={nextPage => change(nextPage, size)}
    onPageSizeChange={nextSize => change(0, nextSize)} />;
}
