import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const workflow = await import('../src/features/drl/rounds/roundWorkflow.ts');
resolver.deregister();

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
