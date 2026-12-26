import { vnInputToUtc } from '../shared/roundTime';
import { MEETING_FIELDS, type Meeting, type MeetingField } from '../api/dossier';
export type MeetingDraft = Record<MeetingField, string>;
const vn = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
export function meetingTimeInput(value: string | null): string {
  if (!value) return '';
  const parts = Object.fromEntries(vn.formatToParts(new Date(value)).map(part => [part.type, part.value]));
  return parts.year + '-' + parts.month + '-' + parts.day + 'T' + parts.hour + ':' + parts.minute;
}
export function meetingDraft(value: Meeting): MeetingDraft {
  return { ...value, startedAt: meetingTimeInput(value.startedAt), endedAt: meetingTimeInput(value.endedAt), location: value.location ?? '', content: value.content ?? '', recommendations: value.recommendations ?? '' };
}
export function meetingPatch(draft: MeetingDraft, saved: Meeting): { body?: Partial<Meeting>; errors: Partial<Record<MeetingField, string>> } {
  const baseline = meetingDraft(saved), body: Partial<Meeting> = {}, errors: Partial<Record<MeetingField, string>> = {};
  for (const field of MEETING_FIELDS) {
    if (draft[field] === baseline[field]) continue;
    if (field === 'startedAt' || field === 'endedAt') {
      if (!draft[field]) body[field] = null;
      else {
        const utc = vnInputToUtc(draft[field]);
        if (!utc) errors[field] = 'Thời gian chưa hợp lệ.';
        else body[field] = new Date(utc).toISOString();
      }
    } else body[field] = draft[field].trim() ? draft[field] : null;
  }
  if ((body.location?.normalize('NFC').trim().length ?? 0) > 512) errors.location = 'Địa điểm không được vượt quá 512 ký tự.';
  const merged = { ...saved, ...body };
  if (merged.startedAt && merged.endedAt && Date.parse(merged.endedAt) < Date.parse(merged.startedAt)) errors.endedAt = 'Giờ kết thúc phải bằng hoặc sau giờ bắt đầu.';
  return { errors, ...(Object.keys(errors).length ? {} : { body }) };
}
