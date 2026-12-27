import {HocBongButton as Button} from './HocBongButton';
import type {useReviewCommand} from '../hooks/useReviewCommand';
import {HocBongFeedback} from './HocBongFeedback';
export function ReviewPending({command}:{command:ReturnType<typeof useReviewCommand>}){return command.intent?<section aria-label="Phục hồi yêu cầu kiểm tra"><HocBongFeedback tone="pending"><p><strong>Cần đối chiếu yêu cầu đã gửi</strong></p><p>Yêu cầu trước cần được xác minh. Không tạo yêu cầu mới khi chưa biết kết quả.</p><Button disabled={command.busy} onClick={()=>void command.recover()}>Kiểm tra yêu cầu đã gửi</Button>{command.retry&&<Button icon="send" variant="secondary" disabled={command.busy} onClick={()=>void command.replay()}>Gửi lại đúng yêu cầu này</Button>}</HocBongFeedback></section>:null;}
