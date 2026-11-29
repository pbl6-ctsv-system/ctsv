const steps=[...document.querySelectorAll('article')].map(article=>({
 number:Number(article.id.replace('step-','')),title:article.querySelector('h3').textContent,
 action:article.querySelector('.step p').textContent,file:article.querySelector('img').getAttribute('src')
}));
const viewer=document.querySelector('#step-viewer'),image=document.querySelector('#review-image'),stage=document.querySelector('#review-stage'),select=document.querySelector('#review-step'),prev=document.querySelector('#review-prev'),next=document.querySelector('#review-next'),zoom=document.querySelector('#review-zoom');
let index=0;
function selectedFromHash(){const match=/^#anh-(\d+)$/.exec(location.hash);return match?steps.findIndex(s=>s.number===Number(match[1])):-1;}
function show(at,{scroll=false,updateHash=true}={}){
 index=Math.max(0,Math.min(steps.length-1,at));const step=steps[index];if(!step)return;
 select.value=String(index);prev.disabled=index===0;next.disabled=index===steps.length-1;
 document.querySelector('#review-counter').textContent=(index+1)+' / '+steps.length;
 document.querySelector('#review-title').textContent=String(step.number).padStart(2,'0')+' · '+step.title;
 document.querySelector('#review-action').textContent=step.action;
 document.querySelector('#review-error').hidden=true;image.hidden=false;image.alt='Bước '+step.number+' — '+step.title;image.src=step.file;
 document.querySelector('#review-original').href=step.file;stage.scrollTop=0;stage.scrollLeft=0;
 if(updateHash)history.replaceState(null,'','#anh-'+String(step.number).padStart(2,'0'));
 if(scroll)viewer.scrollIntoView({block:'start'});
}
prev.addEventListener('click',()=>show(index-1));next.addEventListener('click',()=>show(index+1));select.addEventListener('change',()=>show(Number(select.value)));
zoom.addEventListener('click',()=>{const enlarged=zoom.getAttribute('aria-pressed')!=='true';zoom.setAttribute('aria-pressed',String(enlarged));zoom.textContent=enlarged?'Thu gọn ảnh':'Phóng to ảnh';stage.classList.toggle('enlarged',enlarged);});
image.addEventListener('error',()=>{image.hidden=true;document.querySelector('#review-error').hidden=false;});
document.addEventListener('click',event=>{const link=event.target.closest('a[data-review-step]');if(!link||event.ctrlKey||event.metaKey||event.shiftKey||event.altKey)return;const at=steps.findIndex(s=>s.file===link.getAttribute('href'));if(at<0)return;event.preventDefault();show(at,{scroll:true});});
document.addEventListener('keydown',event=>{if(event.altKey||event.ctrlKey||event.metaKey||event.shiftKey||event.target.closest('select,input,textarea,[contenteditable=true]'))return;if(event.key==='ArrowLeft'||event.key==='ArrowRight'){event.preventDefault();show(index+(event.key==='ArrowRight'?1:-1));}});
window.addEventListener('hashchange',()=>{const at=selectedFromHash();if(at>=0)show(at,{scroll:true,updateHash:false});});
const requested=selectedFromHash();show(requested>=0?requested:0,{scroll:requested>=0});
