// Adapted from Lucian UX/UI Prompt #048 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#048
import {roundScreenSearch} from '../api/grouped-navigation.mjs';
import type {RoundScreen} from './RoundPreparation';
import {TabUnderline} from './TabUnderline';
import styles from './RoundNavigation.module.css';
const sections:[RoundScreen,string][]=[['overview','Tổng quan'],['pham-vi-cau-hinh','Phạm vi và cấu hình'],['quy-nhom','Quỹ nhóm'],['chay-xet','Chạy xét và lịch sử'],['xuat-truoc-hoi-dong','Xuất trước Hội đồng'],['ket-qua-hoi-dong','Kết quả Hội đồng']];
export function RoundNavigation({screen,onNavigate,scopeChanged=false,selectedRunId=null}:{screen:RoundScreen;scopeChanged?:boolean;selectedRunId?:string|null;onNavigate:(screen:RoundScreen,runId?:string|null)=>void}){
 const runId=new URLSearchParams(window.location.search).get('lanXetId')??selectedRunId;
 return <nav className={styles.navigation} aria-label="Các phần của đợt xét"><TabUnderline activeKey={screen}/>{sections.map(([key,label])=>{const selectedRun=key==='chay-xet'||key==='xuat-truoc-hoi-dong'||key==='ket-qua-hoi-dong'?runId:null;return <a key={key} href={window.location.pathname+roundScreenSearch(window.location.search,key,selectedRun)} aria-current={screen===key?'page':undefined} onClick={event=>{if(!event.ctrlKey&&!event.metaKey&&!event.shiftKey&&!event.altKey){event.preventDefault();if(key!==screen)onNavigate(key,selectedRun);}}}>{scopeChanged&&(key==='overview'||key==='pham-vi-cau-hinh')&&<span className={styles.warning} aria-label="Có nhóm thay đổi">● </span>}{label}</a>;})}</nav>;
}
