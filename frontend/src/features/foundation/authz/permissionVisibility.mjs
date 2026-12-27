// Presentation only: keep hidden grants in API snapshots and full-template updates.
export function isAdminPermissionVisible(permissionCode) {
  return permissionCode !== 'ctsv.signing.support';
}

export function toggleVisibleTemplateCodes(permissions, allowedCodes) {
  const next = new Set(allowedCodes);
  const editable = permissions.filter(permission =>
    !permission.locked && isAdminPermissionVisible(permission.permissionCode));
  const allEnabled = editable.every(permission => next.has(permission.permissionCode));
  for (const permission of editable) {
    if (allEnabled) {
      next.delete(permission.permissionCode);
    } else {
      next.add(permission.permissionCode);
    }
  }
  return [...next];
}
