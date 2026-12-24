import type {AnchorHTMLAttributes,ComponentProps} from 'react';
import {Button} from '../../../shared/ui/Button';
import {Icon} from '../../../shared/ui/Icon';
import styles from './HocBongButton.module.css';

const paths={
 delete:'M3 6h18 M9 6V3h6v3 M5 6l1 15h12l1-15 M10 10v7 M14 10v7',
 save:'M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h12l4 4v12a2 2 0 0 1-2 2Z M7 3v6h10V3 M7 21v-8h10v8',
 download:'M12 3v12 m-5-5 5 5 5-5 M4 16v5h16v-5',
 send:'m22 2-7 20-4-9-9-4 20-7Z M11 13 22 2',
 run:'m7 3 14 9-14 9V3Z',
 view:'M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0',
};
const common={create:'plus',edit:'pencil',reload:'refresh',back:'chevron-left',close:'close',check:'check',history:'clock',clear:'close',next:'chevron',previous:'chevron-left',group:'users',home:'home'} as const;
type ActionIcon=keyof typeof paths|keyof typeof common;
type ActionTone='brand'|'neutral'|'success'|'download'|'warning'|'danger'|'signature';
const iconTones:Partial<Record<ActionIcon,ActionTone>>={create:'brand',send:'brand',run:'brand',save:'success',check:'success',download:'download',edit:'warning',delete:'danger',reload:'neutral',history:'neutral',back:'neutral',close:'neutral',next:'neutral',previous:'neutral',view:'neutral',clear:'neutral'};
export function HocBongButton({icon,tone,variant='primary',children,className='',...props}:ComponentProps<typeof Button>&{icon?:ActionIcon;tone?:ActionTone}){
 const actionTone=tone??(variant==='danger'?'danger':icon&&iconTones[icon])??(variant==='secondary'?'neutral':'brand');
 return <Button {...props} variant={variant} data-hb-button-tone={actionTone} className={`${styles.button} ${className}`.trim()}>
  {icon&&(icon in paths?<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[icon as keyof typeof paths]}/></svg>:<Icon name={common[icon as keyof typeof common]} size={16}/>)}
  <span className={styles.label}>{children}</span>
 </Button>;
}

/** Navigation uses a real link, presented consistently with other secondary actions. */
export function HocBongLinkButton({variant='secondary',tone,children,className='',...props}:AnchorHTMLAttributes<HTMLAnchorElement>&{variant?:'primary'|'secondary';tone?:ActionTone}){
 return <a {...props} data-hb-button-tone={tone??(variant==='primary'?'brand':'neutral')} className={`${variant} ${styles.button} ${styles.linkButton} ${className}`.trim()}><span className={styles.label}>{children}</span></a>;
}
