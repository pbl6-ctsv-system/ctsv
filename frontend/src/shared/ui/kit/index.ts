import baseStyles from './EditorialBase.module.css';
import dataTableStyles from './DataTable.module.css';
import filterBarStyles from './FilterBar.module.css';
import sideInspectorStyles from './SideInspector.module.css';

export { StatusTag, type StatusTagTone } from './StatusTag';
export { DataTable, PaginationBar, buildPageRange, type OffsetPageInfo, type PageRangeItem } from './DataTable';
export { SideInspector, SplitWorkspace } from './SideInspector';
export { ModalDialog } from './ModalDialog';
export { FilterChips, FilterExtras, type FilterChip } from './FilterExtras';
export { NoticeBanner, StatePanel, type NoticeTone } from './StatePanel';
export {
  EditorialTabs,
  FilterBar,
  SearchBox,
  SegmentedControl,
  type EditorialTabItem,
  type SegmentedOption,
} from './FilterBar';

export const kitStyles = {
  ...baseStyles,
  ...filterBarStyles,
  ...dataTableStyles,
  ...sideInspectorStyles,
};
