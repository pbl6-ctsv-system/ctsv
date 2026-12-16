import { useId, type FormEvent } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { kitStyles as k, ModalDialog, NoticeBanner } from '../../../shared/ui/kit';
import { ReasonField } from '../authz/AuthzAdminComponents';
import { actions, type Action } from './UserAccountAccess';
import { sourceError } from './userAdminApi';
import { formatCount, reasonText, type Detail, type Row } from './userAdminModel';
import s from './UserAdmin.module.css';
import styles from './UserAccountForm.module.css';

const secondary = k.btn + ' ' + k.btnSecondary;

export function UserAccountForm({
  action, row, detail, values, errors, busy, blocked, error, retry, change, submit, onClose, authOnly,
}: {
  action: Action;
  row?: Row;
  detail?: Detail;
  values: Record<string, string>;
  errors: Record<string, string>;
  busy: boolean;
  blocked: boolean;
  error: unknown;
  retry?: () => void;
  change: (name: string, value: string) => void;
  submit: (event: FormEvent<HTMLFormElement>) => void;
  onClose: () => void;
  authOnly?: () => void;
}) {
  const id = useId();
  const create = action === 'create';
  const independent = create && row?.tab === 'system';
  const complete = action === 'completeAccount';
  const needsName = independent || (complete && detail?.identityActive === null);
  const canUseSourceName = complete && detail?.profiles?.some((p) => p.authVerified && p.sourcePresent);
  const identityChange = action === 'lockIdentity' || action === 'unlockIdentity';

  function field(name: string, label: string, type = 'text') {
    const message = errors[name];
    return (
      <div className={s.field}>
        <label htmlFor={id + name}>{label}</label>
        <input
          id={id + name}
          name={name}
          type={type}
          spellCheck={false}
          autoComplete={type === 'password' ? 'new-password' : 'off'}
          value={values[name] ?? ''}
          disabled={busy}
          aria-invalid={!!message}
          aria-describedby={message ? id + name + '-error' : undefined}
          onChange={(event) => change(name, event.currentTarget.value)}
        />
        {message && <span role="alert" className={s.problem} id={id + name + '-error'}>{message}</span>}
      </div>
    );
  }

  return (
    <ModalDialog
      title={actions[action]}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <button type="button" className={secondary} disabled={busy} onClick={onClose}>Hủy</button>
          <button type="submit" form={id} disabled={busy || blocked}
            className={k.btn + ' ' + (action.startsWith('lock') ? k.btnDanger : k.btnPrimary)}>
            {busy ? 'Đang lưu…' : actions[action]}
          </button>
        </>
      }
    >
      <form id={id} noValidate className={s.stack + ' ' + styles.form} onSubmit={submit}>
        {row && !independent && (
          <div>
            <strong>{row.fullName}</strong> · <span translate="no" className={k.mono}>{row.code}</span>
            {row.issues?.map((code) => <div className={s.problem} key={code}>{reasonText(code)}</div>)}
          </div>
        )}
        {independent && (
          <div>
            <p>Tạo tài khoản độc lập kèm danh tính CTSV. Nếu đã có hồ sơ, hãy chọn “Cấp từ hồ sơ”.</p>
            {authOnly && (
              <button type="button" disabled={busy} className={s.link} onClick={authOnly}>
                Chỉ tạo đăng nhập Auth
              </button>
            )}
          </div>
        )}
        {detail && (
          <>
            <div className={s.line}>
              <strong translate="no">{detail.username}</strong>
              {detail.fullName}
            </div>
            {identityChange && (detail.linkedAccountCount ?? 0) > 1 && (
              <NoticeBanner tone="warn"
                title={'Thay đổi này ảnh hưởng tới ' + formatCount(detail.linkedAccountCount!) + ' tài khoản.'} />
            )}
            {complete && detail.profiles?.map((p) => (
              <div key={p.profileType + p.profileId}>
                {p.profileType === 'student' ? 'Sinh viên' : 'Cán bộ'} · <span translate="no" className={k.mono}>{p.code}</span> ·{' '}
                {p.authVerified ? 'Đã xác minh đăng nhập' : 'Chưa xác minh đăng nhập'} ·{' '}
                {p.identityLinked ? 'Đã gắn' : 'Sẽ gắn'}
              </div>
            ))}
          </>
        )}
        {complete && <p>Gắn các hồ sơ đã xác minh còn thiếu và cấp quyền vào cổng. Mật khẩu được giữ nguyên.</p>}
        {action.startsWith('lock') && (
          <p>{identityChange ? 'Ngừng quyền vào CTSV của danh tính này.'
            : 'Thu hồi phiên và ngăn đăng nhập của tài khoản này.'}</p>
        )}
        {action === 'resetPassword' && <p>Thu hồi các phiên hiện tại của tài khoản này.</p>}
        {(create || needsName || action === 'resetPassword') && (
          <div className={styles.fields}>
            {independent && field('username', 'Tên đăng nhập')}
            {needsName && field('fullName', 'Họ và tên')}
            {(create || needsName) && field('email', 'Email (không bắt buộc)', 'email')}
            {create && field('initialPassword', 'Mật khẩu ban đầu', 'password')}
            {action === 'resetPassword' && field('newPassword', 'Mật khẩu mới', 'password')}
          </div>
        )}
        {needsName && canUseSourceName && <p className={s.hint}>Bỏ trống họ tên để dùng tên trên hồ sơ đã xác minh.</p>}
        <ReasonField label="Lý do" value={values.reason ?? ''} disabled={busy} placeholder="Nhập lý do thực hiện"
          error={errors.reason} onChange={(value) => change('reason', value)} />
        {error != null && (
          <NoticeBanner tone="err" title={errorMessage(sourceError(error))}
            action={retry && (
              <button className={secondary} type="button" disabled={busy} onClick={retry}>
                {row ? 'Tải lại danh sách' : 'Tải lại chi tiết'}
              </button>
            )} />
        )}
      </form>
    </ModalDialog>
  );
}
