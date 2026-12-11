import styles from './StatusTag.module.css';

export type StatusTagTone = 'ok' | 'info' | 'warn' | 'err' | 'muted' | 'prot';

const TONE_CLASS: Record<StatusTagTone, string> = {
  ok: styles.toneOk,
  info: styles.toneInfo,
  warn: styles.toneWarn,
  err: styles.toneErr,
  muted: styles.toneMuted,
  prot: styles.toneProt,
};

export function StatusTag({
  tone,
  label,
  className,
}: {
  tone: StatusTagTone;
  label: string;
  className?: string;
}) {
  return (
    <span className={`${styles.statusTag} ${TONE_CLASS[tone]}${className ? ` ${className}` : ''}`}>
      <span className={styles.statusDot} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}
