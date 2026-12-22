import assert from 'node:assert/strict';

const flat = text => text.replace(/\s+/g, ' ');

export function verifySummary(text, roster, extensionBallotId) {
  const summary = flat(text);
  for (const [index, row] of roster.entries()) {
    const from = summary.indexOf(row.studentCode), next = roster[index + 1];
    const to = next ? summary.indexOf(next.studentCode, from + row.studentCode.length) : summary.indexOf('Tổng số sinh viên:', from);
    assert.ok(from >= 0 && to > from, 'Summary omitted or reordered a source student code.');
    const printed = summary.slice(from, to);
    assert.ok(printed.includes(flat(row.studentName)), 'Summary row omitted the source full name.');
    assert.ok(printed.includes(flat(row.trainingClassName)), 'Summary row omitted the snapped training class.');
    const expected = row.ballotId === extensionBallotId ? '2,4' : '0,0';
    assert.equal(/\s(\d+,\d) Kém(?:\s|$)/u.exec(printed)?.[1], expected, 'Summary row printed a different locked class total or rating.');
  }
}

export function verifyAttendance(meeting, pages, roster) {
  const absent = meeting.slice(meeting.indexOf('II. Danh sách sinh viên vắng mặt:'), meeting.indexOf('III. Kết quả đánh giá:'));
  // V5 repeats the two centered headings on every page. MSSV and its
  // left-aligned X share a baseline, even when the name spans several lines.
  const marks = new Map();
  const center = item => item.transform[4] + item.width / 2;
  for (const items of pages.values()) {
    const excused = items.find(item => item.str?.trim() === 'Có phép');
    if (!excused) continue;
    const unexcused = items.find(item => item.str?.trim().startsWith('Không') && Math.abs(item.transform[5] - excused.transform[5]) < .1);
    assert.ok(unexcused && center(unexcused) > center(excused), 'Missing attendance column headings.');
    const width = center(unexcused) - center(excused);
    for (const mark of items.filter(item => item.str?.trim() === 'X')) {
      const row = items.find(item => Math.abs(item.transform[5] - mark.transform[5]) < .1 &&
        roster.some(student => student.studentCode === item.str?.trim()));
      assert.ok(row && !marks.has(row.str.trim()), 'Missing student code or duplicate attendance mark.');
      const column = Math.round((center(mark) - center(excused)) / width);
      marks.set(row.str.trim(), column);
    }
  }
  for (const [index, row] of roster.entries()) {
    assert.equal(absent.includes(row.studentCode), index % 3 !== 0, 'Minutes attendance list differs from saved full-roster attendance.');
    if (index % 3 !== 0) {
      assert.ok(absent.includes(flat(row.studentName)), 'Minutes omitted an absent student full name.');
      assert.ok(marks.get(row.studentCode) === index % 3 - 1, 'Minutes printed a mark in the wrong absence column.');
    } else assert.ok(!marks.has(row.studentCode), 'Present student has an absence mark.');
  }
}
