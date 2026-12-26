import assert from 'node:assert/strict';
import test from 'node:test';
import * as workflow from '../src/features/drl/rounds/roundWorkflow.ts';

test('round tabs follow lifecycle and independent permissions, preserving published links', () => {
  const full = { canManage: true, canReview: true, canAdjust: true, canReadRound: true, canApprove: false };
  assert.deepEqual(workflow.workspaceTabs('DRAFT', full), ['danh-sach-xet', 'phan-cong', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', full),
    ['cong-bo', 'danh-sach-xet', 'phan-cong', 'ban-giao', 'dieu-chinh', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', { canManage: true }), ['danh-sach-xet', 'phan-cong', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', { canAdjust: true }), ['dieu-chinh', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', { canReview: true }), ['ban-giao', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', { canApprove: true }), ['cong-bo','ban-giao','dieu-chinh']);
  const deputy = { canApprove:true, canReadRound:true };
  assert.deepEqual(workflow.workspaceTabs('OPEN', deputy), ['cong-bo','danh-sach-xet','phan-cong','ban-giao','dieu-chinh']);
  assert.deepEqual(workflow.workspaceTabs('DRAFT', deputy), ['danh-sach-xet','phan-cong']);
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED', {canApprove:true}), ['dieu-chinh','ban-giao']);
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED', deputy), ['dieu-chinh','ban-giao','phan-cong']);
  assert.deepEqual(workflow.workspaceTabs('OPEN', {...full,canApprove:true}), workflow.workspaceTabs('OPEN',full));
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED', full),
    ['dieu-chinh', 'ban-giao', 'phan-cong', 'lich']);
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED',{canManage:true}),['danh-sach-xet','phan-cong','lich']);
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED',{canReadRound:true}),['cong-bo','lich']);
  assert.deepEqual(workflow.workspaceTabs('PUBLISHED',{canReview:true}),['ban-giao','lich']);
});

const clean = { lich: false, 'danh-sach-xet': false, 'phan-cong': false };
const ready = { ballotCount: 10, status: 'DRAFT', opening: { started: false, expired: false }, allowedActions: ['open'] };

test('an empty round sends the manager to the roster, even without loaded assignments', () => {
  assert.deepEqual(workflow.openingIssues(clean, 0, false, 0).map(issue => issue.tab), ['danh-sach-xet']);
});

test('one action per affected tab, giving pending edits precedence over old data', () => {
  const dirty = { ...clean, 'danh-sach-xet': true, 'phan-cong': true };
  const issues = workflow.openingIssues(dirty, 0, true, 4);
  assert.deepEqual(issues.map(issue => issue.tab), ['lich', 'danh-sach-xet', 'phan-cong']);
  assert.match(issues[2].message, /chưa lưu/);
});

test('a missing current overview or stale tag never enables the opening command', () => {
  const tag = '"current"';
  assert.equal(workflow.canConfirmOpening({ detail: ready, etag: tag }), true);
  assert.equal(workflow.canConfirmOpening({ detail: { ...ready, opening: { started: true, expired: false } }, etag: tag }), true);
  for (const delta of [{ status: 'OPEN' }, { opening: undefined }, { opening: { expired: true } }, { ballotCount: 0 }, { allowedActions: [] }]) {
    assert.equal(workflow.canConfirmOpening({ detail: { ...ready, ...delta }, etag: tag }), false);
  }
  assert.equal(workflow.canConfirmOpening({ detail: ready, etag: null }), false);
});

test('save redirects once even if the original list was cleared and rebuilt', () => {
  assert.equal(workflow.afterRosterSave('DRAFT', { firstSave: true, addedCount: 10 }), 'phan-cong');
  assert.equal(workflow.afterRosterSave('DRAFT', { firstSave: true, addedCount: 0 }), 'danh-sach-xet');
  assert.equal(workflow.afterRosterSave('DRAFT', { firstSave: false, addedCount: 10 }), 'danh-sach-xet');
  assert.equal(workflow.afterRosterSave('OPEN', { firstSave: false, addedCount: 12 }), 'danh-sach-xet');
});

test('round labels match role and status without granting access', () => {
  const deputy = { canReadRound: true, canApprove: true };
  assert.equal(workflow.canViewAssignments(deputy), true);
  assert.equal(workflow.canViewAssignments({ canApprove: true }), false);
  assert.equal(workflow.workspaceLabels('OPEN', deputy)['dieu-chinh'], 'Rà soát điểm');
  assert.equal(workflow.workspaceLabels('OPEN', { canAdjust: true })['dieu-chinh'], 'Điều chỉnh điểm');
  assert.equal(workflow.workspaceLabels('PUBLISHED', deputy)['dieu-chinh'], 'Kết quả đợt');
  assert.equal(workflow.workspaceLabels('DRAFT', { canManage: true }).lich, 'Thiết lập');
});
