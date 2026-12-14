export function newPasswordError(password) {
  if (
    typeof password !== 'string' ||
    !password ||
    [...password].length > 1024 ||
    /[\uD800-\uDFFF]/u.test(password) ||
    /^[\p{White_Space}\u001c-\u001f]+$/u.test(password)
  ) {
    return 'Nhập từ 1 đến 1.024 ký tự Unicode, gồm ít nhất một ký tự khác khoảng trắng.';
  }
  return '';
}

export function accountFormErrors(value, creating = true, profilesOnly = false) {
  const errors = {};
  if (creating) {
    const username = String(value.username ?? '')
      .normalize('NFC')
      .replace(/^ +| +$/g, '');
    if (!username || username.length > 128 || /[\p{Cc}\uD800-\uDFFF]/u.test(username)) {
      errors.username = 'Tên đăng nhập cần từ 1–128 ký tự hợp lệ.';
    }
  }
  if (!profilesOnly) {
    const error = newPasswordError(value[creating ? 'password' : 'newPassword']);
    if (error) {
      errors.password = error;
    }
    if (!creating && !String(value.reason ?? '').trim()) {
      errors.reason = 'Nhập lý do đặt lại mật khẩu.';
    }
  }
  if (value.profileLinks) {
    const links = value.profileLinks;
    if (
      links.some(
        (p) =>
          !p.sourceSystem || !['student', 'staff'].includes(p.profileType) || !p.sourceId || p.sourceId.includes('@'),
      ) ||
      new Set(links.map((p) => JSON.stringify(p))).size !== links.length
    ) {
      errors.profileLinks = 'Chọn đúng hồ sơ nguồn, không để trống hoặc chọn trùng liên kết.';
    }
  }
  return errors;
}
