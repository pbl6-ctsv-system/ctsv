import type { Schedule } from '../api/rounds';

const vietnam = 'Asia/Ho_Chi_Minh';
const localPattern =
  /^([0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-5][0-9])(?::([0-5][0-9])(?:\.([0-9]{1,7}))?)?$/;
const utcPattern = /^([0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9])(?:\.([0-9]{1,9}))?Z$/;
const fields = ['selfStartAt', 'commonSelfDeadline', 'classStartAt', 'classDeadline'] as const;

const vietnamParts = new Intl.DateTimeFormat('en-GB', {
  timeZone: vietnam,
  calendar: 'iso8601',
  numberingSystem: 'latn',
  hourCycle: 'h23',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
});

const vietnamDisplay = new Intl.DateTimeFormat('vi-VN', {
  timeZone: vietnam,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
});

const vietnamMinuteDisplay = new Intl.DateTimeFormat('vi-VN', {
  timeZone: vietnam,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

export class RoundTimeError extends Error {
  readonly field: keyof Schedule;

  constructor(field: keyof Schedule, message: string) {
    super(message);
    this.field = field;
  }
}

function validWholeSecond(value: string) {
  const millis = Date.parse(value + 'Z');
  return !value.startsWith('0000') && Number.isFinite(millis) &&
    new Date(millis).toISOString().slice(0, 19) === value;
}

export function isRoundUtcTime(value: unknown): value is string {
  if (typeof value !== 'string') {
    return false;
  }
  const match = utcPattern.exec(value);
  return match !== null && validWholeSecond(match[1]);
}

function vietnamSecond(millis: number): string {
  const parts = Object.fromEntries(vietnamParts.formatToParts(millis).map(part => [part.type, part.value]));
  return parts.year.padStart(4, '0') + '-' + parts.month + '-' + parts.day +
    'T' + parts.hour + ':' + parts.minute + ':' + parts.second;
}

export function toVietnamInput(utc: string): string {
  const millis = Date.parse(utc);
  const second = vietnamSecond(millis);
  const fraction = new Date(millis).toISOString().slice(20, 23).replace(/0+$/, '');
  if (fraction) {
    return second + '.' + fraction;
  }
  return second.endsWith(':00') ? second.slice(0, 16) : second;
}

export function needsSubMinuteStep(local: string): boolean {
  return local.length > 16;
}

export function fromVietnamInput(local: string): string | null {
  const match = localPattern.exec(local);
  if (!match) {
    return null;
  }
  const second = match[1] + ':' + (match[2] ?? '00');
  if (!validWholeSecond(second)) {
    return null;
  }
  const localWallTime = Date.parse(second + 'Z');
  const guess = localWallTime - 7 * 60 * 60 * 1000;
  const zoneOffset = Date.parse(vietnamSecond(guess) + 'Z') - guess;
  const instant = localWallTime - zoneOffset;
  if (vietnamSecond(instant) !== second) {
    return null;
  }
  const utc = new Date(instant).toISOString().slice(0, 19) + '.'
    + (match[3] ?? '').padEnd(3, '0').replace(/([0-9]{3,}?)0+$/, '$1') + 'Z';
  return isRoundUtcTime(utc) ? utc : null;
}

export function displayVietnamTime(utc: string | null, precise = false): string {
  if (!utc) {
    return '—';
  }
  const instant = new Date(utc);
  const match = utcPattern.exec(utc);
  const fraction = precise ? match?.[2]?.replace(/0+$/, '') : null;
  if (fraction) {
    return vietnamDisplay.formatToParts(instant)
      .map(({ type, value }) => type === 'second' ? value + ',' + fraction : value)
      .join('');
  }
  if (!precise && instant.getUTCSeconds() === 0) {
    return vietnamMinuteDisplay.format(instant);
  }
  return vietnamDisplay.format(instant);
}

function orderKey(utc: string): string {
  const fraction = utc.slice(19, -1).replace('.', '');
  return utc.slice(0, 19) + fraction.padEnd(9, '0');
}

export function makeSchedule(local: Schedule, original?: Schedule): Schedule {
  const result = { ...local };
  for (const field of fields) {
    const value = fromVietnamInput(local[field]);
    if (value === null) {
      throw new RoundTimeError(field, 'Nhập ngày và giờ Việt Nam hợp lệ.');
    }

    // The HTML control displays up to milliseconds. Reuse the exact server
    // timestamp when the visible value is unchanged, including hidden digits.
    const prior = original?.[field];
    result[field] = prior && value === fromVietnamInput(toVietnamInput(prior)) ? prior : value;
  }
  if (orderKey(result.selfStartAt) >= orderKey(result.commonSelfDeadline)) {
    throw new RoundTimeError('commonSelfDeadline', 'Hạn tự đánh giá phải sau giờ bắt đầu.');
  }
  if (orderKey(result.commonSelfDeadline) > orderKey(result.classStartAt)) {
    throw new RoundTimeError('classStartAt', 'Giờ bắt đầu chấm lớp phải từ hạn tự đánh giá trở đi.');
  }
  if (orderKey(result.classStartAt) >= orderKey(result.classDeadline)) {
    throw new RoundTimeError('classDeadline', 'Hạn chấm lớp phải sau giờ bắt đầu.');
  }
  return result;
}
