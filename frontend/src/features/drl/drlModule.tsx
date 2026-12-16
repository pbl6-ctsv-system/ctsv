import type { SubsystemModulePlugin } from '../../shared/authz/authzTypes';
import { drlModuleDescriptor } from './drlModuleDescriptor';
import { DrlAreaPage } from './pages/DrlAreaPage';

/**
 * Standard plug-in definition for Điểm rèn luyện (DRL) aligned with V61/V66/V99 catalogue (docs/permissions.md).
 * Other subsystems (MGHP, SHCN, Học bổng) follow this exact shape and register 1 line in areaRegistry.tsx.
 */
export const drlModule: SubsystemModulePlugin = {
  ...drlModuleDescriptor,
  AreaPage: DrlAreaPage,
};
