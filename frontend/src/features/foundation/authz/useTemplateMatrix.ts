import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { getRoleTemplate } from './authzAdminApi';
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
  const [reloadEpoch, setReloadEpoch] = useState(0);

  const [pairs, setPairs] = useState<Record<string, MatrixPairSnapshot>>({});
  const [moduleStatus, setModuleStatus] = useState<Record<string, ModuleLoadState>>({});
  const [moduleErrors, setModuleErrors] = useState<Record<string, unknown>>({});

  const [moduleFilter, setModuleFilter] = useState<string>('ALL');
  const [roleGroupFilter, setRoleGroupFilter] = useState<RoleGroupFilter>('ALL');
  const [permTypeFilter, setPermTypeFilter] = useState<PermTypeFilter>('ALL');
  const [search, setSearch] = useState('');

  const [editingRoles, setEditingRoles] = useState<Record<string, boolean>>({});
  const [drafts, setDrafts] = useState<Record<string, { baseline: MatrixPairSnapshot; codes: string[] }>>({});
  const [bumpedRoleCodes, setBumpedRoleCodes] = useState<string[]>([]);

  const moduleControllersRef = useRef<Map<string, AbortController>>(new Map());
  const fetchedSignatureRef = useRef<Record<string, string>>({});
  const lastCatalogMutationRef = useRef<number>(catalogMutationVersion);

  useEffect(() => {
    const controllers = moduleControllersRef.current;
    return () => {
      for (const controller of controllers.values()) {
        controller.abort();
      }
      controllers.clear();
      fetchedSignatureRef.current = {};
    };
  }, [client]);

  const allModules = useMemo(
    () => extractActiveCatalogModules(catalogPermissions),
    [catalogPermissions],
  );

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

  // If Tab 3 toggled a role/permission while Tab 2 was hidden, refresh loaded templates once Tab 2 becomes active
  useEffect(() => {
    if (!isActive || catalogMutationVersion === lastCatalogMutationRef.current) {
      return;
    }
    lastCatalogMutationRef.current = catalogMutationVersion;
    setReloadEpoch((e) => e + 1);
  }, [isActive, catalogMutationVersion]);

  useEffect(() => {
    if (!rolesLoading && moduleFilter !== 'ALL' && allModules.length > 0 && !allModules.includes(moduleFilter)) {
      setModuleFilter('ALL');
    }
  }, [rolesLoading, moduleFilter, allModules]);

  // Lazy-load role templates ONLY for requested modules (default: first 2 active catalog modules)
  useEffect(() => {
    if (roles.length === 0) {
      return;
    }
    const rolesSig = roles
      .map((r) => `${r.roleCode}:${r.supportedModuleCodes.join(',')}`)
      .join('|');

    for (const [mod, reqVersion] of Object.entries(requestedModules)) {
      if (!reqVersion || reqVersion <= 0) {
        continue;
      }
      const signature = `${reloadEpoch}:${reqVersion}:${rolesSig}`;
      if (fetchedSignatureRef.current[mod] === signature) {
        continue;
      }

      const existingController = moduleControllersRef.current.get(mod);
      if (existingController) {
        existingController.abort();
      }
      const controller = new AbortController();
      moduleControllersRef.current.set(mod, controller);
      fetchedSignatureRef.current[mod] = signature;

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
          const res = await getRoleTemplate(client, role.roleCode, mod, controller.signal);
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
            const next = { ...prev };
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
          delete fetchedSignatureRef.current[mod];
          setModuleStatus((prev) => ({ ...prev, [mod]: 'error' }));
          setModuleErrors((prev) => ({ ...prev, [mod]: err }));
        });
    }
  }, [client, roles, requestedModules, reloadEpoch]);

  const ensureModuleRequested = useCallback((mod: string, forceRetry = false) => {
    setRequestedModules((prev) => {
      const current = prev[mod] ?? 0;
      if (current > 0 && !forceRetry) {
        return prev;
      }
      return { ...prev, [mod]: current + 1 };
    });
  }, []);

  const retryRoles = useCallback(() => {
    refreshSharedCatalog();
  }, [refreshSharedCatalog]);

  const reloadAll = useCallback(() => {
    setDrafts({});
    setEditingRoles({});
    setBumpedRoleCodes([]);
    refreshSharedCatalog();
    setReloadEpoch((e) => e + 1);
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

  useEffect(() => {
    if (totalChanges === 0 && permTypeFilter === 'CHANGED') {
      setPermTypeFilter('ALL');
    }
  }, [totalChanges, permTypeFilter]);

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
    () => (moduleFilter === 'ALL' ? allModules : [moduleFilter]),
    [allModules, moduleFilter],
  );

  const visibleRoles = useMemo(() => {
    const byGroup = roles.filter(
      (r) => roleGroupFilter === 'ALL' || r.assignmentType === roleGroupFilter,
    );
    if (moduleFilter === 'ALL') {
      return byGroup;
    }
    const supporting = byGroup.filter((r) => r.supportedModuleCodes.includes(moduleFilter));
    return supporting.length > 0 ? supporting : byGroup;
  }, [roles, roleGroupFilter, moduleFilter]);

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
        return orderedRoles.some((r) =>
          pairs[matrixPairKey(r.roleCode, mod)]?.permissions.some(
            (p) => p.permissionCode === meta.code,
          ),
        );
      });
    }
    return map;
  }, [
    activeModules,
    modulePermissions,
    normalizedSearch,
    permTypeFilter,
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
      if (!snap || !target || target.locked) {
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
      const editable = snap.permissions.filter((p) => !p.locked);
      if (editable.length === 0) {
        return;
      }
      const allEditableEnabled = editable.every((p) => allowedSet.has(p.permissionCode));
      const next = allEditableEnabled
        ? snap.permissions.filter((p) => p.locked).map((p) => p.permissionCode)
        : snap.permissions.map((p) => p.permissionCode);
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
    const nextMap: Record<string, boolean> = {};
    for (const mod of allModules) {
      nextMap[mod] = nextOpen;
    }
    setExpandedModules(nextMap);
    if (nextOpen) {
      setRequestedModules((prev) => {
        const next = { ...prev };
        for (const mod of allModules) {
          if (!next[mod]) {
            next[mod] = 1;
          }
        }
        return next;
      });
    }
  }, [allExpanded, allModules]);

  const handleSearchChange = useCallback(
    (nextValue: string) => {
      setSearch(nextValue);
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
    [search, allModules, moduleStatus],
  );

  const handleModuleFilterChange = useCallback(
    (nextMod: string) => {
      setModuleFilter(nextMod);
      if (nextMod !== 'ALL') {
        setExpandedModules((prev) => ({ ...prev, [nextMod]: true }));
        ensureModuleRequested(nextMod);
      }
    },
    [ensureModuleRequested],
  );

  const handlePermTypeFilterChange = useCallback(
    (nextType: PermTypeFilter) => {
      setPermTypeFilter(nextType);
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
    [dirtyByModule],
  );

  const resetFilters = useCallback(() => {
    setModuleFilter('ALL');
    setRoleGroupFilter('ALL');
    setPermTypeFilter('ALL');
    setSearch('');
  }, []);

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
    setReloadEpoch((e) => e + 1);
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
    moduleFilter !== 'ALL' ||
    roleGroupFilter !== 'ALL' ||
    permTypeFilter !== 'ALL' ||
    Boolean(normalizedSearch);

  return {
    roles,
    rolesLoading,
    rolesError,
    allModules,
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
