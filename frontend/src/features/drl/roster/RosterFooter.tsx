import { fmt as format } from '../shared/display';
import { useMemo, useState } from 'react';
import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import { draftSelection, scope } from './draftReview';
import { selectedScope, type Roster } from './selection';
import layout from './RosterSections.module.css';
import styles from './RosterFooter.module.css';

interface Props {
  roster: Roster;
  picked: ReadonlySet<string>;
  operation?: 'add' | 'extend';
  outside?: number;
  filtering: boolean;
  blockedReason?: string | null;
  onClear: () => void;
  onCancel: () => void;
  onSave: () => void;
}

export function RosterFooter({ roster, picked, operation, outside, filtering, blockedReason, onClear, onCancel, onSave }: Props) {
  const [prompt, setPrompt] = useState<'clear' | 'discard'>();
  const { count, classes, faculties, added, removed } = useMemo(() => operation
    ? { ...selectedScope(roster, picked, false), added: 0, removed: 0 }
    : draftSelection(roster, picked), [roster, picked, operation]);
  const editing = !operation && roster.saved.size > 0;
  if (!operation && !editing && !count) return null;
  const changed = operation ? count > 0 : added > 0 || removed > 0;
  const discard = prompt === 'discard';
  const close = () => setPrompt(undefined);
  const changes = [
    added && `thêm ${format(added)} SV`,
    removed && `gỡ ${format(removed)} SV`,
  ].filter(Boolean).join(' và ');

  return <>
    {changed && blockedReason && <NoticeBanner tone="warn">{blockedReason}</NoticeBanner>}
    <div className={`${layout.bar} ${layout.footer} ${styles.footer}`}>
      <div aria-live="polite" aria-atomic="true">
        <strong>{filtering ? 'Tổng đã chọn ' : editing ? '' : 'Đã chọn '}{scope(count, classes, faculties)}</strong>
        {!!outside && <span> · {format(outside)} ngoài bộ lọc</span>}
        {editing && changed && <div className={styles.delta}>
          {added > 0 && <span className={styles.added}>Thêm {format(added)} SV</span>}
          {added > 0 && removed > 0 && ' · '}
          {removed > 0 && <span className={styles.removed}>Gỡ {format(removed)} SV</span>}
        </div>}
      </div>
      <div className={layout.actions}>
        {(!filtering || operation) && count > 0 && <button type="button" className={`${kit.btn} ${layout.drop}`}
          onClick={() => setPrompt('clear')}>{editing ? 'Làm trống danh sách' : 'Bỏ chọn tất cả'}</button>}
        {(operation || editing) && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => changed ? setPrompt('discard') : onCancel()}>Hủy</button>}
        <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} disabled={!changed || !!blockedReason || (!!operation && count > 20_000)}
          onClick={onSave}>{operation === 'add' ? 'Kiểm tra bổ sung' : operation === 'extend' ? 'Tiếp tục' : editing ? 'Lưu thay đổi' : 'Lưu danh sách'}</button>
      </div>
    </div>
    {prompt && <ModalDialog onClose={close}
      title={discard ? 'Hủy các thay đổi chưa lưu?' : editing ? 'Làm trống danh sách đang chọn?' : 'Bỏ chọn tất cả sinh viên?'}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={close}>
          {discard ? 'Tiếp tục chỉnh sửa' : 'Quay lại'}
        </button>
        <button type="button" className={`${kit.btn} ${kit.btnDanger}`} onClick={() => {
          close();
          if (discard) onCancel();
          else onClear();
        }}>{discard ? 'Hủy thay đổi' : editing ? 'Làm trống' : 'Bỏ chọn tất cả'}</button>
      </>}>
      {discard && operation ? 'Bỏ lựa chọn của ' + format(count) + ' sinh viên?' : discard ? `Bạn đã ${changes}. Hủy thay đổi sẽ khôi phục danh sách đã lưu.`
        : <>{format(count)} sinh viên đang được chọn sẽ bị bỏ chọn.
          {editing && ' Danh sách đã lưu vẫn được giữ nguyên cho đến khi bạn xác nhận lưu thay đổi.'}</>}
    </ModalDialog>}
  </>;
}
