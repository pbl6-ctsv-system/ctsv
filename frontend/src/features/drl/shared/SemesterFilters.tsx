export function SemesterFilters({ years, year, half, setYear, setHalf, resetPage }: {
  years: (string | undefined)[]; year: string; half: string;
  setYear: (value: string) => void; setHalf: (value: string) => void; resetPage: () => void;
}) {
  return <>
    <select aria-label="Năm học" value={year} onChange={event => { setYear(event.target.value); resetPage(); }}>
      <option value="">Năm học</option>
      {years.map(value => <option key={value}>{value}</option>)}
    </select>
    <select aria-label="Học kỳ" value={half} onChange={event => { setHalf(event.target.value); resetPage(); }}>
      <option value="">Học kỳ</option>
      <option value="I">Học kỳ I</option>
      <option value="II">Học kỳ II</option>
    </select>
  </>;
}
