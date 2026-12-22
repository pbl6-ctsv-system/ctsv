import type { SubsystemModulePlugin } from '../../shared/authz/authzTypes';
import { drlModule } from '../../features/drl';
import { hocBongModule } from '../../features/hocbong/hocBongModule';
import { mghpModule } from '../../features/mghp/mghpModule';

/**
 * Single static plug-in registry for all CTSV subsystems on the unified Authz shell.
 * To onboard MGHP, SHCN, or Học bổng later: add 1 entry here (no edits to App.tsx, AuthzStore, or Navbar).
 */
export const subsystemModules: readonly SubsystemModulePlugin[] = [drlModule,hocBongModule,mghpModule];

export function findRegisteredModule(code: string): SubsystemModulePlugin | undefined {
  return subsystemModules.find((mod) => mod.code === code);
}
