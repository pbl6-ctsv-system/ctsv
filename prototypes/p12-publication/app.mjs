import {initial,STORE,rounds,students,dayTime,problems,safe as e,isPublished} from './data.mjs';
import {shell,publishList,detail,staffResults,studentPage,forbidden,publicationDialog,dialogFrame,resultDialog,versionsDialog,studentHistory,button,notice} from './views.mjs';
let s;try{s={...initial(),...JSON.parse(localStorage.getItem(STORE)??'null')};}catch{s=initial();}
const root=document.querySelector('#app'),modalRoot=document.querySelector('#modal-root');
let dialogKind='',busy=false,modalError='',stale=false,pdf=null,pdfPage=1,pdfScale=1,pdfEpoch=0,pdfTask=null,pdfRender=null,pdfKey='';
const store=()=>localStorage.setItem(STORE,JSON.stringify(s));
function route(){const hash=location.hash.slice(1);if(['publish-list','staff-results','detail','student'].includes(hash))s.view=hash;}
function render(){store();root.innerHTML=shell(s,!['staff','student'].includes(s.role)?forbidden(s):s.role==='student'?studentPage(s):s.view==='detail'?detail(s):s.view==='staff-results'?staffResults(s):publishList(s));}
function navigate(view){closeDialog();s.view=view;location.hash=view;render();document.querySelector('#main')?.focus({preventScroll:true});window.scrollTo({top:0});}
function toast(message){const box=document.querySelector('#toast');box.innerHTML=notice('Prototype',e(message));setTimeout(()=>box.replaceChildren(),4500);}
function show(html,kind){modalRoot.innerHTML=html;dialogKind=kind;const d=modalRoot.querySelector('dialog');d.addEventListener('cancel',event=>{event.preventDefault();if(!busy)closeDialog();});d.showModal();}
function stopPdf(){pdfEpoch++;pdfRender?.cancel();pdfRender=null;const task=pdfTask;pdfTask=null;pdf=null;task?.destroy().catch(()=>{});}
function closeDialog(){if(busy)return;stopPdf();modalRoot.querySelector('dialog')?.close();modalRoot.replaceChildren();dialogKind='';modalError='';stale=false;}
function publicationModal(){show(publicationDialog(s,{loading:busy,error:modalError,stale}),'publication');}
async function publish(){
 if(busy||s.role!=='staff'||s.published||s.unknown||problems(s).length)return;
 busy=true;modalError='';publicationModal();await new Promise(r=>setTimeout(r,900));
 busy=false;
 if(s.scenario==='stale'){modalError='Trạng thái bộ văn bản đã thay đổi sau khi bạn mở trang. Ghi chú của bạn vẫn được giữ; đọc lại trước khi xác nhận.';stale=true;publicationModal();return;}
 if(s.scenario==='publish-error'){modalError='Chưa ghi nhận được công bố. Kết quả và quyền hưởng chưa thay đổi. Bạn có thể thử lại sau khi hệ thống ổn định.';publicationModal();return;}
 s.published=true;s.commits++;s.publicationCode='DEMO-CB-2026-126';s.publishedAt=dayTime();s.portal=s.scenario==='portal-error'?'error':'pending';
 if(s.scenario==='lost-response'){s.unknown=true;closeDialog();render();return;}
 closeDialog();render();toast('Đã công bố trong dữ liệu mô phỏng. Chưa tự đánh dấu đợt hoàn tất.');
}
async function openPdf(key){
 closeDialog();pdfKey=key;pdfPage=1;pdfScale=1;const title=key==='bb'?'Biên bản xét MGHP':'Quyết định MGHP';
 show(dialogFrame(title,'Bản2 · Mô phỏng bản lưu tại CTSV',`<div class="pdf-toolbar"><div class="row">${button('←','pdf-prev','aria-label="Trang trước" disabled')}<label>Trang <input id="pdf-page" aria-label="Trang PDF" inputmode="numeric" type="number" min="1" value="1"></label><span id="pdf-count">/ …</span>${button('→','pdf-next','aria-label="Trang sau" disabled')}</div><div class="row">${button('−','pdf-minus','aria-label="Thu nhỏ PDF"')}<span id="pdf-zoom">100%</span>${button('+','pdf-plus','aria-label="Phóng to PDF"')}${button('Tải PDF mô phỏng','pdf-download')}</div></div><p role="status" id="pdf-status">Đang mở PDF minh họa…</p><div class="pdf-stage"><canvas id="pdf-canvas" aria-label="Nội dung PDF mô phỏng"></canvas></div><div class="pdf-disclaimer">DỮ LIỆU GIẢ LẬP · PDF minh họa bố cục, không phải output CA đã ký thật. Ứng dụng chính sẽ đọc đúng file đã lưu từ P11.</div>`,button('Đóng','close-dialog'),true),'pdf');
 const epoch=++pdfEpoch;
 try{
  const lib=await import('/vendor/pdfjs/build/pdf.mjs');lib.GlobalWorkerOptions.workerSrc='/vendor/pdfjs/build/pdf.worker.mjs';
  if(epoch!==pdfEpoch)return;
  const task=lib.getDocument({url:'/fixtures/'+key+'.pdf',cMapUrl:'/vendor/pdfjs/cmaps/',cMapPacked:true,standardFontDataUrl:'/vendor/pdfjs/standard_fonts/',wasmUrl:'/vendor/pdfjs/wasm/',iccUrl:'/vendor/pdfjs/iccs/'});pdfTask=task;const loaded=await task.promise;
  if(epoch!==pdfEpoch){await task.destroy();return;}pdf=loaded;await drawPdf();
 }catch(error){if(epoch!==pdfEpoch)return;document.querySelector('#pdf-status').textContent='Chưa mở được PDF minh họa. Đóng rồi thử lại.';document.querySelector('#pdf-status').setAttribute('role','alert');}
}
async function drawPdf(){
 if(!pdf)return;const epoch=pdfEpoch,page=await pdf.getPage(pdfPage);if(epoch!==pdfEpoch)return;
 if(pdfRender){pdfRender.cancel();try{await pdfRender.promise;}catch{}}
 const canvas=document.querySelector('#pdf-canvas');if(!canvas)return;const viewport=page.getViewport({scale:pdfScale*1.25});canvas.width=viewport.width;canvas.height=viewport.height;
 pdfRender=page.render({canvasContext:canvas.getContext('2d'),viewport});try{await pdfRender.promise;}catch(error){if(error.name==='RenderingCancelledException')return;throw error;}
 if(epoch!==pdfEpoch)return;document.querySelector('#pdf-status').textContent='PDF minh họa · Trang '+pdfPage+' / '+pdf.numPages;
 document.querySelector('#pdf-count').textContent='/ '+pdf.numPages;document.querySelector('#pdf-page').value=pdfPage;document.querySelector('#pdf-page').max=pdf.numPages;
 document.querySelector('[data-action=pdf-prev]').disabled=pdfPage<=1;document.querySelector('[data-action=pdf-next]').disabled=pdfPage>=pdf.numPages;document.querySelector('#pdf-zoom').textContent=Math.round(pdfScale*100)+'%';
}
function download(key){const a=document.createElement('a');a.href='/fixtures/'+key+'.pdf';a.download='DEMO_P12_'+key+'_MINH_HOA.pdf';a.click();}
function publishedResultRound(id){return rounds.find(r=>isPublished(s,r)&&r.semester===s.semester&&(!s.roundFilter||r.id===s.roundFilter)&&(r.id==='round-current'?students.some(x=>x.id===id):r.id==='round-old'?id==='sv-yen':id==='sv-linh'))??rounds[0];}
document.addEventListener('click',async event=>{
 const target=event.target.closest('[data-action]');if(!target||target.disabled)return;event.preventDefault();const action=target.dataset.action;
 switch(action){
 case 'reset':s=initial();closeDialog();navigate('publish-list');break;
 case 'nav-publish':navigate('publish-list');break;case 'nav-results':navigate('staff-results');break;case 'nav-student':navigate('student');break;
 case 'back-list':navigate('publish-list');break;
 case 'open-round':s.selected=target.dataset.id;s.tab='documents';s.search='';navigate('detail');break;
 case 'detail-tab':s.tab=target.dataset.tab;s.search='';render();break;
 case 'refresh-list':render();toast('Đã đọc lại danh sách mô phỏng.');break;
 case 'clear-filters':s.roundFilter='';s.status='all';render();break;
 case 'clear-search':s.search='';s.policyFilter='';render();break;
 case 'prepare-publication':if(s.role!=='staff'||problems(s).length||s.published)return;publicationModal();break;
 case 'confirm-publication':await publish();break;
 case 'reload-publication':stale=false;modalError='';s.scenario='normal';publicationModal();store();break;
 case 'check-publication':s.unknown=false;render();toast('Đã tìm thấy công bố đã ghi nhận. Không tạo công bố hoặc quyền hưởng lần hai.');break;
 case 'refresh-publication':render();toast(s.portal==='ready'?'Portal đã cập nhật đúng bản công bố.':'Công bố đã ghi nhận; Portal vẫn đang cập nhật. Không gửi công bố lại.');break;
 case 'simulate-sync':s.portal='ready';render();toast('Đã mô phỏng worker cập nhật Portal; không phải thao tác nghiệp vụ của chuyên viên.');break;
 case 'view-pdf':await openPdf(target.dataset.doc);break;
 case 'download-pdf':download(target.dataset.doc);toast('Đã tải PDF minh họa, không phải bản ký thật.');break;
 case 'pdf-download':download(pdfKey);break;
 case 'pdf-next':if(pdf&&pdfPage<pdf.numPages){pdfPage++;await drawPdf();}break;
 case 'pdf-prev':if(pdf&&pdfPage>1){pdfPage--;await drawPdf();}break;
 case 'pdf-minus':pdfScale=Math.max(.5,pdfScale-.25);await drawPdf();break;
 case 'pdf-plus':pdfScale=Math.min(2,pdfScale+.25);await drawPdf();break;
 case 'version-history':show(versionsDialog(),'versions');break;
 case 'result-detail':show(resultDialog(s,target.dataset.id),'result');break;
 case 'published-result-detail':s.selected=publishedResultRound(target.dataset.id).id;show(resultDialog(s,target.dataset.id,true),'result');break;
 case 'student-detail':show(resultDialog(s,s.studentId,true,true),'result');break;
 case 'student-history':show(studentHistory(s),'history');break;
 case 'reload-student':if(s.scenario==='student-error')s.scenario='normal';render();toast('Đã đọc lại kết quả mô phỏng của tài khoản hiện tại.');break;
 case 'close-dialog':closeDialog();break;
 }
});
document.addEventListener('change',async event=>{
 const t=event.target;switch(t.id){
 case 'demo-role':closeDialog();s.role=t.value;navigate(s.role==='student'?'student':'publish-list');break;
 case 'demo-scenario':closeDialog();s.scenario=t.value;s.unknown=false;if(['student-empty','student-error','identity'].includes(t.value)){s.role='student';navigate('student');}else{s.role='staff';s.selected='round-current';s.tab='documents';s.semester='2026-1';s.roundFilter='';if(!['portal-error'].includes(t.value)){s.published=false;s.portal='pending';s.commits=0;s.publishedAt=null;s.publicationCode=null;}navigate('detail');}break;
 case 'semester':s.semester=t.value;s.roundFilter='';render();break;
 case 'round-filter':s.roundFilter=t.value;render();break;
 case 'status-filter':s.status=t.value;render();break;
 case 'policy-filter':s.policyFilter=t.value;render();break;
 case 'student-semester':s.studentSemester=t.value;render();break;
 case 'pdf-page':if(pdf){pdfPage=Math.max(1,Math.min(pdf.numPages,Number(t.value)||1));await drawPdf();}break;
 }
});
document.addEventListener('input',event=>{const t=event.target;if(t.id==='publication-note'){s.publicNote=t.value;store();}if(t.id==='result-search'){s.search=t.value;const at=t.selectionStart;render();const next=document.querySelector('#result-search');next.focus();next.setSelectionRange(at,at);}});
window.addEventListener('hashchange',()=>{route();render();});
window.addEventListener('beforeunload',store);
window.__p12Prototype={getState:()=>structuredClone(s),mode:'SIMULATION_ONLY'};
route();render();
