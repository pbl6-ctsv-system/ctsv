import {useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {Button} from '../../../shared/ui/Button';
import type {GroupedRound,DataCheck} from '../types/grouped-round';
import type {FundList} from '../types/fund';
import type {Observation,DataSummary,FundSummary} from '../types/preparation';
import {preparationSummary} from '../api/preparation.mjs';
import {AppliedConfiguration} from './RuleConfiguration';
import {GroupSummary} from './GroupScopePicker';
import {StudentDataCheck} from './StudentDataCheck';
import {GroupFunds} from './GroupFunds';
import styles from './RoundPreparation.module.css';
const dataText:Record<DataSummary['status'],string>={'not-read':'Chưa kiểm tra','loading':'Đang kiểm tra','current':'Đã đọc','valid':'Dữ liệu đáp ứng yêu cầu sử dụng tại lần kiểm tra','issues':'Dữ liệu còn thiếu hoặc chưa hợp lệ','error':'Chưa kiểm tra được dữ liệu','blocked':'Cần đọc lại ngữ cảnh đợt','unknown':'Chưa xác định được kết quả','readonly':'Đợt hoặc kỳ hiện chỉ đọc'};
const fundText:Record<FundSummary['status'],string>={'not-read':'Chưa đọc quỹ','loading':'Đang đọc hoặc xử lý quỹ','current':'Đã đọc','stored':'Đã có phiên quỹ được lưu','missing':'Có nhóm thiếu số dư nguồn','unconfirmed':'Có nhóm chưa xác nhận quỹ','changed':'Cần đối chiếu và xác nhận lại quỹ','error':'Chưa đọc được quỹ','blocked':'Cần đọc lại ngữ cảnh đợt','unknown':'Chưa xác định được kết quả lưu quỹ'};
type Props={client:AuthClient;round:GroupedRound;etag:string;onReload:()=>void;onForbidden:()=>void;onBusy:(busy:boolean)=>void};
export function RoundPreparation({client,round,etag,onReload,onForbidden,onBusy}:Props){
 const [data,setData]=useState<Observation<DataCheck>>({status:'not-read',value:null}),[funds,setFunds]=useState<Observation<FundList>>({status:'not-read',value:null});
 const inputs=useRef<HTMLDivElement>(null),students=useRef<HTMLDivElement>(null),money=useRef<HTMLDivElement>(null);
 const summary=preparationSummary(round,etag,data,funds),editable=round.status==='draft'&&round.semester.selectable;
 function go(target:HTMLDivElement|null){const heading=target?.querySelector('h3');if(heading){heading.tabIndex=-1;heading.scrollIntoView({block:'center'});heading.focus({preventScroll:true});}}
 return <div className={styles.preparation}>
  <section className={styles.overview} aria-labelledby="preparation-overview-title"><h3 id="preparation-overview-title">Tổng quan chuẩn bị</h3><p className={styles.intro}>Theo dõi phần đã lưu, phần đã kiểm tra và việc còn cần xử lý trong đợt này.</p>
   <ol className={styles.steps}>
    <li className={styles.step}><h4>Phạm vi và cấu hình</h4><div className={styles.details}><p className={styles.status}>Đã lưu · {round.scope.groups.length} nhóm · {round.scope.groups.reduce((n,g)=>n+g.programmes.length,0)} CTĐT</p><p>Mỗi nhóm gồm toàn bộ CTĐT của một Khóa và một Ngành nội bộ.</p></div><Button variant="secondary" onClick={()=>go(inputs.current)}>Xem phạm vi và cấu hình</Button></li>
    <li className={styles.step}><h4>Dữ liệu sinh viên</h4><div className={styles.details}><p className={styles.status}>{dataText[summary.data.status]}</p>{summary.data.studentCount!==null&&<p>{summary.data.studentCount} sinh viên toàn phạm vi · {summary.data.notAssessedCount} Không xét do chưa có ĐTBHB · {summary.data.errorCount} lỗi dữ liệu.</p>}<p>Kiểm dữ liệu không phải kết quả đủ điều kiện hoặc cấp học bổng.</p></div><Button variant="secondary" onClick={()=>go(students.current)}>Đến dữ liệu sinh viên</Button></li>
    <li className={styles.step}><h4>Quỹ theo nhóm</h4><div className={styles.details}><p className={styles.status}>{fundText[summary.funds.status]}</p>{['stored','missing','unconfirmed','changed'].includes(summary.funds.status)&&<p>Phiên quỹ đã lưu: {summary.funds.storedCount}/{summary.funds.totalCount} nhóm.</p>}{summary.funds.missingBalanceCount>0&&<p>{summary.funds.missingBalanceCount} nhóm cần chủ dữ liệu bổ sung số dư nguồn.</p>}{summary.funds.unconfirmedCount>0&&<p>{summary.funds.unconfirmedCount} nhóm cần xem trước và xác nhận quỹ.</p>}{summary.funds.changedCount>0&&<p>Số dư nguồn hoặc căn cứ CTĐT đã khác phiên quỹ của {summary.funds.changedCount} nhóm.</p>}{summary.funds.tuitionMismatch&&<p>Tổng học phí trong các phiên quỹ chưa khớp lần kiểm tra dữ liệu sinh viên. Hãy xem trước và đối chiếu lại quỹ.</p>}<p>Phiên đã lưu không chứng minh học phí nguồn vẫn chưa thay đổi; cần đối chiếu khi thao tác tiếp.</p></div><Button variant="secondary" onClick={()=>go(money.current)}>Đến quỹ nhóm</Button></li>
    <li className={styles.step}><h4>Chạy xét học bổng</h4><div className={styles.details}><p className={styles.status}>Chức năng chạy xét chưa khả dụng</p><p>Bạn có thể kiểm tra dữ liệu và xác nhận quỹ. Các thao tác này chưa tạo kết quả xét học bổng.</p></div></li>
   </ol><p className={styles.footnote}>Trạng thái trên phản ánh lần đọc trong phiên làm việc này, không phải xác nhận sẵn sàng chạy xét. Đọc lại chi tiết hoặc đổi phạm vi/cấu hình sẽ đặt lại kết quả kiểm; nguồn và phiên quỹ phải được kiểm lại khi chạy xét.</p>
  </section>
  <div ref={inputs}><AppliedConfiguration client={client} round={round} onForbidden={onForbidden}/><h3>Phạm vi đã lưu</h3><GroupSummary groups={round.scope.groups}/></div>
  <div ref={students}>{editable?<StudentDataCheck client={client} round={round} etag={etag} onReload={onReload} onForbidden={onForbidden} onObserve={setData}/>:<><h3>Dữ liệu sinh viên tại kỳ xét</h3><p>Đợt hoặc kỳ hiện chỉ đọc; không thể kiểm lại dữ liệu chuẩn bị tại đây.</p></>}</div>
  <div ref={money}><GroupFunds client={client} round={round} etag={etag} onReload={onReload} onForbidden={onForbidden} onBusy={onBusy} onObserve={setFunds}/></div>
 </div>;
}
