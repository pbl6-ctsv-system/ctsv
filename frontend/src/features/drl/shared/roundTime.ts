/**
 * 100-nanosecond (7 fractional digits) UTC <-> Vietnam time (UTC+7) conversion
 * and comparison helpers for DRL schedules and personal deadlines.
 *
 * Uses BigInt 100-ns ticks so untouched timestamps keep all 7 fractional digits
 * across the Vietnam day boundary without floating-point/millisecond truncation.
 */

const VN_OFFSET_MS = 7 * 60 * 60 * 1000;
const TICKS_PER_MS = 10_000n;
const UTC_ISO = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d{1,7}))?Z$/;
const LOCAL_INPUT = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/;

function pad(value: number, width = 2): string {
  return String(value).padStart(width, '0');
}

function daysInMonth(year: number, month: number): number {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

function validCalendarDate(year: number, month: number, day: number): boolean {
  return year >= 1 && year <= 9999 && month >= 1 && month <= 12 && day >= 1 && day <= daysInMonth(year, month);
}

function validClock(hour: number, minute: number, second: number): boolean {
  return hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59 && second >= 0 && second <= 59;
}

/** Parses an ISO-8601 UTC string (0..7 fractional digits) into 100-ns ticks since Unix epoch, or null. */
export function parseUtcTicks(utc: unknown): bigint | null {
  if (typeof utc !== 'string') {
    return null;
  }
  const match = UTC_ISO.exec(utc);
  if (!match) {
    return null;
  }
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = Number(match[6]);
  if (!validCalendarDate(year, month, day) || !validClock(hour, minute, second)) {
    return null;
  }
  const frac7 = (match[7] ?? '').padEnd(7, '0');
  const ms = Date.UTC(year, month - 1, day, hour, minute, second);
  if (!Number.isFinite(ms)) {
    return null;
  }
  // Date.UTC treats years 0..99 as 1900..1999; restore exact year via setUTCFullYear.
  const date = new Date(ms);
  date.setUTCFullYear(year);
  const wholeMs = BigInt(date.getTime());
  const subMs = BigInt(frac7);
  return wholeMs * TICKS_PER_MS + subMs;
}

export function isUtcTimestamp(value: unknown): value is string {
  return parseUtcTicks(value) !== null;
}

/** Exact 100-ns comparison: returns -1, 0, or 1. Throws if either string is invalid. */
export function compareUtc(left: string, right: string): -1 | 0 | 1 {
  const a = parseUtcTicks(left);
  const b = parseUtcTicks(right);
  if (a === null || b === null) {
    throw new Error('Mốc thời gian không hợp lệ.');
  }
  return a < b ? -1 : a > b ? 1 : 0;
}

/** Converts UTC timestamp to `YYYY-MM-DDTHH:mm` (or with `:ss` when seconds != 0) in Vietnam time (UTC+7). */
export function utcToVnInput(utc: string): string {
  const ticks = parseUtcTicks(utc);
  if (ticks === null) {
    return '';
  }
  const wholeMs = Number(ticks / TICKS_PER_MS);
  const vn = new Date(wholeMs + VN_OFFSET_MS);
  const datePart = `${pad(vn.getUTCFullYear(), 4)}-${pad(vn.getUTCMonth() + 1)}-${pad(vn.getUTCDate())}`;
  const timePart = `${pad(vn.getUTCHours())}:${pad(vn.getUTCMinutes())}`;
  const seconds = vn.getUTCSeconds();
  return seconds === 0 ? `${datePart}T${timePart}` : `${datePart}T${timePart}:${pad(seconds)}`;
}

/**
 * Converts a Vietnam local input (`YYYY-MM-DDTHH:mm` or `YYYY-MM-DDTHH:mm:ss`) to ISO-8601 UTC.
 * If `originalUtc` is provided and the input matches `utcToVnInput(originalUtc)`, returns `originalUtc`
 * verbatim so sub-second precision (up to 7 fractional digits) is preserved without loss.
 */
export function vnInputToUtc(input: string, originalUtc?: string | null): string | null {
  const trimmed = input.trim();
  if (!trimmed) {
    return null;
  }
  if (originalUtc && isUtcTimestamp(originalUtc) && trimmed === utcToVnInput(originalUtc)) {
    return originalUtc;
  }
  const match = LOCAL_INPUT.exec(trimmed);
  if (!match) {
    return null;
  }
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = match[6] ? Number(match[6]) : 0;
  if (!validCalendarDate(year, month, day) || !validClock(hour, minute, second)) {
    return null;
  }
  const localDate = new Date(Date.UTC(year, month - 1, day, hour, minute, second));
  localDate.setUTCFullYear(year);
  const utcMs = localDate.getTime() - VN_OFFSET_MS;
  const utc = new Date(utcMs);
  if (utc.getUTCFullYear() < 1) {
    return null;
  }
  return `${pad(utc.getUTCFullYear(), 4)}-${pad(utc.getUTCMonth() + 1)}-${pad(utc.getUTCDate())}`
    + `T${pad(utc.getUTCHours())}:${pad(utc.getUTCMinutes())}:${pad(utc.getUTCSeconds())}.0000000Z`;
}

/** Formats a UTC timestamp in Vietnam time (`DD/MM/YYYY HH:mm`, showing `:ss` when seconds != 0). */
export function formatVnDateTime(utc: string | null | undefined, fallback = '—'): string {
  if (!utc) {
    return fallback;
  }
  const ticks = parseUtcTicks(utc);
  if (ticks === null) {
    return fallback;
  }
  const wholeMs = Number(ticks / TICKS_PER_MS);
  const vn = new Date(wholeMs + VN_OFFSET_MS);
  const base = `${pad(vn.getUTCDate())}/${pad(vn.getUTCMonth() + 1)}/${pad(vn.getUTCFullYear(), 4)}`
    + ` ${pad(vn.getUTCHours())}:${pad(vn.getUTCMinutes())}`;
  const sec = vn.getUTCSeconds();
  return sec === 0 ? base : `${base}:${pad(sec)}`;
}

/** Formats UTC timestamp with exact fractional seconds (for conflict precision readout). */
export function formatVnPrecise(utc: string): string {
  const match = UTC_ISO.exec(utc);
  if (!match) {
    return utc;
  }
  const frac = (match[7] ?? '').replace(/0+$/, '');
  if (!frac) {
    return formatVnDateTime(utc);
  }
  const ticks = parseUtcTicks(utc);
  if (ticks === null) {
    return utc;
  }
  const wholeMs = Number(ticks / TICKS_PER_MS);
  const vn = new Date(wholeMs + VN_OFFSET_MS);
  return `${pad(vn.getUTCDate())}/${pad(vn.getUTCMonth() + 1)}/${pad(vn.getUTCFullYear(), 4)}`
    + ` ${pad(vn.getUTCHours())}:${pad(vn.getUTCMinutes())}:${pad(vn.getUTCSeconds())}.${frac}`;
}

export function formatEntry(value: string) {
  return value.replace(/^(\d\d)(\d\d)(\d{4})(\d\d)(\d\d)$/, '$1/$2/$3 $4:$5');
}

export function localInput(value: string): string {
  const match = /^(\d{1,2})\/(\d{1,2})\/(\d{4})\s+(\d{1,2}):(\d{2})(:\d{2})?$/.exec(formatEntry(value.trim()));
  if (!match || Number(match[3]) < 1000) return '';
  const [, day, month, year, hour, minute, seconds = ''] = match;
  return `${year}-${month.padStart(2, '0')}-${day.padStart(2, '0')}T${hour.padStart(2, '0')}:${minute}${seconds}`;
}

export function normalizeEntry(value: string): string {
  const local = localInput(value);
  if (!vnInputToUtc(local)) return value;
  return local.slice(8, 10) + '/' + local.slice(5, 7) + '/' + local.slice(0, 4) + ' ' + local.slice(11);
}

export interface TimeLimits {
  min?: string;
  minExclusive?: boolean;
  max?: string;
  afterNow?: boolean;
  originalUtc?: string;
}

export function timeLimitIssue(utc: string, { min, minExclusive, max, afterNow }: TimeLimits): string {
  if (min && compareUtc(utc, min) < (minExclusive ? 1 : 0)) {
    return (minExclusive ? 'Chọn sau ' : 'Chọn từ ') + formatVnDateTime(min) + '.';
  }
  if (max && compareUtc(utc, max) > 0) return 'Chọn muộn nhất ' + formatVnDateTime(max) + '.';
  if (afterNow && compareUtc(utc, new Date().toISOString()) <= 0) return 'Chọn thời điểm sau giờ hiện tại.';
  return '';
}

export interface ScheduleDraft {
  selfStartAt: string;
  commonSelfDeadline: string;
  classStartAt: string;
  classDeadline: string;
}

export interface ScheduleValidation {
  utc: {
    selfStartAt: string;
    commonSelfDeadline: string;
    classStartAt: string;
    classDeadline: string;
  } | null;
  errors: Record<string, string>;
}

/** Validates 4 Vietnam-time schedule inputs against C5 ordering: selfStart < commonSelf <= classStart < classDeadline. */
export function validateScheduleDraft(
  draft: ScheduleDraft,
  original?: ScheduleDraft | null,
): ScheduleValidation {
  const errors: Record<string, string> = {};
  const selfStartAt = vnInputToUtc(draft.selfStartAt, original?.selfStartAt);
  const commonSelfDeadline = vnInputToUtc(draft.commonSelfDeadline, original?.commonSelfDeadline);
  const classStartAt = vnInputToUtc(draft.classStartAt, original?.classStartAt);
  const classDeadline = vnInputToUtc(draft.classDeadline, original?.classDeadline);

  if (!selfStartAt) {
    errors['schedule.selfStartAt'] = 'Nhập thời điểm bắt đầu tự đánh giá hợp lệ.';
  }
  if (!commonSelfDeadline) {
    errors['schedule.commonSelfDeadline'] = 'Nhập hạn tự đánh giá chung hợp lệ.';
  }
  if (!classStartAt) {
    errors['schedule.classStartAt'] = 'Nhập thời điểm bắt đầu chấm cấp lớp hợp lệ.';
  }
  if (!classDeadline) {
    errors['schedule.classDeadline'] = 'Nhập hạn chấm cấp lớp hợp lệ.';
  }

  if (selfStartAt && commonSelfDeadline && compareUtc(selfStartAt, commonSelfDeadline) >= 0) {
    errors['schedule.commonSelfDeadline'] = 'Hạn tự đánh giá chung phải sau thời điểm bắt đầu.';
  }
  if (commonSelfDeadline && classStartAt && compareUtc(commonSelfDeadline, classStartAt) > 0) {
    errors['schedule.classStartAt'] = 'Thời điểm bắt đầu chấm lớp phải từ hạn tự đánh giá chung trở đi.';
  }
  if (classStartAt && classDeadline && compareUtc(classStartAt, classDeadline) >= 0) {
    errors['schedule.classDeadline'] = 'Hạn chấm lớp phải sau thời điểm bắt đầu chấm lớp.';
  }

  if (Object.keys(errors).length > 0 || !selfStartAt || !commonSelfDeadline || !classStartAt || !classDeadline) {
    return { utc: null, errors };
  }
  return {
    utc: { selfStartAt, commonSelfDeadline, classStartAt, classDeadline },
    errors,
  };
}
