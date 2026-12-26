import { DossierPdf } from './DossierPdf';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { type PdfReadingView, type PdfViewerProps } from '../../../shared/ui/pdf';
import reader from './DossierLayout.module.css';
import css from './DossierReader.module.css';

export type ReaderProps = {
  pdf?:PdfViewerProps; messages:ReactNode; isMinutes:boolean; busy:boolean; sidebar:ReactNode;
  fingerprint?:string; change:(minutes:boolean)=>void;
};

export function DossierReader({name,pdf,fingerprint,children,hidden}:{
  name:string; pdf?:PdfViewerProps; fingerprint?:string; children:ReactNode; hidden?:boolean;
}) {
  const views = useRef(new Map<string,{view:PdfReadingView;top:number}>());
  const content = useRef<HTMLElement>(null);
  useEffect(() => {
    const article = content.current;
    const workspace = article?.closest<HTMLElement>('[data-class-workspace]');
    if (!article || !workspace) return;
    // Give the header the first downward wheel movement, then let the PDF scroll normally.
    function revealReader(event: WheelEvent) {
      if (!workspace || event.ctrlKey || event.shiftKey || event.deltaY <= 0 || !event.cancelable
          || Math.abs(event.deltaX) > event.deltaY || window.matchMedia('(max-width: 760px)').matches) return;
      if (workspace.scrollHeight - workspace.clientHeight - workspace.scrollTop <= 1) return;
      event.preventDefault();
      const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? workspace.clientHeight : 1;
      workspace.scrollTop += event.deltaY * unit;
    }
    article.addEventListener('wheel', revealReader, { passive: false });
    return () => article.removeEventListener('wheel', revealReader);
  }, []);
  const [,redraw] = useState(0);
  const key = fingerprint ?? '';
  const saved = views.current.get(key) ?? {view:{fit:'page' as const,zoom:1},top:0};
  return <div className={css.reading} hidden={hidden}>
    <section className={reader.reader} aria-label={'Hồ sơ lớp '+name}>
      <aside className={reader.sidebar} aria-label="Thông tin ký số">{children}</aside>
      <article ref={content} className={reader.content} aria-label={pdf?.title}>
        {pdf && <DossierPdf {...pdf} key={key}
          reading={{view:saved.view,initialScroll:saved.top,change:view=>{views.current.set(key,{...saved,view});redraw(x=>x+1);},
            onScroll:top=>{saved.top=top;views.current.set(key,saved);}}}/>}
      </article>
    </section>
  </div>;
}
