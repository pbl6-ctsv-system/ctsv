import {roundScreenSearch} from '../api/grouped-navigation.mjs';
import type {RoundScreen} from './RoundPreparation';
import styles from './RoundNavigation.module.css';
const sections:[RoundScreen,string][]=[['overview','Tổng quan'],['pham-vi-cau-hinh','Phạm vi và cấu hình'],['du-lieu-sinh-vien','Dữ liệu sinh viên'],['quy-nhom','Quỹ nhóm'],['chay-xet','Chạy xét và lịch sử']];
export function RoundNavigation({screen,onNavigate}:{screen:RoundScreen;onNavigate:(screen:RoundScreen,runId?:string|null)=>void}){
 const runId=new URLSearchParams(window.location.search).get('lanXetId');
 return <nav className={styles.navigation} aria-label="Các phần của đợt xét">{sections.map(([key,label])=><a key={key} href={window.location.pathname+roundScreenSearch(window.location.search,key,key==='chay-xet'?runId:null)} aria-current={screen===key?'page':undefined} onClick={event=>{if(!event.ctrlKey&&!event.metaKey&&!event.shiftKey&&!event.altKey){event.preventDefault();if(key!==screen)onNavigate(key,key==='chay-xet'?runId:null);}}}>{label}</a>)}</nav>;
}
