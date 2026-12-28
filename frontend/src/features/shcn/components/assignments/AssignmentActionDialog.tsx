import type { ReactNode } from 'react';
import { Modal } from '../../ui';
export function AssignmentActionDialog({
  title,
  busy,
  onClose,
  children,
  footer,
}: {
  title: string;
  busy: boolean;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
}) {
  return (
    <Modal open title={title} busy={busy} onClose={onClose} footer={footer}>
      {children}
    </Modal>
  );
}
