import { Icon } from '../../shared/ui/Icon';
import { StatusTag, kitStyles as kit } from '../../shared/ui/kit';
import type { Group, GroupSummary, Resource } from './syncAdminTypes';
import { canRetry, nameOf, outcomes, retryItems, time, tone } from './syncAdminModel';
import css from './SyncAdmin.module.css';

export function SyncGroupProgress({ group, resources, active, latest, follow, view, retry, disabled }: {
  group: Group;
  resources: Resource[];
  active: GroupSummary[];
  latest: GroupSummary | null;
  follow: (id: string) => void;
  view: (id: string) => void;
  retry: (group: Group) => void;
  disabled: boolean;
}) {
  const { summary, groupId, items, status } = group;
  const choices = new Map([...active, ...(latest ? [latest] : []), group].map(g => [g.groupId, g]));
  const unfinished = retryItems(resources, group);
  const counts = [
    [summary.succeeded, 'thành công', 'ok'], [summary.failed, 'lỗi', 'err'],
    [summary.interrupted, 'gián đoạn', 'warn'], [summary.pending, 'chờ', 'muted'],
    [summary.skipped, 'bỏ qua', 'muted'], [summary.running, 'đang chạy', 'info'],
  ] as const;
  return <section className={css.progress} aria-label="Tiến độ đồng bộ">
    <div>
      <div className={css.line}>
        <strong>{status === 'RUNNING' ? 'Nhóm đang chạy' : latest?.groupId === groupId ? 'Nhóm gần nhất' : 'Nhóm theo dõi'}</strong>
        <StatusTag tone={tone(status)} label={outcomes[status]} />
      </div>
      <button className={css.groupLink} onClick={() => view(groupId)} title={groupId}>
        {group.scope === 'ALL' ? 'Toàn bộ' : 'Tùy chọn'} · {time(group.startedAt ?? group.createdAt).slice(0,5)}
        {group.finishedAt && ' – ' + time(group.finishedAt).slice(0,5)} · <b>{groupId.slice(0,8)}</b><Icon name="chevron" size={13}/>
      </button>
      {choices.size > 1 && <select aria-label="Theo dõi nhóm" value={groupId} onChange={e => follow(e.target.value)}>
        {[...choices.values()].map(g => <option key={g.groupId} value={g.groupId}>{g.groupId.slice(0,8)} · {outcomes[g.status]}</option>)}
      </select>}
    </div>
    <div>
      <div className={css.bar} aria-hidden="true">
        {items.map(i => <span key={i.resource} data-tone={tone(i.status)} title={nameOf(i.resource) + ' · ' + outcomes[i.status]} />)}
      </div>
      <div className={css.counts} role="status">
        {counts.map(([count, label, color]) => count ? <span key={label} data-tone={color}>{count} {label}</span> : null)}
        {items.filter(i => i.status === 'RUNNING').map(i => <strong key={i.resource}>{nameOf(i.resource)}</strong>)}
      </div>
    </div>
    {!canRetry(group) && <button className={css.link} onClick={() => view(groupId)}>
      {status === 'RUNNING' ? 'Xem tiến độ' : 'Xem chi tiết'}
    </button>}
    {canRetry(group) && <button disabled={disabled} className={kit.btn + ' ' + kit.btnSecondary} onClick={() => retry(group)}>
      <Icon name="refresh" size={16} />Chạy lại {unfinished.length} mục {unfinished.every(item => item.status === 'FAILED') ? 'lỗi' : 'chưa đạt'}
    </button>}
  </section>;
}
