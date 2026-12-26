import { normalizeFormScore, type FormDraft } from './formModel';

export function groupBalance(draft: FormDraft) {
  const scores = draft.groups.map(g => normalizeFormScore(g.maxScore));
  const max = normalizeFormScore(draft.maxScore);
  if (!max || !scores.length || scores.includes('')) return {};
  const tenths = (s: string) => Number(s.replace('.', ''));
  const sum = scores.reduce((total, s) => total + tenths(s), 0);
  return { sum, difference: sum - tenths(max) };
}

type Change = { kind: 'Thêm' | 'Bỏ' | 'Sửa'; location: string; before?: string; after?: string };

export function formChanges(base: FormDraft, draft: FormDraft) {
  const changes: Change[] = [];
  function compare(location: string, before: string, after: string, score = false) {
    if (before === after || (score && normalizeFormScore(before) && normalizeFormScore(before) === normalizeFormScore(after))) return;
    changes.push({ kind: 'Sửa', location, before, after });
  }
  function match<T extends { key: string }>(old: T[], current: T[], describe: (row: T) => string,
    visit: (before: T, after: T, index: number) => void) {
    const previous = new Map(old.map(row => [row.key, row]));
    current.forEach((row, index) => {
      const origin = previous.get(row.key);
      if (origin) visit(origin, row, index);
      else changes.push({ kind: 'Thêm', location: describe(row) });
      previous.delete(row.key);
    });
    for (const row of previous.values()) changes.push({ kind: 'Bỏ', location: describe(row) });
  }
  compare('Tên biểu mẫu', base.title, draft.title);
  compare('Điểm tối đa', base.maxScore, draft.maxScore, true);
  compare('Hướng dẫn chung', base.generalInstructions, draft.generalInstructions);
  match(base.ratingThresholds, draft.ratingThresholds, t => 'Ngưỡng ' + t.label + ' · ' + t.minScore, (a, b) => {
    compare('Tên xếp loại', a.label, b.label);
    compare('Ngưỡng ' + b.label, a.minScore, b.minScore, true);
  });
  match(base.groups, draft.groups, g => 'Nhóm ' + g.name, (a, b, i) => {
    const name = 'Nhóm ' + (i + 1);
    compare(name + ' · Tên nhóm', a.name, b.name);
    compare(name + ' · Điểm tối đa', a.maxScore, b.maxScore, true);
    const parents = new Map(b.criteria.filter(row => row.kind === 'SCORING').map(row => [row.criterionCode, row.content]));
    match(a.criteria, b.criteria, row => name + (row.kind === 'SCORING' ? ' · Tiêu chí ' : ' · Hướng dẫn ') + row.content, (x, y) => {
      const where = name + (y.kind === 'SCORING' ? ' · Tiêu chí' : ' · Hướng dẫn cho ' + parents.get(y.parentCriterionCode));
      compare(where, x.content, y.content);
      compare(where + ' ' + y.content + ' · Điểm tối đa', x.maxScore, y.maxScore, true);
    });
  });
  return changes;
}
