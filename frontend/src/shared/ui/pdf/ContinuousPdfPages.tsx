import {useEffect,useRef} from 'react';
import type {PDFDocumentProxy,RenderTask} from 'pdfjs-dist';
import styles from './PdfViewer.module.css';

export function ContinuousPdfPages({pdf,fileId,width,zoom,rotation,renderKey,onComplete,onFailure}:{pdf:PDFDocumentProxy;fileId:string;width:number;zoom:number;rotation:number;renderKey:string;onComplete:()=>void;onFailure:()=>void}){
 const canvases=useRef(new Map<number,HTMLCanvasElement>()),currentTask=useRef<RenderTask|null>(null);
 const callbacks=useRef({onComplete,onFailure});callbacks.current={onComplete,onFailure};
 useEffect(()=>{
  let live=true;const previous=currentTask.current;previous?.cancel();
  for(const element of canvases.current.values()){element.hidden=true;delete element.dataset.renderedPage;delete element.dataset.renderedFile;}
  void(async()=>{
   await previous?.promise.catch(()=>{});if(!live)return;
   // Keep one render task active at a time, including while zoom/rotation changes.
   for(let number=1;number<=pdf.numPages;number++){
    const page=await pdf.getPage(number);if(!live)return;const element=canvases.current.get(number);if(!element)return;
    const angle=(page.rotate+rotation)%360,base=page.getViewport({scale:1,rotation:angle}),viewport=page.getViewport({scale:Math.min(width/base.width,1.5)*zoom,rotation:angle});
    const dpr=Math.min(window.devicePixelRatio||1,2);element.width=Math.round(viewport.width*dpr);element.height=Math.round(viewport.height*dpr);element.style.width=viewport.width+'px';element.style.height=viewport.height+'px';
    // Retain each page's box on repaint to avoid scrollbar/ResizeObserver feedback.
    element.parentElement!.style.width=viewport.width+'px';element.parentElement!.style.height=viewport.height+'px';
    const task=page.render({canvas:element,canvasContext:element.getContext('2d')!,viewport,transform:dpr===1?undefined:[dpr,0,0,dpr,0,0]});currentTask.current=task;
    await task.promise;if(!live)return;element.dataset.renderedPage=String(number);element.dataset.renderedFile=fileId;element.hidden=false;
   }
   if(live)callbacks.current.onComplete();
  })().catch(error=>{if(live&&error?.name!=='RenderingCancelledException')callbacks.current.onFailure();});
  return()=>{live=false;currentTask.current?.cancel();};
 },[pdf,fileId,width,zoom,rotation,renderKey]);
 return <div className={styles.continuousPages}>{Array.from({length:pdf.numPages},(_,index)=><div className={styles.paper} key={index+1}><canvas hidden aria-label={'Nội dung PDF trang '+(index+1)} ref={element=>{if(element)canvases.current.set(index+1,element);else canvases.current.delete(index+1);}}/></div>)}</div>;
}
