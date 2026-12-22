import type {ReactNode} from 'react';
import {SplitWorkspace} from '../../../shared/ui/kit';
import tokens from '../configuration/ManagementLayout.module.css';
import styles from './ManagementWorkspace.module.css';

/** Shared specialist surface. Business components keep their fields, state and requests. */
export function ManagementWorkspace({view,children}:{view:string;children:ReactNode}){
 return <SplitWorkspace wide="full"><div data-mghp-management={view} className={tokens.canvas+' '+styles.workspace}>{children}</div></SplitWorkspace>;
}
