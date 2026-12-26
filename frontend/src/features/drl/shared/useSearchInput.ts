import { useLayoutEffect, useRef, useState } from 'react';

export function useSearchInput(value: string, reset: unknown, onSearch: (text: string) => boolean | void, minimum = 1) {
  const [input, setInput] = useState(value);
  const timer = useRef<number>(undefined);
  useLayoutEffect(() => {
    setInput(value);
    return () => window.clearTimeout(timer.current);
  }, [value, reset]);

  function submit(text = input) {
    window.clearTimeout(timer.current);
    if (onSearch(text.trim()) === false) setInput(value);
  }

  function change(text: string) {
    setInput(text);
    window.clearTimeout(timer.current);
    const keyword = text.trim();
    if (keyword === value || (keyword && keyword.length < minimum)) return;
    timer.current = window.setTimeout(() => submit(keyword), keyword ? 380 : 0);
  }
  return { input, change, submit };
}
