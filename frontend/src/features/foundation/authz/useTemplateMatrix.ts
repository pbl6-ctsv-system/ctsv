import { isAdminPermissionVisible, toggleVisibleTemplateCodes } from './permissionVisibility.mjs';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { getRoleTemplate } from './authzAdminApi';
import type { AdminLocation } from './adminLocation';
import {
  computeMatrixDirtyPairs,
  extractActiveCatalogModules,
  matrixPairKey,
  permissionDisplayLabel,
  type MatrixDirtyPair,
  type MatrixPairSnapshot,
} from './authzAdminModel';
import type { ModuleLoadState, PermissionRowMeta } from './MatrixTable';
import type { SharedAuthzCatalog } from './authzAdminTypes';

export type RoleGroupFilter = 'ALL' | 'GAN_TRUC_TIEP' | 'SUY_DIEN_DONG';
export type PermTypeFilter = 'ALL' | 'READ' | 'WRITE' | 'CHANGED';

export const INITIAL_AUTO_EXPAND_COUNT = 2;

function sameCodeSet(a: readonly string[], b: readonly string[]): boolean {
  if (a.length !== b.length) {
    return false;
  }
  const setA = new Set(a);
  return b.every((code) => setA.has(code));
}

export function useTemplateMatrix(
  client: AuthClient,
  catalog: SharedAuthzCatalog,
  { params, update }: AdminLocation,
  isActive = true,
  catalogMutationVersion = 0,
  onAuditMutated?: () => void,
) {
  const {
    roles,
    permissions: catalogPermissions,
    rolesLoading: sharedRolesLoading,
    permsLoading: sharedPermsLoading,
    rolesError: sharedRolesError,
    permsError: sharedPermsError,
    refreshRoles,
    refreshAll: refreshSharedCatalog,
  } = catalog;
  const rolesLoading = sharedRolesLoading || sharedPermsLoading;
  const rolesError = sharedRolesError ?? sharedPermsError;

  const [expandedModules, setExpandedModules] = useState<Record<string, boolean>>({});
  const [requestedModules, setRequestedModules] = useState<Record<string, number>>({});

  const [pairs, setPairs] = useState<Record<string, MatrixPairSnapshot>>({});
  const [moduleStatus, setModuleStatus] = useState<Record<string, ModuleLoadState>>({});
  const [moduleErrors, setModuleErrors] = useState<Record<string, unknown>>({});

  const search = params.get('keyword') ?? '';
  const group = params.get('roleGroup');
  const roleGroupFilter: RoleGroupFilter = group === 'GAN_TRUC_TIEP' || group === 'SUY_DIEN_DONG' ? group : 'ALL';

  const [editingRoles, setEditingRoles] = useState<Record<string, boolean>>({});
  const [drafts, setDrafts] = useState<Record<string, { baseline: MatrixPairSnapshot; codes: string[] }>>({});
  const [bumpedRoleCodes, setBumpedRoleCodes] = useState<string[]>([]);

  const moduleLoads = useRef(new Map<string, {
    roles: typeof roles;
    request: number;
    controller: AbortController;
  }>());

  useEffect(() => {
    const loads = moduleLoads.current;
    return () => {
      for (const { controller } of loads.values()) {
        controller.abort();
      }
      loads.clear();
    };
  }, [client, catalogMutationVersion]);

  const allModules = useMemo(
    () => extractActiveCatalogModules(catalogPermissions),
    [catalogPermissions],
  );
  const moduleParam = params.get('moduleCode');
  const moduleFilter = moduleParam && allModules.includes(moduleParam) ? moduleParam : 'ALL';
  const roleOptions = useMemo(() => roles.filter((role) =>
    (roleGroupFilter === 'ALL' || role.assignmentType === roleGroupFilter) &&
    (moduleFilter === 'ALL' || (role.supportedModuleCodes.includes(moduleFilter) &&
      pairs[matrixPairKey(role.roleCode, moduleFilter)]?.permissions.length !== 0)),
  ), [roles, roleGroupFilter, moduleFilter, pairs]);
  const selectedRole = roleOptions.find((role) => role.roleCode === params.get('roleCode'));
  const availableModules = useMemo(() => selectedRole
    ? allModules.filter((mod) => selectedRole.supportedModuleCodes.includes(mod))
    : allModules, [selectedRole, allModules]);
  const granted = selectedRole ? params.get('granted') : null;
  const grantedFilter = granted === 'true' || granted === 'false' ? granted : '';

  // Auto-expand first 2 active catalog modules as soon as shared catalog permissions arrive
  useEffect(() => {
    const defaults = allModules.slice(0, INITIAL_AUTO_EXPAND_COUNT);
    if (defaults.length === 0) {
      return;
    }
    setExpandedModules((prev) => {
      if (Object.keys(prev).length > 0) {
        return prev;
      }
      const init: Record<string, boolean> = {};
      for (const mod of defaults) {
        init[mod] = true;
      }
      return init;
    });
    setRequestedModules((prev) => {
      if (Object.keys(prev).length > 0) {
        return prev;
      }
      const init: Record<string, number> = {};
      for (const mod of defaults) {
        init[mod] = 1;
      }
      return init;
    });
  }, [allModules]);

  // The roles response primes the template cache. Wait for its replacement after a write or 412.
  useEffect(() => {
    if (!isActive || rolesLoading || rolesError || roles.length === 0) {
      return;
    }
    for (const [mod, reqVersion] of Object.entries(requestedModules)) {
      if (!reqVersion || !allModules.includes(mod)) {
        continue;
      }
      const previous = moduleLoads.current.get(mod);
      if (previous?.roles === roles && previous.request === reqVersion) {
        continue;
      }

      const force = previous != null && previous.request !== reqVersion;
      previous?.controller.abort();
      const controller = new AbortController();
      moduleLoads.current.set(mod, { roles, request: reqVersion, controller });

      const targetRoles = roles.filter((r) => r.supportedModuleCodes.includes(mod));
      setModuleStatus((prev) => ({ ...prev, [mod]: 'loading' }));
      setModuleErrors((prev) => {
        if (!(mod in prev)) {
          return prev;
        }
        const clone = { ...prev };
        delete clone[mod];
        return clone;
      });

      Promise.all(
        targetRoles.map(async (role) => {
          const res = await getRoleTemplate(client, role.roleCode, mod, controller.signal, force);
          if (res.data.roleCode !== role.roleCode || res.data.moduleCode !== mod) {
            throw new Error('Mẫu quyền trả về không khớp với vai trò và phân hệ đã chọn.');
          }
          return {
            roleCode: res.data.roleCode,
            moduleCode: res.data.moduleCode,
            etag: res.etag,
            permissions: res.data.permissions,
          } satisfies MatrixPairSnapshot;
        }),
      )
        .then((entries) => {
          if (controller.signal.aborted) {
            return;
          }
          setPairs((prev) => {
            const next = Object.fromEntries(Object.entries(prev).filter(([, pair]) => pair.moduleCode !== mod));
            for (const entry of entries) {
              next[matrixPairKey(entry.roleCode, entry.moduleCode)] = entry;
            }
            return next;
          });
          setModuleStatus((prev) => ({ ...prev, [mod]: 'loaded' }));
        })
        .catch((err) => {
          if (controller.signal.aborted) {
            return;
          }
          setModuleStatus((prev) => ({ ...prev, [mod]: 'error' }));
          setModuleErrors((prev) => ({ ...prev, [mod]: err }));
        });
    }
  }, [client, isActive, roles, rolesLoading, rolesError, allModules, requestedModules]);

  const ensureModuleRequested = useCallback((mod: string, forceRetry = false) => {
    setRequestedModules((prev) => {
      const current = prev[mod] ?? 0;
      if (current > 0 && !forceRetry) {
        return prev;
      }
      return { ...prev, [mod]: current + 1 };
    });
  }, []);

  useEffect(() => {
    if (moduleFilter === 'ALL') return;
    setExpandedModules((prev) => ({ ...prev, [moduleFilter]: true }));
    ensureModuleRequested(moduleFilter);
  }, [moduleFilter, ensureModuleRequested]);

  const retryRoles = useCallback(() => {
    refreshSharedCatalog();
  }, [refreshSharedCatalog]);

  const reloadAll = useCallback(() => {
    setDrafts({});
    setEditingRoles({});
    setBumpedRoleCodes([]);
    refreshSharedCatalog();
  }, [refreshSharedCatalog]);

  const allowedByPair = useMemo<Readonly<Record<string, ReadonlySet<string>>>>(() => {
    const map: Record<string, ReadonlySet<string>> = {};
    for (const [key, snap] of Object.entries(pairs)) {
      map[key] =
        key in drafts
          ? new Set(drafts[key].codes)
          : new Set(
              snap.permissions
                .filter((p) => p.granted || p.locked)
                .map((p) => p.permissionCode),
            );
    }
    return map;
  }, [pairs, drafts]);

  const dirtySummary = useMemo(() => {
    // Reloaded pairs drive live status badges. Only the save diff and If-Match use the original baseline.
    const baselines: Record<string, MatrixPairSnapshot> = {};
    const codes: Record<string, string[]> = {};
    for (const [key, draft] of Object.entries(drafts)) {
      baselines[key] = draft.baseline;
      codes[key] = draft.codes;
    }
    const dirtyPairs = computeMatrixDirtyPairs(roles, baselines, codes, allModules);
    let totalChanges = 0;
    const dirtyByModule: Record<string, number> = {};
    const dirtyByRole: Record<string, { added: number; removed: number }> = {};
    const dirtyPairMap = new Map<string, MatrixDirtyPair>();
    for (const item of dirtyPairs) {
      const changeCount = item.added.length + item.removed.length;
      totalChanges += changeCount;
      dirtyByModule[item.moduleCode] = (dirtyByModule[item.moduleCode] ?? 0) + changeCount;
      const prevRole = dirtyByRole[item.role.roleCode] ?? { added: 0, removed: 0 };
      dirtyByRole[item.role.roleCode] = {
        added: prevRole.added + item.added.length,
        removed: prevRole.removed + item.removed.length,
      };
      dirtyPairMap.set(item.key, item);
    }
    return { dirtyPairs, totalChanges, dirtyByModule, dirtyByRole, dirtyPairMap };
  }, [roles, drafts, allModules]);

  const { dirtyPairs, totalChanges, dirtyByModule, dirtyByRole, dirtyPairMap } = dirtySummary;
  const permissionType = params.get('permissionType');
  const permTypeFilter: PermTypeFilter =
    permissionType === 'READ' || permissionType === 'WRITE' || (permissionType === 'CHANGED' && totalChanges > 0)
      ? permissionType
      : 'ALL';

  useEffect(() => {
    if (isActive && totalChanges === 0 && permissionType === 'CHANGED') {
      update({ permissionType: null });
    }
  }, [isActive, totalChanges, permissionType, update]);

  const modulePermissions = useMemo(() => {
    const result: Record<string, PermissionRowMeta[]> = {};
    for (const mod of allModules) {
      const seen = new Map<string, PermissionRowMeta>();
      for (const role of roles) {
        const snap = pairs[matrixPairKey(role.roleCode, mod)];
        if (!snap) {
          continue;
        }
        for (const perm of snap.permissions) {
          if (!isAdminPermissionVisible(perm.permissionCode)) continue;
          const existing = seen.get(perm.permissionCode);
          if (!existing) {
            seen.set(perm.permissionCode, {
              code: perm.permissionCode,
              readOnly: perm.readOnly,
              permissionActive: perm.permissionActive,
            });
          } else {
            existing.permissionActive = existing.permissionActive && perm.permissionActive;
          }
        }
      }
      result[mod] = Array.from(seen.values());
    }
    return result;
  }, [allModules, roles, pairs]);

  const activeModules = useMemo(
    () => (moduleFilter === 'ALL' ? availableModules : [moduleFilter]),
    [availableModules, moduleFilter],
  );

  const visibleRoles = useMemo(() => selectedRole ? [selectedRole] : roleOptions, [selectedRole, roleOptions]);

  const directRoles = useMemo(
    () => visibleRoles.filter((r) => r.assignmentType === 'GAN_TRUC_TIEP'),
    [visibleRoles],
  );
  const assignedRoles = useMemo(
    () => visibleRoles.filter((r) => r.assignmentType !== 'GAN_TRUC_TIEP'),
    [visibleRoles],
  );
  const orderedRoles = useMemo(
    () => [...directRoles, ...assignedRoles],
    [directRoles, assignedRoles],
  );

  const normalizedSearch = search.trim().toLocaleLowerCase('vi');

  const filteredModuleRows = useMemo(() => {
    const map: Record<string, PermissionRowMeta[]> = {};
    for (const mod of activeModules) {
      const baseList = modulePermissions[mod] ?? [];
      map[mod] = baseList.filter((meta) => {
        if (normalizedSearch) {
          const hay = `${permissionDisplayLabel(meta.code)} ${meta.code}`.toLocaleLowerCase('vi');
          if (!hay.includes(normalizedSearch)) {
            return false;
          }
        }
        if (permTypeFilter === 'READ' && !meta.readOnly) {
          return false;
        }
        if (permTypeFilter === 'WRITE' && meta.readOnly) {
          return false;
        }
        if (permTypeFilter === 'CHANGED') {
          const changedInRow = orderedRoles.some((r) => {
            const dp = dirtyPairMap.get(matrixPairKey(r.roleCode, mod));
            return Boolean(dp && (dp.added.includes(meta.code) || dp.removed.includes(meta.code)));
          });
          if (!changedInRow) {
            return false;
          }
        }
        return orderedRoles.some((role) => {
          const pair = pairs[matrixPairKey(role.roleCode, mod)];
          const cell = pair?.permissions.find((item) => item.permissionCode === meta.code);
          // Keep the row visible while its draft differs from the saved template.
          return cell && (!grantedFilter || (cell.granted || cell.locked) === (grantedFilter === 'true'));
        });
      });
    }
    return map;
  }, [
    activeModules,
    modulePermissions,
    normalizedSearch,
    permTypeFilter,
    grantedFilter,
    orderedRoles,
    dirtyPairMap,
    pairs,
  ]);

  const allExpanded = useMemo(
    () => activeModules.length > 0 && activeModules.every((mod) => Boolean(expandedModules[mod])),
    [activeModules, expandedModules],
  );

  const unloadedCount = useMemo(
    () => activeModules.filter((mod) => (moduleStatus[mod] ?? 'idle') === 'idle').length,
    [activeModules, moduleStatus],
  );

  const updateDraft = useCallback(
    (roleCode: string, moduleCode: string, nextCodes: string[]) => {
      const key = matrixPairKey(roleCode, moduleCode);
      setDrafts((prev) => {
        const baseline = prev[key]?.baseline ?? pairs[key];
        if (!baseline) {
          return prev;
        }
        const base = baseline.permissions.filter((p) => p.granted || p.locked).map((p) => p.permissionCode);
        if (sameCodeSet(base, nextCodes)) {
          if (!(key in prev)) {
            return prev;
          }
          const clone = { ...prev };
          delete clone[key];
          return clone;
        }
        return { ...prev, [key]: { baseline, codes: nextCodes } };
      });
    },
    [pairs],
  );

  const toggleRoleEdit = useCallback((roleCode: string) => {
    setEditingRoles((prev) => {
      const next = { ...prev };
      if (next[roleCode]) {
        delete next[roleCode];
      } else {
        next[roleCode] = true;
      }
      return next;
    });
  }, []);

  const toggleCell = useCallback(
    (roleCode: string, moduleCode: string, permissionCode: string) => {
      if (!editingRoles[roleCode]) {
        return;
      }
      const key = matrixPairKey(roleCode, moduleCode);
      const snap = pairs[key];
      const target = snap?.permissions.find((p) => p.permissionCode === permissionCode);
      if (!snap || !target || target.locked || !isAdminPermissionVisible(permissionCode)) {
        return;
      }
      const allowedSet = allowedByPair[key] ?? new Set<string>();
      const next = allowedSet.has(permissionCode)
        ? Array.from(allowedSet).filter((code) => code !== permissionCode)
        : [...allowedSet, permissionCode];
      updateDraft(roleCode, moduleCode, next);
    },
    [editingRoles, pairs, allowedByPair, updateDraft],
  );

  const togglePairAll = useCallback(
    (roleCode: string, moduleCode: string) => {
      if (!editingRoles[roleCode]) {
        return;
      }
      const key = matrixPairKey(roleCode, moduleCode);
      const snap = pairs[key];
      if (!snap || snap.permissions.length === 0) {
        return;
      }
      const allowedSet = allowedByPair[key] ?? new Set<string>();
      const editable = snap.permissions.filter((p) => !p.locked && isAdminPermissionVisible(p.permissionCode));
      if (editable.length === 0) {
        return;
      }
      const next = toggleVisibleTemplateCodes(snap.permissions, allowedSet);
      updateDraft(roleCode, moduleCode, next);
    },
    [editingRoles, pairs, allowedByPair, updateDraft],
  );

  const handleToggleModule = useCallback(
    (mod: string) => {
      const nextOpen = !expandedModules[mod];
      setExpandedModules((prev) => ({ ...prev, [mod]: nextOpen }));
      if (nextOpen) {
        ensureModuleRequested(mod);
      }
    },
    [expandedModules, ensureModuleRequested],
  );

  const handleToggleAllModules = useCallback(() => {
    const nextOpen = !allExpanded;
    setExpandedModules((prev) => {
      const next = { ...prev };
      for (const mod of activeModules) next[mod] = nextOpen;
      return next;
    });
    if (nextOpen) {
      setRequestedModules((prev) => {
        const next = { ...prev };
        for (const mod of activeModules) {
          if (!next[mod]) {
            next[mod] = 1;
          }
        }
        return next;
      });
    }
  }, [allExpanded, activeModules]);

  const handleSearchChange = useCallback(
    (nextValue: string) => {
      update({ keyword: nextValue || null });
      if (nextValue.trim() && !search.trim()) {
        setExpandedModules((prev) => {
          const next = { ...prev };
          for (const mod of allModules) {
            if ((moduleStatus[mod] ?? 'idle') === 'loaded') {
              next[mod] = true;
            }
          }
          return next;
        });
      }
    },
    [search, allModules, moduleStatus, update],
  );

  function handleModuleFilterChange(nextMod: string) {
    update({ moduleCode: nextMod === 'ALL' ? null : nextMod });
  }

  function setRoleGroupFilter(nextGroup: RoleGroupFilter) {
    const clearRole = nextGroup !== 'ALL' && selectedRole?.assignmentType !== nextGroup;
    update({ roleGroup: nextGroup === 'ALL' ? null : nextGroup, ...(clearRole ? { roleCode: null, granted: null } : {}) });
  }

  const handlePermTypeFilterChange = useCallback(
    (nextType: PermTypeFilter) => {
      update({ permissionType: nextType === 'ALL' ? null : nextType });
      if (nextType === 'CHANGED') {
        setExpandedModules((prev) => {
          const next = { ...prev };
          for (const [mod, count] of Object.entries(dirtyByModule)) {
            if (count > 0) {
              next[mod] = true;
            }
          }
          return next;
        });
      }
    },
    [dirtyByModule, update],
  );

  const resetFilters = useCallback(() => {
    update({ moduleCode: null, roleCode: null, roleGroup: null, permissionType: null, keyword: null, granted: null });
  }, [update]);

  const clearEditing = useCallback(() => {
    setEditingRoles({});
  }, []);

  const revertDrafts = useCallback(() => {
    setDrafts({});
    setEditingRoles({});
  }, []);

  const recordPairSaved = useCallback((updated: MatrixPairSnapshot) => {
    const key = matrixPairKey(updated.roleCode, updated.moduleCode);
    setBumpedRoleCodes((prev) =>
      prev.includes(updated.roleCode) ? prev : [...prev, updated.roleCode],
    );
    setPairs((prev) => ({ ...prev, [key]: updated }));
    setDrafts((prev) => {
      if (!(key in prev)) {
        return prev;
      }
      const clone = { ...prev };
      delete clone[key];
      return clone;
    });
  }, []);

  const finishAllSaved = useCallback(() => {
    setEditingRoles({});
    setBumpedRoleCodes([]);
    refreshRoles();
    onAuditMutated?.();
  }, [refreshRoles, onAuditMutated]);

  const handleSaveModalClosed = useCallback(() => {
    if (bumpedRoleCodes.length > 0) {
      refreshRoles();
      onAuditMutated?.();
    }
  }, [bumpedRoleCodes.length, refreshRoles, onAuditMutated]);

  const inactiveRoles = useMemo(
    () => orderedRoles.filter((r) => !r.active),
    [orderedRoles],
  );
  const editingRoleList = useMemo(
    () => roles.filter((r) => editingRoles[r.roleCode]),
    [roles, editingRoles],
  );
  const hasEditing = editingRoleList.length > 0;
  const hasActiveFilters =
    Boolean(selectedRole) ||
    moduleFilter !== 'ALL' ||
    roleGroupFilter !== 'ALL' ||
    permTypeFilter !== 'ALL' ||
    Boolean(normalizedSearch);

  return {
    roles,
    rolesLoading,
    rolesError,
    allModules,
    availableModules,
    roleOptions,
    selectedRole,
    grantedFilter,
    activeModules,
    directRoles,
    assignedRoles,
    pairs,
    allowedByPair,
    moduleStatus,
    moduleErrors,
    expandedModules,
    modulePermissions,
    filteredModuleRows,
    moduleFilter,
    roleGroupFilter,
    permTypeFilter,
    search,
    normalizedSearch,
    editingRoles,
    editingRoleList,
    hasEditing,
    hasActiveFilters,
    inactiveRoles,
    bumpedRoleCodes,
    dirtyPairs,
    totalChanges,
    dirtyByModule,
    dirtyByRole,
    dirtyPairMap,
    allExpanded,
    unloadedCount,
    setRoleGroupFilter,
    ensureModuleRequested,
    retryRoles,
    reloadAll,
    toggleRoleEdit,
    clearEditing,
    revertDrafts,
    toggleCell,
    togglePairAll,
    handleToggleModule,
    handleToggleAllModules,
    handleSearchChange,
    handleModuleFilterChange,
    handlePermTypeFilterChange,
    resetFilters,
    recordPairSaved,
    finishAllSaved,
    handleSaveModalClosed,
  };
}
