import {useLayoutEffect,type RefObject} from 'react';

/** dvh alone can exceed the visible viewport when the content uses CSS zoom. */
export function useHocBongDialogBounds(root:RefObject<HTMLElement|null>,active=true){
 useLayoutEffect(()=>{
  const container=root.current;if(!active||!container)return;
  const fit=()=>{
   const dialog=container instanceof HTMLDialogElement?container:container.querySelector('dialog');
   if(!dialog?.open||!dialog.offsetWidth)return;
   const scale=dialog.getBoundingClientRect().width/dialog.offsetWidth;
   dialog.style.setProperty('--hb-dialog-vh',window.innerHeight/scale+'px');
   dialog.style.setProperty('--hb-dialog-vw',window.innerWidth/scale+'px');
  };
  fit();const resize=new ResizeObserver(fit);resize.observe(document.body);
  const mutation=new MutationObserver(fit);mutation.observe(container,{subtree:true,attributes:true,attributeFilter:['open']});
  window.addEventListener('resize',fit);
  return()=>{resize.disconnect();mutation.disconnect();window.removeEventListener('resize',fit);};
 },[root,active]);
}
