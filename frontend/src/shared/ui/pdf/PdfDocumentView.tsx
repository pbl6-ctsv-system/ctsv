import {useEffect,useRef,useState} from 'react';
import type {PointerEvent as ReactPointerEvent} from 'react';
import * as pdfjs from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import {errorMessage} from '../../api/error-message';
import {readPdfBytes,pdfErrorText} from './pdf-source.mjs';
import {pdfDocumentOptions} from './pdf-options.mjs';
import {geometryFromPixels,pixelsFromGeometry,keyboardSelectionRect,initialPdfPage,pdfPageIsSelectable} from './geometry.mjs';
import type {PdfViewerProps} from './types';
import styles from './PdfViewer.module.css';
import {ContinuousPdfPages} from './ContinuousPdfPages';

pdfjs.GlobalWorkerOptions.workerSrc=workerUrl;
type Rect={x:number;y:number;width:number;height:number};
type Drag={start:{x:number;y:number};base:Rect|null;mode:'draw'|'move'|'resize'};

export default function PdfDocumentView({client,fileId,title,fileName,selectable=false,selection=null,onSelectionChange,initialPage,maxSelectionPage,onPageChange,expectedSha256,onReady,continuous=false,compact=false,fillContainer=false,showDownload=true,reading}:PdfViewerProps){
 const container=useRef<HTMLElement>(null),canvas=useRef<HTMLCanvasElement>(null);
 const [document,setDocument]=useState<{id:string;pdf:pdfjs.PDFDocumentProxy}|null>(null);
 const [page,setPage]=useState(1),[localZoom,setLocalZoom]=useState(1),[rotation,setRotation]=useState(0),[width,setWidth]=useState(600);
 const [view,setView]=useState<{key:string;viewport:pdfjs.PageViewport}|null>(null);
 const [continuousKey,setContinuousKey]=useState(''),flow=continuous&&!selectable;
 const layout = flow && fillContainer ? reading : undefined;
 const [readingPage,setReadingPage] = useState(1);
 function trackPosition(area: HTMLDivElement) {
  if (!layout) return;
  layout.onScroll?.(area.scrollTop);
  if (!pdf || pdf.numPages < 2) return;
  const midpoint = area.getBoundingClientRect().top + area.clientHeight / 2;
  const pages = area.querySelectorAll<HTMLCanvasElement>('canvas[data-rendered-page]');
  const current = Array.from(pages).find(item => item.getBoundingClientRect().bottom >= midpoint);
  setReadingPage(Number(current?.dataset.renderedPage ?? pdf.numPages));
 }
 function jumpToPage(number: number) {
  const area = scroll.current;
  const target = area?.querySelector('canvas[data-rendered-page="'+number+'"]');
  if (area && target) area.scrollTop += target.getBoundingClientRect().top - area.getBoundingClientRect().top;
 }
 const restored = useRef<string | undefined>(undefined);
 const scroll = useRef<HTMLDivElement>(null);
 const [height,setHeight] = useState(0);
 const zoom = layout?.view.zoom ?? localZoom;
 function changeZoom(delta:number) {
  const value=Math.min(2,Math.max(.5,zoom+delta));
  if(layout)layout.change({...layout.view,zoom:value});
  else setLocalZoom(value);
 }
 const [rect,setRect]=useState<Rect|null>(null),[choosing,setChoosing]=useState(false),[error,setError]=useState<{id:string;message:string}|null>(null),[retry,setRetry]=useState(0),[selectionError,setSelectionError]=useState('');
 const bytes=useRef<{id:string;data:Uint8Array}|null>(null),drag=useRef<Drag|null>(null),rectRef=useRef<Rect|null>(null);
 const onSelectionRef=useRef(onSelectionChange);onSelectionRef.current=onSelectionChange;
 const onPageRef=useRef(onPageChange);onPageRef.current=onPageChange;
 const onReadyRef=useRef(onReady);onReadyRef.current=onReady;
 const renderTask=useRef<pdfjs.RenderTask|null>(null);
 const pdf=document?.id===fileId?document.pdf:null;
 const renderKey=[fileId,expectedSha256??'',page,width,height,layout?.view.fit,zoom,rotation,retry].join(':');
 const latestRenderKey=useRef(renderKey);latestRenderKey.current=renderKey;
 const ready=!!pdf&&(flow?continuousKey===renderKey:view?.key===renderKey),viewport=!flow&&ready?view!.viewport:null;
 // Retain the page box while repainting. Collapsing it removes a parent's scrollbar,
 // changes the observed width and can start an endless resize/render feedback loop.
 const layoutViewport=pdf&&!flow?view?.viewport:null;
 const message=error?.id===fileId?error.message:'';
 const canSelect=selectable&&!!onSelectionChange&&pdfPageIsSelectable(page,maxSelectionPage);

 useEffect(()=>{
  const el=layout?scroll.current:container.current;if(!el)return;
  const observer=new ResizeObserver(([entry])=>{
   setWidth(Math.max(160,entry.contentRect.width-(layout?0:24)));
   if(layout)setHeight(Math.max(1,entry.contentRect.height));
  });
  observer.observe(el);return()=>observer.disconnect();
 },[!!layout]);
 useEffect(()=>{
  let live=true;const abort=new AbortController();let task:pdfjs.PDFDocumentLoadingTask|undefined;
  setDocument(null);setView(null);setError(null);setRect(null);setChoosing(false);setSelectionError('');
  rectRef.current=null;drag.current=null;bytes.current=null;onSelectionRef.current?.(null);
  if(canvas.current){delete canvas.current.dataset.renderedPage;delete canvas.current.dataset.renderedFile;}
  void (async()=>{
   const data=await readPdfBytes(client,fileId,abort.signal,expectedSha256);if(!live)return;
   // PDF.js transfers its input buffer to the worker; retain a separate copy for download.
   bytes.current={id:fileId,data:data.slice()};
   const resources=new URL(import.meta.env.BASE_URL+'pdfjs/'+pdfjs.version+'/',window.location.origin).href;
   task=pdfjs.getDocument(pdfDocumentOptions(data,resources));const loaded=await task.promise;
   if(!live)return;
   const first=initialPdfPage(initialPage,loaded.numPages);
   if(initialPage!==undefined){setPage(first);onPageRef.current?.(first);}else setPage(previous=>Math.max(1,Math.min(previous,loaded.numPages)));
   setDocument({id:fileId,pdf:loaded});
  })().catch(e=>{if(live){bytes.current=null;setError({id:fileId,message:pdfErrorText(e)??errorMessage(e)});}});
  return()=>{live=false;abort.abort();renderTask.current?.cancel();void task?.destroy().catch(()=>{});};
 },[client,fileId,retry,initialPage,expectedSha256]);
 useEffect(()=>{
  if(flow||!pdf||!canvas.current)return;
  let live=true;let task:pdfjs.RenderTask|undefined;
  const previous=renderTask.current;previous?.cancel();
  delete canvas.current.dataset.renderedPage;delete canvas.current.dataset.renderedFile;
  void (async()=>{
   // Wait for cancellation before reusing this canvas (StrictMode, rapid page/zoom/file changes).
   await previous?.promise.catch(()=>{});if(!live)return;
   const p=await pdf.getPage(page);if(!live)return;
   const angle=(p.rotate+rotation)%360,base=p.getViewport({scale:1,rotation:angle});
   const v=p.getViewport({scale:Math.min(width/base.width,1.5)*zoom,rotation:angle});
   const el=canvas.current!;const dpr=Math.min(window.devicePixelRatio||1,2);
   el.width=Math.round(v.width*dpr);el.height=Math.round(v.height*dpr);el.style.width=v.width+'px';el.style.height=v.height+'px';
   task=p.render({canvas:el,canvasContext:el.getContext('2d')!,viewport:v,transform:dpr===1?undefined:[dpr,0,0,dpr,0,0]});renderTask.current=task;
   await task.promise;if(!live||latestRenderKey.current!==renderKey)return;
   el.dataset.renderedPage=String(page);el.dataset.renderedFile=fileId;setView({key:renderKey,viewport:v});onReadyRef.current?.();
  })().catch(e=>{if(live&&e?.name!=='RenderingCancelledException')setError({id:fileId,message:'Không hiển thị được trang PDF. Vui lòng thử mở lại.'});});
  return()=>{live=false;task?.cancel();};
 },[pdf,fileId,page,width,zoom,rotation,renderKey,flow]);
 useEffect(()=>{
  const next=selection&&selection.page===page&&viewport?pixelsFromGeometry(viewport,selection):null;
  rectRef.current=next;setRect(next);
 },[selection,viewport,page,canSelect]);
 // A caller may temporarily disable controls while submitting. It owns the selected value;
 // clearing it here would close its confirmation dialog before an HTTP error can be handled.
 useEffect(()=>{if(!canSelect){setChoosing(false);drag.current=null;}},[canSelect]);

 function changePage(next:number){onSelectionRef.current?.(null);onPageRef.current?.(next);setRect(null);rectRef.current=null;setPage(next);setError(null);setSelectionError('');}
 function point(e:ReactPointerEvent<SVGSVGElement>){
  const b=e.currentTarget.getBoundingClientRect();
  return {x:Math.max(0,Math.min(viewport!.width,(e.clientX-b.left)*viewport!.width/b.width)),y:Math.max(0,Math.min(viewport!.height,(e.clientY-b.top)*viewport!.height/b.height))};
 }
 function updateRect(next:Rect|null){rectRef.current=next;setRect(next);}
 function down(e:ReactPointerEvent<SVGSVGElement>){
  if(!choosing||!canSelect||!viewport||e.button!==0)return;
  e.preventDefault();e.currentTarget.setPointerCapture(e.pointerId);
  const mode=(e.target as Element).getAttribute('data-mode');
  drag.current={start:point(e),base:rectRef.current,mode:mode==='move'?'move':mode==='resize'?'resize':'draw'};
  if(drag.current.mode==='draw'){updateRect(null);onSelectionRef.current?.(null);}setSelectionError('');
 }
 function move(e:ReactPointerEvent<SVGSVGElement>){
  const d=drag.current;if(!d||!viewport)return;
  const p=point(e),dx=p.x-d.start.x,dy=p.y-d.start.y,b=d.base;
  if(d.mode==='move'&&b)updateRect({...b,x:Math.max(0,Math.min(viewport.width-b.width,b.x+dx)),y:Math.max(0,Math.min(viewport.height-b.height,b.y+dy))});
  else if(d.mode==='resize'&&b)updateRect({...b,width:Math.max(8,Math.min(viewport.width-b.x,b.width+dx)),height:Math.max(8,Math.min(viewport.height-b.y,b.height+dy))});
  else updateRect({x:Math.min(p.x,d.start.x),y:Math.min(p.y,d.start.y),width:Math.abs(dx),height:Math.abs(dy)});
 }
 function finish(e:ReactPointerEvent<SVGSVGElement>){
  if(!drag.current||!viewport)return;move(e);drag.current=null;
  if(rectRef.current)try{onSelectionRef.current?.(geometryFromPixels(viewport,page,rectRef.current));}
  catch(e){updateRect(null);onSelectionRef.current?.(null);setSelectionError((e as Error).message);}
 }
 function download(){
  if(!pdf||bytes.current?.id!==fileId)return;
  const url=URL.createObjectURL(new Blob([bytes.current.data.slice().buffer],{type:'application/pdf'}));
  const a=window.document.createElement('a');a.href=url;a.download=fileName||title.replace(/\.pdf$/i,'')+'.pdf';a.click();
  setTimeout(()=>URL.revokeObjectURL(url),30000);
 }
 function selectWithKeyboard(){
  if(!viewport)return;
  try{onSelectionRef.current?.(geometryFromPixels(viewport,page,keyboardSelectionRect(viewport)));setSelectionError('');}
  catch(e){onSelectionRef.current?.(null);setSelectionError((e as Error).message);}
 }

 return <section className={styles.viewer+(fillContainer?' '+styles.fillContainer:'')} aria-label="PDF đang xem" aria-busy={!ready&&!message} ref={container}>
  {!compact&&<strong className={styles.title}>{title}</strong>}
  <div className={styles.toolbar+(layout?' '+styles.reading:'')}>
   {layout?.tools}
   {flow ? layout ? pdf && pdf.numPages > 1 && <label className={styles.row}>
     <select aria-label="Trang PDF" disabled={!ready} value={readingPage} onChange={e=>jumpToPage(Number(e.target.value))}>
      {Array.from({length:pdf.numPages},(_,index)=><option key={index} value={index+1}>{index+1}</option>)}
     </select> / {pdf.numPages}
    </label> : <span aria-label="Số trang PDF">{pdf?.numPages??'…'} trang</span> :<div className={styles.row}>
    <button type="button" disabled={!ready||page<=1} onClick={()=>changePage(page-1)} aria-label="Trang PDF trước">←</button>
    <label className={styles.pageInput}>Trang <input aria-label="Trang PDF" type="number" min={1} max={pdf?.numPages??1} disabled={!ready} value={page} onChange={e=>{const n=Number(e.target.value);if(Number.isInteger(n)&&n>=1&&pdf&&n<=pdf.numPages)changePage(n);}}/> / {pdf?.numPages??'…'}</label>
    <button type="button" disabled={!ready||page>=(pdf?.numPages??1)} onClick={()=>changePage(page+1)} aria-label="Trang PDF sau">→</button>
   </div>}
   <div className={styles.row}>
    <button type="button" disabled={!ready||zoom<=.5} onClick={()=>changeZoom(-.25)} aria-label="Thu nhỏ PDF">−</button><span>{Math.round(zoom*100)}%</span>
    <button type="button" disabled={!ready||zoom>=2} onClick={()=>changeZoom(.25)} aria-label="Phóng to PDF">+</button>
    {layout&&<select aria-label="Chế độ xem PDF" value={layout.view.fit} onChange={e=>layout.change({
      fit:e.target.value as typeof layout.view.fit,zoom:1
    })}>
      <option value="auto">Tự động</option><option value="page">Vừa trang</option><option value="width">Vừa chiều rộng</option>
    </select>}
    <button type="button" disabled={!ready} onClick={()=>setRotation(v=>(v+90)%360)} aria-label="Xoay trang" title="Xoay trang">{layout?'↻':'Xoay trang'}</button>
    {showDownload&&<button type="button" disabled={!pdf||bytes.current?.id!==fileId} onClick={download}>Tải PDF đang xem</button>}
   </div>
  </div>
  {canSelect&&<div className={styles.choose}>
   <button type="button" className={choosing?styles.primary:undefined} disabled={!ready} onClick={()=>{setChoosing(v=>!v);setSelectionError('');}} aria-pressed={choosing}>Chọn vị trí ký</button>
   <span>{selection?'Đã chọn vùng ký ở trang '+selection.page+'. Kéo khung để di chuyển; kéo góc để đổi kích thước.':choosing?'Giữ chuột hoặc chạm và kéo trên trang để tạo vùng ký.':'Chọn đúng trang, sau đó chọn vị trí ký.'}</span>
  </div>}
  {selectionError&&<p className={styles.error} role="alert">{selectionError}</p>}
  {message?<div className={styles.error} role="alert"><p>Không mở được PDF: {message}</p><button type="button" onClick={()=>setRetry(v=>v+1)}>Thử mở lại PDF</button></div>:!ready&&<p className={layout?styles.progress:styles.loading} role="status">{pdf?'Đang hiển thị trang PDF…':'Đang mở PDF lưu tại CTSV…'}</p>}
  <div onScroll={layout ? e=>{if(ready) trackPosition(e.currentTarget);} : undefined} ref={scroll} className={styles.scroll+(layout?' '+styles.bounded:'')} tabIndex={0} role="region" aria-label="Nội dung PDF, có thể cuộn">
   {flow?pdf&&!message&&<ContinuousPdfPages key={fileId} pdf={pdf} fileId={fileId} width={width} height={height} fit={layout?.view.fit} zoom={zoom} rotation={rotation} renderKey={renderKey} onComplete={()=>{if(latestRenderKey.current!==renderKey)return;if(layout && scroll.current && restored.current!==fileId){
      scroll.current.scrollTop=layout.initialScroll ?? 0;
      restored.current=fileId;
      trackPosition(scroll.current);
    }
    setContinuousKey(renderKey);onReadyRef.current?.();}} onFailure={()=>{if(latestRenderKey.current===renderKey)setError({id:fileId,message:'Không hiển thị được trang PDF. Vui lòng thử mở lại.'});}}/>:<div className={styles.paper} style={layoutViewport?{width:layoutViewport.width,height:layoutViewport.height}:undefined}>
    <canvas ref={canvas} hidden={!ready||!!message} aria-label={'Nội dung PDF trang '+page}/>
    {canSelect&&viewport&&!message&&<svg className={styles.overlay} style={{pointerEvents:choosing?'auto':'none',touchAction:choosing?'none':'auto'}} width={viewport.width} height={viewport.height} viewBox={`0 0 ${viewport.width} ${viewport.height}`} onPointerDown={down} onPointerMove={move} onPointerUp={finish} onPointerCancel={()=>{drag.current=null;updateRect(null);onSelectionRef.current?.(null);}} aria-label="Vùng chọn vị trí ký" role="img">
     {rect&&<g><rect data-mode="move" x={rect.x} y={rect.y} width={rect.width} height={rect.height} className={styles.signatureRect}/><text x={rect.x+8} y={rect.y+20} className={styles.signatureText}>Vị trí chữ ký</text><rect data-mode="resize" x={rect.x+rect.width-10} y={rect.y+rect.height-10} width={14} height={14} className={styles.handle}/></g>}
    </svg>}
   </div>}
  </div>
  {choosing&&canSelect&&viewport&&<button type="button" className={styles.keyboard} onClick={selectWithKeyboard}>Chọn vùng ký bằng bàn phím ở cuối trang</button>}
  {!compact&&<p className={styles.hint}>{fileName||title} · PDF từ kho CTSV.{canSelect?' Vùng chọn chỉ là xem trước, chưa thay đổi tài liệu.':''}</p>}
 </section>;
}
