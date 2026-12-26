import { useEffect, useState } from 'react';
import { emptyFilters } from '../roster/selection';

type ClassOption = { classCode:string; className:string; facultyName:string } & (
  { classId:string; facultyId:string } | { classRoundId:string; facultyRoundId:string }
);
const alphabet = new Intl.Collator('vi', { numeric:true });

// A class can occur in several rounds. Use the IDs of the current search scope.
export function classOptions(classes:ClassOption[], faculty?:string) {
  const options:[string,string][][] = emptyFilters().map(()=>[]);
  const units = new Map<string,string>();
  const groups = new Map<string,string>();
  for (const c of classes) {
    const unit = 'facultyId' in c ? c.facultyId : c.facultyRoundId;
    const id = 'classId' in c ? c.classId : c.classRoundId;
    units.set(unit,c.facultyName);
    if (!faculty || faculty===unit)
      groups.set(id,c.className===c.classCode ? c.className : c.className+' · '+c.classCode);
  }
  options[1] = [...units];
  options[4] = [...groups];
  for (const choices of options) choices.sort((a,b)=>alphabet.compare(a[1],b[1]));
  return options;
}

export function useScoreSearch(initial='', active=true) {
  const [input,setInput] = useState(initial);
  const [keyword,setKeyword] = useState(initial.trim());
  const [searchPage,setSearchPage] = useState(0);
  const term = input.trim();
  useEffect(()=>{
    if (!active || term.length<2 || term===keyword) return;
    const timer = setTimeout(()=>setKeyword(term),380);
    return ()=>clearTimeout(timer);
  },[term,keyword,active]);

  function query(value:string) {
    setInput(value);
    if (term===value.trim()) return;
    setSearchPage(0);
    setKeyword('');
  }
  return { input, term, keyword, searchPage, setSearchPage, query, submit:()=>setKeyword(term) };
}
