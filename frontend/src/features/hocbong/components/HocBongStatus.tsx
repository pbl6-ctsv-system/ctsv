import type {ReactNode} from 'react';
import {Icon} from '../../../shared/ui/Icon';
import styles from './HocBongStatus.module.css';

type Tone='success'|'warning'|'danger'|'info'|'neutral';
/** Colour supplements the text and icon; it never determines permissions or workflow state. */
export function HocBongStatus({tone='neutral',children}:{tone?:Tone;children:ReactNode}){
 return <span className={styles.status} data-hb-tone={tone}><Icon name={tone==='success'?'check':tone==='danger'?'close':tone==='warning'?'clock':'file'} size={14}/><span>{children}</span></span>;
}
