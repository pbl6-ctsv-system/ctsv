export const USERS_PATH = '/quan-tri/nguoi-dung';
export const ROLES_PATH = '/quan-tri/phan-quyen';
export const SYNC_PATH = '/quan-tri/dong-bo';
export const AUTH_ACCOUNTS_PATH = '/quan-tri/tai-khoan';
export const AUTH_CATALOG_PATH = '/quan-tri/danh-muc-quyen';

const FOUNDATION_API = '/api/ctsv/nen-tang';
export const USERS_API = FOUNDATION_API + USERS_PATH;
export const ROLES_API = FOUNDATION_API + ROLES_PATH;
export const SYNC_API = FOUNDATION_API + SYNC_PATH;
export const USER_FILTERS_API = USERS_API + '/bo-loc';

export function systemAccountUrl(accountId) {
  return USERS_PATH + '?tab=accounts&accountId=' + encodeURIComponent(accountId);
}

export function legacyAccountId(params) {
  return (params.get('activateAccountId') ?? '').trim();
}
