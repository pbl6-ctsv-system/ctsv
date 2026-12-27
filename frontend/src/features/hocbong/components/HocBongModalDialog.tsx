import {useRef,type ComponentProps} from 'react';
import {ModalDialog} from '../../../shared/ui/kit/ModalDialog';
import {useHocBongDialogBounds} from '../hooks/useHocBongDialogBounds';
import styles from './HocBongModalDialog.module.css';

/** Reuse Shared focus, dismissal and workspace layout; bound only scholarship dialogs. */
export function HocBongModalDialog(props:ComponentProps<typeof ModalDialog>){
 const root=useRef<HTMLDivElement>(null);useHocBongDialogBounds(root);
 return <div ref={root} className={styles.scope} data-hb-modal-size={props.size??'md'}><ModalDialog {...props} footer={props.footer&&<div className={styles.footerActions} data-hb-dialog-actions>{props.footer}</div>}/></div>;
}
