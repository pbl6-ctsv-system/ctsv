import {useContext,useEffect,useLayoutEffect,useRef,useState,type CSSProperties,type MouseEvent} from 'react';
import type {navigationSections} from './modules.mjs';
import {Icon} from '../../shared/ui/Icon';
import {SidebarCollapsedContext} from './SidebarState';
import styles from './Navbar.module.css';
type Section=ReturnType<typeof navigationSections>[number];
const symbols={home:'home',mghp:'book',shcn:'users',scholarships:'book',foundation:'grid',admin:'shield',notifications:'bell',drl:'check'} as const;
// These menus open only on request, including after login, reload and permission rechecks.
const manualSections=new Set(['mghp','scholarships']);
export function Navbar({sections,path,onNavigate}:{sections:Section[];path:string;onNavigate:(path:string)=>void}){
 const collapsed=useContext(SidebarCollapsedContext),nav=useRef<HTMLElement>(null),panel=useRef<HTMLDivElement>(null);
 const [flyout,setFlyout]=useState<{id:string;left:number;top:number;gap:number}|null>(null);
 const menuKey=JSON.stringify(sections);
 const closeTimer=useRef<ReturnType<typeof setTimeout>|null>(null),focusFirst=useRef(false);
 const [opened,setOpened]=useState<Set<string>>(()=>new Set(sections.filter(s=>s.kind==='dropdown'&&!manualSections.has(s.id)&&(s.id==='admin'||s.groups.some(g=>g.items.some(e=>e.path===path)))).map(s=>s.id)));
 const initialized=useRef(false);
 useEffect(()=>{if(!initialized.current&&sections.some(s=>s.kind==='dropdown')){initialized.current=true;setOpened(old=>new Set([...old,...sections.filter(s=>s.kind==='dropdown'&&s.id==='admin').map(s=>s.id)]));}},[sections]);
 useEffect(()=>{const active=sections.find(s=>s.kind==='dropdown'&&!manualSections.has(s.id)&&s.groups.some(g=>g.items.some(e=>e.path===path)));if(active)setOpened(old=>old.has(active.id)?old:new Set([...old,active.id]));},[path,sections]);
 function cancelClose(){if(closeTimer.current!==null){clearTimeout(closeTimer.current);closeTimer.current=null;}}
 function close(){cancelClose();focusFirst.current=false;setFlyout(null);}
 function show(id:string,button:HTMLButtonElement,focus=false){
  cancelClose();focusFirst.current=focus;
  const rect=button.getBoundingClientRect(),edge=button.closest('aside')?.getBoundingClientRect().right??rect.right;
  setFlyout({id,left:edge+8,gap:edge+9-rect.right,top:Math.max(8,Math.min(rect.top,window.innerHeight-120))});
 }
 function leave(){cancelClose();closeTimer.current=setTimeout(()=>{closeTimer.current=null;if(!panel.current?.contains(document.activeElement))setFlyout(null);},160);}
 useEffect(()=>{close();},[collapsed,path,menuKey]);
 useEffect(()=>()=>cancelClose(),[]);
 useLayoutEffect(()=>{
  if(!flyout||!panel.current)return;
  const top=Math.max(8,Math.min(flyout.top,window.innerHeight-panel.current.offsetHeight-8));
  if(top!==flyout.top)setFlyout({...flyout,top});
  if(focusFirst.current){focusFirst.current=false;panel.current.querySelector<HTMLAnchorElement>('a')?.focus();}
 },[flyout]);
 useEffect(()=>{
  if(!flyout)return;
  function outside(e:PointerEvent){if(e.target instanceof Node&&!nav.current?.contains(e.target))close();}
  function scrolled(e:Event){if(e.target instanceof Node&&panel.current?.contains(e.target))return;close();}
  window.addEventListener('pointerdown',outside);window.addEventListener('resize',close);window.addEventListener('scroll',scrolled,true);
  return()=>{window.removeEventListener('pointerdown',outside);window.removeEventListener('resize',close);window.removeEventListener('scroll',scrolled,true);};
 },[flyout]);
 function follow(e:MouseEvent<HTMLAnchorElement>,next:string){if(e.defaultPrevented||e.button!==0||e.ctrlKey||e.metaKey||e.shiftKey||e.altKey)return;e.preventDefault();close();onNavigate(next);document.getElementById('ctsv-main')?.focus();}
 return <nav ref={nav} className={styles.nav} data-collapsed={collapsed} aria-label="Chức năng CTSV">{sections.map(section=>{
  const icon=<Icon name={symbols[section.id as keyof typeof symbols]??'file'}/>;
  if(section.kind==='link')return <a className={styles.mainLink} data-nav-main key={section.id} href={section.path} title={section.label} aria-current={section.path===path?'page':undefined} onClick={e=>follow(e,section.path)}>{icon}<span data-nav-label>{section.id==='home'?'Tổng quan':section.label}</span></a>;
  if(section.kind==='disabled')return <span className={styles.unavailable} key={section.id} aria-disabled="true" title={section.label+' — Chưa triển khai'}>{icon}<span data-nav-label>{section.label}<small>Chưa triển khai</small></span></span>;
  const floating=collapsed&&flyout?.id===section.id,open=collapsed?floating:opened.has(section.id),active=section.groups.some(g=>g.items.some(e=>e.path===path));
  const groups=section.id==='mghp'?[{id:'mghp-functions',label:'',items:section.groups.flatMap(g=>g.items)}]:section.groups;
  return <div className={styles.section} key={section.id} onMouseLeave={()=>{if(collapsed)leave();}} onBlur={e=>{if(collapsed&&!e.currentTarget.contains(e.relatedTarget))close();}} onKeyDown={e=>{if(collapsed&&open&&e.key==='Escape'){e.preventDefault();close();e.currentTarget.querySelector<HTMLButtonElement>('button')?.focus();}}}>
   <button className={styles.groupButton} data-nav-group title={collapsed?undefined:section.label} aria-label={section.label} data-active={active} aria-expanded={open} aria-controls={collapsed&&!floating?undefined:'nav-panel-'+section.id} onMouseEnter={e=>{if(collapsed)show(section.id,e.currentTarget);}} onKeyDown={e=>{if(collapsed&&(e.key==='ArrowRight'||e.key==='ArrowDown')){e.preventDefault();show(section.id,e.currentTarget,true);}}} onClick={e=>{if(collapsed){floating?close():show(section.id,e.currentTarget);return;}setOpened(old=>{const next=new Set(old);next.has(section.id)?next.delete(section.id):next.add(section.id);return next;});}}>{icon}<span data-nav-label>{section.label}</span><Icon name="chevron" className={styles.chevron}/></button>
   {(!collapsed||floating)&&<div ref={floating?panel:undefined} className={floating?styles.flyout:styles.subnav} id={'nav-panel-'+section.id} hidden={!open} data-nav-children={collapsed?undefined:true} role={floating?'region':undefined} aria-labelledby={floating?'nav-title-'+section.id:undefined} style={floating?{left:flyout.left,top:flyout.top,'--nav-flyout-gap':flyout.gap+'px'} as CSSProperties:undefined} onMouseEnter={cancelClose} onFocus={cancelClose}>
    {floating&&<strong className={styles.flyoutTitle} id={'nav-title-'+section.id}>{section.label}</strong>}
    <div className={floating?styles.flyoutBody:undefined}>{groups.map(g=><div key={g.id} className={styles.group}>{groups.length>1&&<span className={styles.groupLabel}>{g.label}</span>}{g.items.map(item=><a key={item.id} href={item.path} aria-current={item.path===path?'page':undefined} onClick={e=>follow(e,item.path)}>{item.label}</a>)}</div>)}</div>
   </div>}
  </div>;
 })}</nav>;
}
