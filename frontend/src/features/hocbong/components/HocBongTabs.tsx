import {EditorialTabs,type EditorialTabItem} from '../../../shared/ui/kit/FilterBar';
import {TabUnderline} from './TabUnderline';
import styles from './HocBongTabs.module.css';
/** Opt in to HB motion while retaining Shared keyboard, disabled and panel semantics. */
export function HocBongTabs<T extends string>(props:{baseId:string;ariaLabel:string;tabs:readonly EditorialTabItem<T>[];activeTab:T;onSelect:(id:T)=>void;scrollable?:boolean}){
 return <div className={styles.tabs}><EditorialTabs {...props} scrollable={props.scrollable??true} indicator={<TabUnderline activeKey={props.activeTab} thickness={2}/>}/></div>;
}
