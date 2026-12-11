import type { SubsystemModulePlugin } from '../../shared/authz/authzTypes';
import { drlModule } from '../../features/drl';

/**
 * Single static plug-in registry for all CTSV subsystems on the unified Authz shell.
 * To onboard MGHP, SHCN, or Học bổng later: add 1 entry here (no edits to App.tsx, AuthzStore, or Navbar).
 */
export const subsystemModules: readonly SubsystemModulePlugin[] = [drlModule];

export function findRegisteredModule(code: string): SubsystemModulePlugin | undefined {
  return subsystemModules.find((mod) => mod.code === code);
}
