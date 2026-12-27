import type {ReactNode,Ref} from 'react';
import styles from './HocBongPageLayout.module.css';

/** A stable title/action boundary shared by scholarship list and detail pages. */
export function HocBongPageHeader({title,description,actions,headingRef}:{title:ReactNode;description?:ReactNode;actions?:ReactNode;headingRef?:Ref<HTMLHeadingElement>}){
 return <header className={styles.pageHeader} data-hb-page-header><div><h1 ref={headingRef} tabIndex={headingRef?-1:undefined}>{title}</h1>{description&&<p className={styles.muted}>{description}</p>}</div>{actions&&<div className={styles.actions}>{actions}</div>}</header>;
}
