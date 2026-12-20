import { useCallback, useEffect, useState, type MouseEvent } from 'react';

export const DRL_PAGE_SIZES = [20, 50, 100] as const;

export function foldVietnamese(value: string | null | undefined): string {
  return (value ?? '')
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .replace(/đ/gi, 'd')
    .toLowerCase();
}

export function useDocumentTitle(title: string): void {
  useEffect(() => {
    const previous = document.title;
    document.title = title;
    return () => {
      document.title = previous;
    };
  }, [title]);
}

export function isPlainClick(event: MouseEvent<HTMLAnchorElement>): boolean {
  return !event.defaultPrevented
    && event.button === 0
    && !event.ctrlKey
    && !event.metaKey
    && !event.shiftKey
    && !event.altKey;
}

/**
 * Debounces a search keyword and resets pagination to page 0 in a single state update
 * so typing on page > 0 never triggers a redundant intermediate fetch.
 * Clears to empty string immediately (0ms).
 */
export function useDebouncedPageSearch(delayMs = 300) {
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState({ keyword: '', page: 0 });

  useEffect(() => {
    const trimmed = keyword.trim();
    if (trimmed === query.keyword) {
      return;
    }
    if (trimmed === '' || delayMs <= 0) {
      setQuery({ keyword: trimmed, page: 0 });
      return;
    }
    const timer = window.setTimeout(() => {
      setQuery({ keyword: trimmed, page: 0 });
    }, delayMs);
    return () => window.clearTimeout(timer);
  }, [keyword, query.keyword, delayMs]);

  const setPage = useCallback((page: number) => {
    setQuery(prev => (prev.page === page ? prev : { ...prev, page }));
  }, []);

  const reset = useCallback(() => {
    setKeyword('');
    setQuery({ keyword: '', page: 0 });
  }, []);

  return {
    keyword,
    setKeyword,
    debouncedKeyword: query.keyword,
    page: query.page,
    setPage,
    reset,
  };
}
