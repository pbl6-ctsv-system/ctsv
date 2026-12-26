import React,{useState} from 'react';
import {createRoot} from 'react-dom/client';
import {HocBongViewport} from '../src/features/hocbong/HocBongWorkspace';
import {HocBongButton as Button} from '../src/features/hocbong/components/HocBongButton';
import {HocBongDialog} from '../src/features/hocbong/components/HocBongDialog';
import {HocBongFeedback} from '../src/features/hocbong/components/HocBongFeedback';
import {HocBongColumnLabel} from '../src/features/hocbong/components/HocBongColumnLabel';
import {HocBongPageHeader} from '../src/features/hocbong/components/HocBongPageHeader';
import {RoundNavigation} from '../src/features/hocbong/components/RoundNavigation';
import type {RoundScreen} from '../src/features/hocbong/components/RoundPreparation';
import {FeedbackProvider} from '../src/shared/ui/Feedback';
import {HocBongModalDialog as ModalDialog} from '../src/features/hocbong/components/HocBongModalDialog';
import '../src/shared/styles/tokens.css';
import '../src/shared/styles/editorial-tokens.css';
import '../src/shared/styles/global.css';

function Fixture(){
 const [saving,setSaving]=useState(false),[saves,setSaves]=useState(0);
 const [dialog,setDialog]=useState<'compact'|'regular'|'wide'|'shared'|null>(null),[error,setError]=useState(false),[dirty,setDirty]=useState(false),[screen,setScreen]=useState<RoundScreen>('overview'),[recovered,setRecovered]=useState(false);
 const body=<><label>Nội dung đối chiếu<textarea aria-label="Nội dung đối chiếu" defaultValue="SYN hồ sơ" onChange={()=>setDirty(true)}/></label><Button icon="view" variant="secondary" hint="Đọc căn cứ đang gắn với hồ sơ này." onClick={()=>setError(true)}>Kiểm tra dữ liệu</Button>{error&&<HocBongFeedback>Chưa đọc được dữ liệu hồ sơ. <Button variant="secondary" onClick={()=>setRecovered(true)}>Đối chiếu lại hồ sơ</Button></HocBongFeedback>}{recovered&&<p role="status">Đã đối chiếu đúng hồ sơ.</p>}{Array.from({length:24},(_,i)=><p key={i}>Dòng nội dung {i+1} — thông tin học bổng và minh chứng cần được theo dõi đến cuối hồ sơ.</p>)}<p>Cuối nội dung hồ sơ.</p></>;
 const close=()=>{setDialog(null);setError(false);setDirty(false);};
 return <FeedbackProvider><HocBongViewport><HocBongPageHeader title="SYN Quy trình Học bổng" description="Kiểm bố cục dùng chung với nội dung tiếng Việt dài và các tác vụ hồ sơ."/><RoundNavigation screen={screen} onNavigate={setScreen}/><div data-hb-action-group><Button icon="edit" iconOnly variant="secondary" aria-label="Sửa bản ghi kiểm thử">Sửa</Button><Button icon="delete" iconOnly variant="secondary" aria-label="Xóa bản ghi kiểm thử">Xóa</Button><Button icon="save" busy={saving} onClick={()=>{setSaves(n=>n+1);setSaving(true);setTimeout(()=>setSaving(false),800);}}>Lưu kiểm thử</Button><span data-hb-save-count>{saves}</span>{(['compact','regular','wide','shared'] as const).map(size=><Button key={size} variant="secondary" onClick={()=>setDialog(size)}>Mở {size}</Button>)}<Button variant="secondary" disabled hint="Chọn một học bổng trước khi mở quy trình xử lý.">Mở quy trình</Button></div><div style={{width:180}}><Button variant="secondary">Đối chiếu kết quả hồ sơ và tiếp tục bước xử lý đang thực hiện</Button></div><div data-hb-table-region role="region" aria-label="Bảng kiểm thử học bổng" tabIndex={0}><table style={{minWidth:900,width:'100%',borderCollapse:'collapse'}}><thead><tr><th>MSSV</th><th>Họ tên</th><th><HocBongColumnLabel label="ĐTBHB"/></th><th><HocBongColumnLabel label="Tiền cuối"/></th></tr></thead><tbody><tr><td>SYN-001</td><td>Sinh viên kiểm thử</td><td data-hb-numeric>8,5</td><td data-hb-numeric>13.000.000</td></tr></tbody></table></div>{dialog&&dialog!=='shared'&&<HocBongDialog title="SYN Hồ sơ cần xử lý" size={dialog} unsaved={dirty} onClose={close} footer={requestClose=><><Button variant="secondary" onClick={requestClose}>Đóng</Button><Button onClick={()=>setError(true)}>Lưu hồ sơ</Button></>}>{body}</HocBongDialog>}{dialog==='shared'&&<ModalDialog title="SYN Hồ sơ cần xử lý" size="xl" onClose={close} footer={<Button onClick={close}>Hoàn tất</Button>}>{body}</ModalDialog>}</HocBongViewport></FeedbackProvider>;
}
history.replaceState(null,'','/e2e/hb-unified-fixture?hocKyId=1&dotXetId=2');
createRoot(document.getElementById('root')!).render(<Fixture/>);
