import type {ReactNode} from 'react';
import {Icon} from '../../../shared/ui/Icon';
import styles from './HocBongFeedback.module.css';

/** Keep both the explanation and recovery actions inside the active native dialog. */
export function HocBongFeedback({children,tone='error'}:{children:ReactNode;tone?:'error'|'pending'|'info'|'success'}){
 return <div className={styles.feedback} data-hb-feedback={tone} role={tone==='error'?'alert':'status'}><Icon name={tone==='success'?'check':tone==='pending'?'clock':'file'} size={18}/><div className={styles.content}>{children}</div></div>;
}
