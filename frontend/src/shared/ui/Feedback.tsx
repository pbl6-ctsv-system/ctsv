import {createContext,useCallback,useContext,useId,useMemo,useEffect,useState,type ReactNode} from 'react';
import {createPortal} from 'react-dom';
import styles from './Alert.module.css';

type Tone='success'|'info'|'warning'|'error';
type Options={tone?:Tone;title?:string};
type Notice=Options&{id:string;content:ReactNode};
type FeedbackActions={show:(id:string,content:ReactNode,options?:Options)=>void;remove:(id:string)=>void};
const FeedbackContext=createContext<FeedbackActions|null>(null);
const titles:Record<Tone,string>={success:'Thành công',info:'Thông báo',warning:'Cần lưu ý',error:'Chưa thể hoàn tất thao tác'};

function NoticeCard({notice,onClose}:{notice:Notice;onClose:(id:string)=>void}){
 const tone=notice.tone??'error';
 useEffect(()=>{
  if(tone!=='success'&&tone!=='info')return;
  const timer=setTimeout(()=>onClose(notice.id),4000);
  return()=>clearTimeout(timer);
 },[notice,tone,onClose]);
 return <div className={styles.notice+' '+styles[tone]} data-tone={tone} role={tone==='error'||tone==='warning'?'alert':'status'}>
  <div className={styles.body}><strong>{notice.title??titles[tone]}</strong><div className={styles.content}>{notice.content}</div></div>
  <button type="button" className={styles.close} onClick={()=>onClose(notice.id)} aria-label={tone==='error'?'Đóng thông báo lỗi':'Đóng thông báo'}>×</button>
 </div>;
}

export function FeedbackProvider({children}:{children:ReactNode}) {
 const [notices,setNotices]=useState<Notice[]>([]);
 const show=useCallback((id:string,content:ReactNode,options:Options={})=>{
  setNotices(current=>[...current.filter(n=>n.id!==id),{id,content,...options}]);
 },[]);
 const remove=useCallback((id:string)=>setNotices(current=>current.filter(n=>n.id!==id)),[]);
 const actions=useMemo(()=>({show,remove}),[show,remove]);
 return <FeedbackContext.Provider value={actions}>
  {children}
  {createPortal(<div className={styles.viewport} aria-label="Thông báo thao tác">
   {notices.map(notice=><NoticeCard key={notice.id} notice={notice} onClose={remove}/>)}
  </div>,document.body)}
 </FeedbackContext.Provider>;
}

export function ActionFeedback({children,tone='success',title}:{children:ReactNode;tone?:Tone;title?:string}) {
 const feedback=useContext(FeedbackContext);
 const id=useId();
 const [visible,setVisible]=useState(true);
 useEffect(()=>{
  setVisible(true);
  feedback?.show(id,children,{tone,title});
  return ()=>feedback?.remove(id);
 },[feedback,id,children,tone,title]);
 return feedback||!visible?null:<NoticeCard notice={{id,content:children,tone,title}} onClose={()=>setVisible(false)}/>;
}

export function ErrorFeedback({children}:{children:ReactNode}) {
 return <ActionFeedback tone="error">{children}</ActionFeedback>;
}
