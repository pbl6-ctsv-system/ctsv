import {useId} from 'react';
import {HocBongHint} from './HocBongHint';
import styles from './HocBongHint.module.css';

const explanations:Record<string,string>={
 'ĐTBHB':'Điểm trung bình dùng để xét học bổng trong học kỳ.',
 'ĐRL':'Điểm rèn luyện của sinh viên trong học kỳ.',
 'Tiền tự động':'Giá trị hệ thống tính từ quy tắc và dữ liệu học phí. Xem Căn cứ để đối chiếu.',
 'Giá trị HB':'Giá trị học bổng tự động. Dấu — nghĩa là chưa đủ căn cứ để tính tiền.',
 'Tiền cuối':'Giá trị sau điều chỉnh Hội đồng; có thể khác tiền tự động.',
};
/** Table headings stay short; optional context is also reachable from a keyboard. */
export function HocBongColumnLabel({label}:{label:string}){
 const id=useId(),text=explanations[label];
 if(!text)return label;
 return <HocBongHint id={id} text={text}><span className={styles.term} tabIndex={0} aria-describedby={id}>{label}<svg width="13" height="13" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.4" aria-hidden="true"><circle cx="10" cy="10" r="7.5"/><path d="M10 9v5M10 5.5v1.5"/></svg></span></HocBongHint>;
}
