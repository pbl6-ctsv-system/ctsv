import { fmt as format } from '../shared/display';
import type { RosterReceipt } from '../api/roster';
import { selectedScope, type Roster } from './selection';

export const scope = (students: number, classes: number, faculties: number) =>
  `${format(students)} SV · ${format(classes)} lớp · ${format(faculties)} Khoa`;

export function draftSelection(roster: Roster, picked: ReadonlySet<string>) {
  const total = selectedScope(roster, picked, false);
  let retained = 0;
  for (const id of roster.saved.keys()) if (picked.has(id)) retained++;
  return { ...total, added: total.count - retained, removed: roster.saved.size - retained };
}

export function skippedReasons(reasons: Record<string, number>) {
  const lines: string[] = [];
  if (reasons.UNAVAILABLE_FOR_ROUND) lines.push(`${format(reasons.UNAVAILABLE_FOR_ROUND)} SV không còn đủ điều kiện`);
  if (reasons.ALREADY_IN_ROUND) lines.push(`${format(reasons.ALREADY_IN_ROUND)} SV đã có trong đợt`);
  return lines;
}

export function rosterSavedMessage(receipt: RosterReceipt, cleared: boolean) {
  const added = format(receipt.addedCount);
  const removed = format(receipt.removedCount ?? 0);
  if (cleared && receipt.removedCount && !receipt.addedCount) return 'Đã làm trống danh sách xét.';
  if (receipt.removedCount) return receipt.addedCount
    ? `Đã thêm ${added} và gỡ ${removed} sinh viên.` : `Đã gỡ ${removed} sinh viên.`;
  if (receipt.firstSave && receipt.addedCount) return `Đã lưu danh sách xét gồm ${added} sinh viên.`;
  return `Đã lưu danh sách xét. Thêm ${added} sinh viên.`;
}
