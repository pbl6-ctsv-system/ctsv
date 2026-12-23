import {useEffect,useRef,useState} from 'react';
import {Icon} from '../../../../shared/ui/Icon';
import styles from './PolicyWorkspace.module.css';
type Item=Record<string,any>;
export function PolicyDialog({mode,value,onClose,onSubmit}:{mode:'create'|'edit'|'delete'|'retire';value:Item;onClose:()=>void;onSubmit:(content:Item)=>Promise<void>}){
 const ref=useRef<HTMLDialogElement>(null),[code,setCode]=useState(value.code??''),[name,setName]=useState(value.name??''),[busy,setBusy]=useState(false),[error,setError]=useState('');
 useEffect(()=>{ref.current?.showModal();},[]);
 const editing=mode==='create'||mode==='edit',title=mode==='create'?'Thêm chính sách':mode==='edit'?'Sửa chính sách':mode==='delete'?'Xóa '+(value.version?'phiên bản?':'chính sách?'):'Ngừng sử dụng?';
 async function submit(){if(busy)return;setBusy(true);setError('');try{await onSubmit({code,name});}catch(e){setError(e instanceof Error?e.message:'Chưa lưu được dữ liệu.');}finally{setBusy(false);}}
 return <dialog ref={ref} className={styles.dialog} aria-labelledby="policy-dialog-title" onCancel={e=>{e.preventDefault();if(!busy)onClose();}}>
 <div className={styles.dialogHead}><h2 id="policy-dialog-title">{title}</h2><button className={styles.close} aria-label="Đóng hộp thoại" disabled={busy} onClick={onClose}><Icon name="close" size={18}/></button></div>
 <div className={styles.dialogBody}>{error&&<p className={styles.dialogError} role="alert">{error}</p>}
 {editing?<><label>Mã chính sách<input maxLength={128} value={code} onChange={e=>setCode(e.target.value)} disabled={busy}/></label><label>Tên chính sách<textarea aria-label="Tên chính sách" rows={3} maxLength={512} value={name} onChange={e=>setName(e.target.value)} disabled={busy}/></label></>:<><p><strong>{value.version?'Bản '+value.version:value.code}</strong> · {value.name??value.content?.name}</p><p className={styles.note}>{mode==='retire'?'Không cho chọn mới. Các đợt đang áp dụng, kết quả, PDF và lịch sử vẫn được giữ.':value.version?'Xóa phiên bản này. Các phiên bản khác và chính sách được giữ nguyên.':'Xóa chính sách này và toàn bộ '+value.versionCount+' phiên bản bên trong.'}</p>{mode==='delete'&&<p>Thao tác không thể hoàn tác. Chỉ xóa khi chưa được sử dụng và không có dữ liệu tham chiếu.</p>}</>}</div>
 <div className={styles.dialogFooter}><button disabled={busy} onClick={onClose}>Quay lại</button><button className={mode==='delete'?styles.danger:styles.primary} disabled={busy||(editing&&(!code.trim()||!name.trim()))} onClick={()=>void submit()}>{busy?'Đang xử lý…':mode==='delete'?(value.version?'Xóa phiên bản':'Xóa chính sách'):mode==='retire'?'Ngừng sử dụng':mode==='create'?'Thêm chính sách':'Lưu thay đổi'}</button></div></dialog>;
}
