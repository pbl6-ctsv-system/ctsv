import { Icon } from '../../../shared/ui/Icon';
import { authzAdminTabUrl, isAuthzUserId } from './authzAdminModel';
import styles from './BusinessGrants.module.css';

export function BusinessGrantsLink({ userId, returnTo, onNavigate }: {
  userId: string;
  returnTo: string;
  onNavigate: (href: string) => void;
}) {
  if (!isAuthzUserId(userId)) {
    return null;
  }
  const href = authzAdminTabUrl('grants', userId, { returnTo });

  return (
    <section aria-label="Quyền nghiệp vụ" className={styles.section}>
      <a className={styles.manageLink} href={href} onClick={(event) => {
        if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
          event.preventDefault();
          onNavigate(href);
        }
      }}>
        Quản lý quyền CTSV <Icon name="arrow" size={15} />
      </a>
    </section>
  );
}
