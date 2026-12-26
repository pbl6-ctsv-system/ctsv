import styles from './HocBongSuggestions.module.css';

export type QuickChoice={id:string;label:string;detail?:string};
/** Suggestions only edit the current draft; callers retain validation and submission. */
export function HocBongSuggestions({label='Điền nhanh',choices,onChoose,focusTargetId,disabled=false}:{label?:string;choices:QuickChoice[];onChoose:(id:string)=>void;focusTargetId:string|((id:string)=>string);disabled?:boolean}){
 if(disabled||!choices.length)return null;
 return <div className={styles.suggestions} role="group" aria-label={label}>
  <span className={styles.label}>{label}</span>
  <div className={styles.choices}>{choices.slice(0,4).map(choice=><button type="button" key={choice.id} className={styles.choice} onClick={()=>{const targetId=typeof focusTargetId==='function'?focusTargetId(choice.id):focusTargetId,target=document.getElementById(targetId);onChoose(choice.id);if(target?.isConnected)target.focus();else requestAnimationFrame(()=>document.getElementById(targetId)?.focus());}}>
   <span>{choice.label}</span>{choice.detail&&<small>{choice.detail}</small>}
  </button>)}</div>
 </div>;
}
