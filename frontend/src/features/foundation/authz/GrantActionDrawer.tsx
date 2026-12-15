import type { ComponentProps } from 'react';
import { createPortal } from 'react-dom';
import { ModalDialog } from '../../../shared/ui/kit';

export function GrantActionDrawer(props: Omit<ComponentProps<typeof ModalDialog>, 'placement'>) {
  // The inspector makes the underlying workspace inert at desktop zoom.
  return createPortal(<ModalDialog {...props} placement="end" />, document.body);
}
