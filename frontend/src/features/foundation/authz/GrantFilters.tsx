import { kitStyles, StatePanel } from '../../../shared/ui/kit';
import { extractActiveCatalogModules, moduleShortLabel, sortModuleCodes } from './authzAdminModel';
import type { SharedAuthzCatalog } from './authzAdminTypes';

export function GrantFilters({ catalog, role, module, byPerson, fields = 'both', onRequestCatalog, onChange }: {
  catalog: SharedAuthzCatalog;
  role: string;
  module: string;
  byPerson?: boolean;
  fields?: 'both' | 'role' | 'module';
  onRequestCatalog?: () => void;
  onChange: (role: string, module: string) => void;
}) {
  const direct = catalog.roles.filter((item) => item.assignmentType === 'GAN_TRUC_TIEP');
  const selected = direct.find((item) => item.roleCode === role);
  const supported = (code: string) => !selected || selected.supportedModuleCodes.includes(code);
  const hasTemplates = direct.every((item) => item.templates != null);
  const populated = catalog.permissions.length > 0 ? extractActiveCatalogModules(catalog.permissions)
    : sortModuleCodes(catalog.roles.flatMap((item) => (item.templates ?? [])
      .filter((template) => template.permissions.length > 0).map((template) => template.moduleCode)));
  const modules = populated.filter((code) => supported(code)
    && direct.some((item) => item.supportedModuleCodes.includes(code)));
  const roles = direct.filter((item) => !module || item.supportedModuleCodes.includes(module));
  function requestMissingCatalog() {
    if (!catalog.rolesLoading && !hasTemplates && catalog.permissions.length === 0) onRequestCatalog?.();
  }
  return (
    <>
      {fields !== 'module' && <select aria-label={byPerson ? 'Vai trò đã cấp' : 'Vai trò cố định'}
        className={kitStyles.filterSelect} value={role}
        disabled={catalog.rolesLoading || catalog.rolesError != null}
        onFocus={requestMissingCatalog}
        onChange={(event) => onChange(event.currentTarget.value, module)}>
        <option value="">Tất cả vai trò</option>
        {roles.map((item) => <option key={item.roleCode} value={item.roleCode}>{item.name}</option>)}
      </select>}
      {fields !== 'role' && <select aria-label={byPerson ? 'Phân hệ đã cấp' : 'Phân hệ'}
        className={kitStyles.filterSelect} value={module}
        disabled={catalog.rolesLoading || catalog.rolesError != null}
        onFocus={requestMissingCatalog}
        onChange={(event) => onChange(role, event.currentTarget.value)}>
        <option value="">Tất cả phân hệ</option>
        {modules.map((code) => <option key={code} value={code}>{moduleShortLabel(code)}</option>)}
      </select>}
      {fields !== 'module' && <StatePanel error={catalog.rolesError ?? (!hasTemplates ? catalog.permsError : null)}
        onRetry={catalog.refreshAll} />}
    </>
  );
}
