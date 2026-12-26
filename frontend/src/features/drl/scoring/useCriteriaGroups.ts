import { useEffect, useLayoutEffect, useState } from 'react';
import type { ScoreIssue } from './scoreModel';

export function useCriteriaGroups(errors: ScoreIssue[], busy: boolean, scope: 'personal' | 'class', initial: string[] = []) {
  const [closed, setClosed] = useState(() => new Set(initial));
  const [focus, setFocus] = useState<string>();
  useEffect(() => {
    if (!errors.length) return;
    setClosed(current => new Set([...current].filter(id => !errors.some(error => error.groupId === id))));
    const first = errors[0];
    const prefix = scope === 'class' ? 'class-' : '';
    setFocus(first.criterionId ? prefix+'score-'+first.criterionId : first.groupId ? prefix+'group-'+first.groupId : scope+'-total');
  }, [errors,scope]);
  useLayoutEffect(() => {
    if (!focus || busy) return;
    const target = document.getElementById(focus);
    target?.focus();
    target?.scrollIntoView({ block: 'center', inline: 'nearest' });
    setFocus(undefined);
  }, [focus, busy]);
  function toggle(id: string) {
    setClosed(current => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id); else next.add(id);
      return next;
    });
  }
  return {closed, setClosed, toggle};
}
