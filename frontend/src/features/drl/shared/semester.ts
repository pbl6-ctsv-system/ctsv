import type { RoundItem } from '../api/rounds';

export function mainSemester(code?: string | null) {
  const match = /^(\d{2})([12])0$/.exec(code ?? '');
  if (!match) return;
  const year = 2000 + Number(match[1]);
  return { half: match[2] === '1' ? 'I' : 'II', years: `${year}–${year + 1}` };
}

export function semesterLabel(term: Pick<RoundItem, 'semesterCode' | 'semesterName'>): string {
  const semester = mainSemester(term.semesterCode);
  return semester ? `Học kỳ ${semester.half} · ${semester.years}` : term.semesterName || term.semesterCode || '—';
}
