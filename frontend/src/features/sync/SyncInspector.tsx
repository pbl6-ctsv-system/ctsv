import { useCallback } from 'react';
import type { AuthClient } from '../../shared/types/api';
import { SideInspector, NoticeBanner, StatusTag, kitStyles as kit } from '../../shared/ui/kit';
import type { Group, Resource, Run } from './syncAdminTypes';
import { canRetry, duration, explanation, isBusy, isTuition, modeName, nameOf, number, outcomes, statusLabels, time, tone } from './syncAdminModel';
import { groupDetail, useRead } from './useSyncAdmin';
import css from './SyncAdmin.module.css';

export type Panel = { resource: string } | { runId: string } | { groupId: string };
export function SyncInspector({ panel, run, rows, client, single, resource, locked, replay, tracked, version, close, viewGroup, viewHistory, retry, refresh, follow }: {
  panel: Panel;
  run?: Run;
  single: (slug: string) => void;
  resource: (slug: string) => void;
  locked: boolean;
  replay: boolean;
  rows: Resource[];
  client: AuthClient;
  tracked?: Group;
  version: number;
  close: () => void;
  viewGroup: (id: string) => void;
  viewHistory: (resource: string, groupId?: string) => void;
  retry: (parent: Group) => void;
  refresh: () => void;
  follow: (id: string) => void;
}) {
  const id = 'groupId' in panel ? panel.groupId : '';
  const load = useCallback((signal: AbortSignal) => groupDetail(client, id, signal), [client, id]);
  const selected = useRead(id === tracked?.groupId ? '' : id, load, version);
  const group = id === tracked?.groupId ? tracked : selected.data;
  const row = 'resource' in panel ? rows.find(r => r.resource === panel.resource) : null;
  if ('runId' in panel && !run) return null;
  const title = row ? 'Chi tiết tài nguyên' : run ? 'Chi tiết lượt' : 'Chi tiết nhóm';
  const status = row?.status ?? run?.status ?? group?.status;
  const issue = row?.lastError ?? (run?.errorCode ? run : null);
  const related = row?.activeGroupId ?? row?.lastError?.groupId ?? run?.groupId;
  return <SideInspector ariaLabel={title} title={title} focusKey={id || row?.resource || run?.runId}
    onClose={close} error={selected.error} onRetry={refresh} loading={!!id && !group && !selected.error}>
    <div className={css.detail}>
      <h3>{row || run ? nameOf((row ?? run)!.resource) : group?.scope === 'ALL' ? 'Toàn bộ' : 'Tùy chọn'}</h3>
      {status && <StatusTag label={row ? statusLabels[row.status] : outcomes[(run ?? group)!.status]} tone={tone(status)} />}
      {issue && <NoticeBanner tone="err" title={row?.dirty ? 'Dữ liệu đang ghi dở' : 'Đồng bộ chưa thành công'}>
        {issue.errorDetail} <small>{issue.errorCode}</small>
        {row?.lastError && <p>{time(row.lastError.occurredAt, true)}</p>}
        <p>{explanation(issue.errorCode)}</p>
      </NoticeBanner>}
      {row && <ResourceDetail row={row} rows={rows} locked={locked} replay={replay}
        resource={resource} single={single} viewHistory={viewHistory} />}
      {run && <RunDetail run={run} />}
      {related && <button className={css.link} onClick={() => viewGroup(related)}>Xem chi tiết nhóm</button>}
      {group && <GroupDetail group={group} id={id} rows={rows} locked={locked}
        resource={resource} viewGroup={viewGroup} follow={follow} retry={retry} viewHistory={viewHistory} />}
    </div>
  </SideInspector>;
}

function ResourceDetail({ row, rows, locked, replay, resource, single, viewHistory }: {
  row: Resource;
  rows: Resource[];
  locked: boolean;
  replay: boolean;
  resource: (slug: string) => void;
  single: (slug: string) => void;
  viewHistory: (resource: string, groupId?: string) => void;
}) {
  return <>
    <h4>Tình trạng dữ liệu</h4>
    <dl>
      <dt>Điều kiện đọc</dt><dd>{row.readEligible ? 'Đủ điều kiện' : 'Chưa đủ điều kiện'}</dd>
      <dt>Lần thành công</dt><dd>{time(row.checkpoint?.lastSuccessAt, true)}</dd>
      <dt>Chế độ gần nhất</dt><dd>{modeName(row.lastMode)}</dd>
      <dt>Hiện diện / vắng</dt><dd>{number(row.presentCount)} / {number(row.absentCount)}</dd>
      <dt>Mốc đồng bộ</dt><dd>{row.checkpoint?.ctVersion ?? '—'}</dd>
      <dt>Mã phiên nguồn</dt><dd>{row.checkpoint?.sourceEpoch ?? '—'}</dd>
    </dl>
    {!row.readEligible && <p>{explanation(row.readIneligibleReason)}</p>}
    <h4>Tài nguyên cần có trước</h4>
    {row.parents.length === 0 && <p>Không có</p>}
    {row.parents.map(id => {
      const parent = rows.find(r => r.resource === id);
      return <div key={id} className={css.item}>
        <button className={css.link} onClick={() => resource(id)}>{nameOf(id)}</button>
        {parent && <StatusTag label={statusLabels[parent.status]} tone={tone(parent.status)} />}
      </div>;
    })}
    <h4>Tài nguyên phụ thuộc</h4>
    <p>{rows.filter(r => r.parents.includes(row.resource)).map(r => nameOf(r.resource)).join(', ') || 'Không có'}</p>
    <button className={css.link} onClick={() => viewHistory(row.resource)}>Xem lịch sử</button>
    <button disabled={locked || (!replay && isBusy(row))}
      className={kit.btn + ' ' + kit.btnSecondary} onClick={() => single(row.resource)}>{isTuition(row.resource) ? 'Đồng bộ cả hai khoản học phí' : 'Chạy riêng'}</button>
  </>;
}

function RunDetail({ run }: { run: Run }) {
  return <>
    <h4>Thông tin lượt</h4>
    <dl>
      <dt>Bắt đầu</dt><dd>{time(run.startedAt, true)}</dd>
      <dt>Kết thúc</dt><dd>{time(run.finishedAt, true)}</dd>
      <dt>Thời lượng</dt><dd>{duration(run.startedAt, run.finishedAt)}</dd>
      <dt>Chế độ</dt><dd>{modeName(run.mode)}</dd>
      <dt>Bản ghi</dt><dd>{number(run.processedRows)}</dd>
      {run.reconciliation && <>
        <dt>Học phí đã lưu</dt><dd>{number(run.reconciliation.publishedGroups)} nhóm sinh viên/kỳ (kỳ 21 cộng vào kỳ 20)</dd>
        <dt>Khoản thiếu</dt><dd>Tính bằng 0: {number(run.reconciliation.paidOnlyGroups)} nhóm chỉ có thực nộp, {number(run.reconciliation.dueOnlyGroups)} nhóm chỉ có phải nộp</dd>
        <dt>Phải nộp âm đã lưu</dt><dd>{number(run.reconciliation.negativeDueGroupCount)} nhóm, giữ nguyên số tiền âm
          {run.reconciliation.negativeDueGroupCount > 0 && <ul>{run.reconciliation.negativeDueGroups.map(g =>
            <li key={g.studentSourceId + ':' + g.semesterCode}>Mã hồ sơ nguồn {g.studentSourceId}, kỳ {g.semesterCode}: {g.due}</li>)}</ul>}
          {run.reconciliation.negativeDueDetailsTruncated && <span>Chi tiết hiển thị tối đa 100 nhóm; tất cả nhóm vẫn được đồng bộ và lưu.</span>}
        </dd>
      </>}
      <dt>Mã lượt</dt><dd>{run.runId}</dd>
      <dt>Mã nhóm</dt><dd>{run.groupId ?? '—'}</dd>
    </dl>
  </>;
}

function GroupDetail({ group, id, rows, locked, resource, viewGroup, follow, retry, viewHistory }: {
  group: Group;
  id: string;
  rows: Resource[];
  locked: boolean;
  resource: (slug: string) => void;
  viewGroup: (id: string) => void;
  follow: (id: string) => void;
  retry: (parent: Group) => void;
  viewHistory: (resource: string, groupId?: string) => void;
}) {
  return <>
    <dl>
      <dt>Mã nhóm</dt><dd>{group.groupId}</dd>
      <dt>Người chạy</dt><dd>{group.triggeredByName ?? group.triggeredByUserId ?? '—'}</dd>
      <dt>Bắt đầu</dt><dd>{time(group.startedAt, true)}</dd><dt>Kết thúc</dt><dd>{time(group.finishedAt, true)}</dd>
      <dt>Lý do</dt><dd>{group.reason}</dd>
    </dl>
    {group.parentGroupId && <button className={css.link} onClick={() => viewGroup(group.parentGroupId!)}>Xem nhóm gốc</button>}
    {group.status === 'RUNNING' && <button className={css.link} onClick={() => follow(id)}>Theo dõi nhóm</button>}
    {canRetry(group) && <button disabled={locked} className={kit.btn + ' ' + kit.btnSecondary} onClick={() => retry(group)}>Chạy lại phần chưa đạt</button>}
    <button className={css.link} onClick={() => viewHistory('', id)}>Xem lịch sử nhóm</button>
    <h4>Tiến độ từng tài nguyên</h4>
    {group.items.map(item => <div key={item.resource} className={css.item}>
      {rows.some(row => row.resource === item.resource)
        ? <button className={css.link} onClick={() => resource(item.resource)}>{nameOf(item.resource)}</button>
        : <span>{nameOf(item.resource)}</span>}
      <StatusTag label={outcomes[item.status]} tone={tone(item.status)} />
      {item.errorCode && <small className={css.error}>
        {!item.runId && item.status === 'FAILED' && 'Lỗi trước khi tạo lượt. '}{item.errorCode} · {item.errorCode === 'PARENT_FAILED'
          ? item.errorDetail?.replace("'internal-majors'", nameOf('internal-majors')) : item.errorDetail}
      </small>}
    </div>)}
  </>;
}
