import {useEffect,useRef,type ComponentProps} from 'react';
import {HocBongModalDialog as ModalDialog} from './HocBongModalDialog';
import styles from './HocBongWorkspace.module.css';

/** Inside the application workspace, a task replaces the panel instead of stacking dialogs. */
export function HocBongTaskDialog({embedded=false,title,children,footer,...props}:ComponentProps<typeof ModalDialog>&{embedded?:boolean}){
 const heading=useRef<HTMLHeadingElement>(null);
 useEffect(()=>{if(embedded){heading.current?.focus({preventScroll:true});heading.current?.scrollIntoView({block:'start'});}},[embedded,title]);
 if(!embedded)return <ModalDialog title={title} footer={footer} {...props}>{children}</ModalDialog>;
 return <section className={styles.task} role="region" aria-label={title} onKeyDown={e=>{if(e.key==='Escape'){e.preventDefault();e.stopPropagation();if(!props.busy)props.onClose();}}}><h2 tabIndex={-1} ref={heading}>{title}</h2><div className={styles.taskBody}>{children}</div>{footer&&<footer className={styles.taskFooter}>{footer}</footer>}</section>;
}
