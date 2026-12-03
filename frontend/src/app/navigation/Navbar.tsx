import {useEffect,useRef,useState,type MouseEvent} from 'react';
import type {navigationSections} from './modules.mjs';
import {Icon} from '../../shared/ui/Icon';
import styles from './Navbar.module.css';
type Section=ReturnType<typeof navigationSections>[number];
const symbols={home:'home',mghp:'book',shcn:'users',scholarships:'book',foundation:'grid',admin:'shield',notifications:'bell',drl:'check'} as const;
// These menus open only on request, including after login, reload and permission rechecks.
const manualSections=new Set(['mghp','scholarships']);
export function Navbar({sections,path,onNavigate}:{sections:Section[];path:string;onNavigate:(path:string)=>void}){
 const [opened,setOpened]=useState<Set<string>>(()=>new Set(sections.filter(s=>s.kind==='dropdown'&&!manualSections.has(s.id)&&(s.id==='admin'||s.groups.some(g=>g.items.some(e=>e.path===path)))).map(s=>s.id)));
 const initialized=useRef(false);
 useEffect(()=>{if(!initialized.current&&sections.some(s=>s.kind==='dropdown')){initialized.current=true;setOpened(old=>new Set([...old,...sections.filter(s=>s.kind==='dropdown'&&s.id==='admin').map(s=>s.id)]));}},[sections]);
 useEffect(()=>{const active=sections.find(s=>s.kind==='dropdown'&&!manualSections.has(s.id)&&s.groups.some(g=>g.items.some(e=>e.path===path)));if(active)setOpened(old=>old.has(active.id)?old:new Set([...old,active.id]));},[path,sections]);
 function follow(e:MouseEvent<HTMLAnchorElement>,next:string){if(e.defaultPrevented||e.button!==0||e.ctrlKey||e.metaKey||e.shiftKey||e.altKey)return;e.preventDefault();onNavigate(next);document.getElementById('ctsv-main')?.focus();}
 return <nav className={styles.nav} aria-label="Chức năng CTSV">{sections.map(section=>{
  const icon=<Icon name={symbols[section.id as keyof typeof symbols]??'file'}/>;
  if(section.kind==='link')return <a className={styles.mainLink} key={section.id} href={section.path} title={section.label} aria-current={section.path===path?'page':undefined} onClick={e=>follow(e,section.path)}>{icon}<span data-nav-label>{section.id==='home'?'Tổng quan':section.label}</span></a>;
  if(section.kind==='disabled')return <span className={styles.unavailable} key={section.id} aria-disabled="true" title={section.label+' — Chưa triển khai'}>{icon}<span data-nav-label>{section.label}<small>Chưa triển khai</small></span></span>;
  const open=opened.has(section.id),active=section.groups.some(g=>g.items.some(e=>e.path===path));
  const groups=section.id==='mghp'?[{id:'mghp-functions',label:'',items:section.groups.flatMap(g=>g.items)}]:section.groups;
  return <div className={styles.section} key={section.id}>
   <button className={styles.groupButton} data-nav-group title={section.label} data-active={active} aria-expanded={open} aria-controls={'nav-panel-'+section.id} onClick={e=>{const compact=!!e.currentTarget.closest('[data-sidebar-collapsed=true]');setOpened(old=>{const next=new Set(old);!compact&&next.has(section.id)?next.delete(section.id):next.add(section.id);return next;});}}>{icon}<span data-nav-label>{section.label}</span><Icon name="chevron" className={styles.chevron}/></button>
   <div className={styles.subnav} id={'nav-panel-'+section.id} hidden={!open} data-nav-children>{groups.map(g=><div key={g.id} className={styles.group}>{groups.length>1&&<span className={styles.groupLabel}>{g.label}</span>}{g.items.map(item=><a key={item.id} href={item.path} aria-current={item.path===path?'page':undefined} onClick={e=>follow(e,item.path)}>{item.label}</a>)}</div>)}</div>
  </div>;
 })}</nav>;
}
