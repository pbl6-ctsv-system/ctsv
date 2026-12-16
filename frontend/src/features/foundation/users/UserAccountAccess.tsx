import { useId, type ReactNode } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { kitStyles as k, StatusTag } from '../../../shared/ui/kit';
import { sourceError } from './userAdminApi';
import { accountAccess, reasonText, type Detail } from './userAdminModel';
import common from './UserAdmin.module.css';
import s from './UserAccountAccess.module.css';

export type AuthParts = {
  login?: ReactNode;
  loginFix?: ReactNode;
  loginFacts?: ReactNode;
  profiles?: ReactNode;
  profileFacts?: ReactNode;
};
export const actions = {
  create: 'Tạo tài khoản',
  completeAccount: 'Hoàn tất',
  update: 'Sửa danh tính',
  lockAccount: 'Khóa đăng nhập',
  unlockAccount: 'Mở khóa đăng nhập',
  lockIdentity: 'Khóa danh tính CTSV',
  unlockIdentity: 'Mở khóa danh tính CTSV',
  resetPassword: 'Đặt lại mật khẩu',
};
export type Action = keyof typeof actions;
const secondary = k.btn + ' ' + k.btnSecondary;

function AccessBranch({ title, state, children, immediate, more }: {
  title: string;
  state?: string;
  children?: ReactNode;
  immediate?: ReactNode;
  more?: ReactNode;
}) {
  return (
    <li className={s.accessBranch}>
      <div className={s.accessBranchHeading}>
        <div className={s.branchStatus}>
          <h4>{title}</h4>
          {state && <span className={s.branchState}>{state}</span>}
        </div>
        {more && (
          <details
            className={s.accessMenu}
            onBlur={(event) => {
              const menu = event.currentTarget;
              const next = event.relatedTarget;
              if (next instanceof HTMLElement && menu.closest('aside')?.contains(next) && !menu.contains(next)) {
                menu.open = false;
              }
            }}
            onKeyDown={(event) => {
              if (event.key === 'Escape' && event.currentTarget.open) {
                event.stopPropagation();
                event.currentTarget.open = false;
                event.currentTarget.querySelector('summary')?.focus();
              }
            }}
          >
            <summary tabIndex={0} aria-label={'Thao tác ' + title.toLowerCase()}>⋯</summary>
            <div className={s.branchCommands}>{more}</div>
          </details>
        )}
      </div>
      {children}
      {immediate && <div className={s.branchCommands}>{immediate}</div>}
    </li>
  );
}

export function UserAccountAccess({
  detail, accountFresh, readError, retry, select, authEnabled, parts,
}: {
  detail: Detail;
  accountFresh: boolean;
  readError: unknown;
  retry: () => void;
  select: (action: Action) => void;
  authEnabled: boolean;
  parts?: AuthParts;
}) {
  const id = useId();
  const { login, loginFix, loginFacts, profiles, profileFacts } = parts ?? {};
  const access = accountAccess(detail);

  function buttons(codes: Action[]) {
    const permitted = accountFresh && !detail.rootAdmin ? codes.filter((code) => detail.allowedActions.includes(code)) : [];
    return permitted.length ? permitted.map((code) => (
      <button
        type="button"
        key={code}
        className={k.btn + ' ' + k.btnCompact + ' ' + (
          code === 'completeAccount' ? k.btnPrimary : code.startsWith('lock') ? k.btnDangerGhost : k.btnSecondary
        )}
        onClick={() => select(code)}
      >
        {actions[code]}
      </button>
    )) : null;
  }

  const protectedOnly = detail.rootAdmin && !authEnabled;
  const completionBranch = detail.identityActive === null ? 'identity' : detail.ctsvAccess === false ? 'login' : 'profiles';
  const completeButtons = buttons(['completeAccount']);
  const loginButtons = buttons(['resetPassword', 'lockAccount']);
  const identityButtons = buttons(['lockIdentity']);
  const profileState = access.profilesNeedReview ? 'Cần đối soát'
    : access.profilesProtected || detail.profiles === undefined ? undefined
    : detail.profiles.length ? 'Đã liên kết' : 'Không có hồ sơ';
  const result = accountFresh
    ? <StatusTag tone={access.tone} label={access.label} />
    : <StatusTag tone="warn" label={readError ? 'Chưa xác minh lại' : 'Đang xác minh lại…'} />;
  return (
    <section className={s.accessGroup} aria-labelledby={id + '-access'}>
      <div className={s.accessSummary}>
        <h3 id={id + '-access'}>Kiểm tra truy cập</h3>
        {result}
      </div>
      {detail.rootAdmin && <p className={common.hint}>Quản trị Auth gốc</p>}
      {!accountFresh && (
        <div className={s.branchCommands}>
          <span role={readError ? 'alert' : 'status'}>
            {readError != null ? errorMessage(sourceError(readError)) : 'Đang cập nhật chi tiết tài khoản…'}
          </span>
          {readError != null && <button type="button" className={secondary} onClick={retry}>Tải lại chi tiết</button>}
        </div>
      )}
      {!protectedOnly && (
        <ul className={s.accessBranches}>
          <AccessBranch
            title="Đăng nhập"
            state={detail.authActive == null ? undefined : detail.authActive ? 'Đang hoạt động' : 'Đã khóa'}
            immediate={<>{buttons(['unlockAccount'])}{loginFix}{completionBranch === 'login' && completeButtons}</>}
            more={(loginButtons || login) && <>{loginButtons}{login}</>}
          >
            {detail.ctsvAccess != null && access.tone !== 'ok' && (
              <p className={common.hint}>Quyền vào cổng · <span>{detail.ctsvAccess ? 'Đã cấp' : 'Chưa cấp'}</span></p>
            )}
            {loginFacts}
          </AccessBranch>
          {!detail.rootAdmin && (
            <AccessBranch
              title="Danh tính CTSV"
              state={detail.identityActive === null ? 'Chưa tạo' : detail.identityActive === undefined
                ? 'Chưa xác minh' : detail.identityActive ? 'Đang hoạt động' : 'Đã khóa'}
              immediate={<>{buttons(['update', 'unlockIdentity'])}{completionBranch === 'identity' && completeButtons}</>}
              more={identityButtons}
            >
              {detail.email && <p className={common.hint} translate="no">{detail.email}</p>}
              {(detail.linkedAccountCount ?? 0) > 1 && (
                <p className={common.hint}>Danh tính dùng chung cho {detail.linkedAccountCount?.toLocaleString('vi-VN')} tài khoản. Thay đổi áp dụng cho mọi tài khoản liên kết.</p>
              )}
              {access.profilesProtected && <p className={common.hint}>Thông tin danh tính bị giới hạn.</p>}
            </AccessBranch>
          )}
          {(!detail.rootAdmin || profileFacts) && (
            <AccessBranch
              title="Hồ sơ liên kết"
              state={profileState}
              immediate={completionBranch === 'profiles' ? completeButtons : null}
              more={profiles}
            >
              {detail.rootAdmin ? profileFacts : access.profilesProtected ? (
                <p className={common.hint}>Thông tin hồ sơ bị giới hạn.</p>
              ) : detail.profiles?.length ? (
                <ul className={s.profileFacts}>
                  {detail.profiles.map((p) => (
                    <li key={p.profileType + p.profileId}>
                      {p.profileType === 'student' ? 'Sinh viên' : 'Cán bộ'}{' '}
                      <span className={k.mono} translate="no">{p.code}</span>
                      {!p.authVerified && ' · Auth chưa xác minh'}
                      {!p.identityLinked && ' · Chưa gắn danh tính'}
                      {!p.sourcePresent && ' · Không còn ở nguồn'}
                    </li>
                  ))}
                </ul>
              ) : detail.profiles === undefined && !access.profilesNeedReview && (
                <p className={common.hint}>Chưa xác minh hồ sơ.</p>
              )}
              {detail.issues?.map((code) => <p key={code} className={common.problem}>{reasonText(code)}</p>)}
            </AccessBranch>
          )}
        </ul>
      )}
    </section>
  );
}
