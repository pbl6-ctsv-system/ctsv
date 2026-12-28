export function isRoundCreationBlocked(semester, items = []) {
  return (
    semester?.coDotDangMo === true ||
    items.some(
      row =>
        ['NHAP', 'BI_TRA_LAI', 'CHO_PHO_PHONG_DUYET_KY'].includes(row.trangThai) &&
        (!semester || row.maHocKy === semester.ma)
    )
  );
}

export function unavailableRoundSemester(semester) {
  return semester.coDotDangMo ? 'Học kỳ đã có đợt đang mở' : null;
}
// Undefined selects the first item in the existing server id:desc order; null keeps All.
export async function readRoundSemester(load, code, signal) {
  for (let page = 0; ; page++) {
    if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
    const result = await load(code ?? '', page, signal);
    if (code === undefined) return result.items[0] ?? null;
    if (code === null) return null;
    const found = result.items.find(item => item.ma === code);
    if (found) return found;
    if (!result.items.length || (page + 1) * result.size >= result.totalElements)
      throw new Error('Học kỳ đang chọn không còn trong danh mục. Hãy chọn lại học kỳ.');
  }
}
// Read-only reviewers need the rounds capability, not the specialist's reference catalog.
export async function readRoundListContext(api, code, signal) {
  const result = await api.list({}, 0, signal);
  if (signal?.aborted) throw new DOMException('Aborted', 'AbortError');
  if (result.canPrepare !== true) return { canPrepare: false, canUseLookups: false, semester: null };
  try {
    return {
      canPrepare: true,
      canUseLookups: true,
      semester: await readRoundSemester(api.semesters, code, signal),
    };
  } catch (error) {
    if (error?.status === 403) return { canPrepare: true, canUseLookups: false, semester: null };
    throw error;
  }
}
