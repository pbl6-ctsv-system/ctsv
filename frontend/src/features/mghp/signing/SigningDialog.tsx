import type {ReactNode} from 'react';
import {SigningDialog as SharedSigningDialog} from '../../../shared/ui/signing';
import styles from './SigningWorkspace.module.css';
export function SigningDialog({title,busy,onClose,children}:{title:string;busy:boolean;onClose:()=>void;children:ReactNode}){
 return <SharedSigningDialog title={title} busy={busy} onClose={onClose} className={styles.dialog}>{children}</SharedSigningDialog>;
}
