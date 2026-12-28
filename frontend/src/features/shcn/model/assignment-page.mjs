const PAGE_SIZE = 25;
export function readOnlyPage(rows, page = 0) {
  const bounded = Math.min(Math.max(0, page), Math.max(0, Math.ceil(rows.length / PAGE_SIZE) - 1));
  return {
    items: rows.slice(bounded * PAGE_SIZE, (bounded + 1) * PAGE_SIZE),
    page: bounded,
    size: PAGE_SIZE,
    totalElements: rows.length,
  };
}

function classSearchText(value) {
  return value.normalize('NFC').toLocaleLowerCase('vi');
}

export function classPage(classes, rows, query = '', page = 0, onlyMissing = false) {
  const assigned = new Set(rows.map(row => row.maLop));
  const search = classSearchText(query.trim());
  const filtered = classes.filter(
    row =>
      (!onlyMissing || !assigned.has(row.maLop)) &&
      classSearchText(`${row.maLop} ${row.tenLop ?? ''}`).includes(search)
  );
  return readOnlyPage(filtered, page);
}

// One instance per editor/faculty/authorization revision, held in memory only.
export function createLookupCache(fetchPage, capacity = 30) {
  const pages = new Map();
  let epoch = 0;
  const aborted = signal => {
    if (signal.aborted) throw new DOMException('Request aborted', 'AbortError');
  };
  return {
    clear() {
      epoch++;
      pages.clear();
    },
    async load(query, page, signal) {
      aborted(signal);
      const key = JSON.stringify([query, page]);
      if (pages.has(key)) {
        const value = pages.get(key);
        pages.delete(key);
        pages.set(key, value);
        return value;
      }
      const started = epoch;
      try {
        const value = await fetchPage(query, page, signal);
        aborted(signal);
        if (started === epoch) {
          pages.set(key, value);
          while (pages.size > capacity) pages.delete(pages.keys().next().value);
        }
        return value;
      } catch (error) {
        if ([401, 403, 404].includes(error?.status)) {
          epoch++;
          pages.clear();
        }
        throw error;
      }
    },
  };
}
