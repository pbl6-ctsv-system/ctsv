import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import * as reviewModel from '../src/features/mghp/intake/review-model.mjs';
import * as presentation from '../src/features/mghp/presentation.mjs';

function component(name, stubs) {
  const file = new URL('../src/features/mghp/intake/' + name, import.meta.url);
  const code = ts.transpileModule(readFileSync(file, 'utf8'), {compilerOptions: {module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX}}).outputText;
  const module = {exports: {}}, load = createRequire(file);
  vm.runInNewContext(code, {module, exports: module.exports, require: id => id.endsWith('/shared/ui/Feedback') ? {ActionFeedback: () => null} : id in stubs ? stubs[id] : id.endsWith('.css') ? {default: new Proxy({}, {get: (_, key) => key})} : load(id)});
  return module.exports;
}
const render = (Component, props) => renderToStaticMarkup(React.createElement(Component, props));

test('Staff overview hides the training panel and salary statement, keeps the policy, term and other declarations', () => {
  const {DeclarationSummary} = component('DeclarationSummary.tsx', {
    '../presentation.mjs': presentation,
    '../source/TrainingSourcePanel': {TrainingSourcePanel: () => React.createElement('h3', null, 'Dữ liệu học tập từ Đào tạo')},
  });
  const props = {showClaims: false, staffIntake: true,
    application: {policyCode: 'M3', policyName: 'Mồ côi', roundName: 'Đợt 1', semesterName: 'Học kỳ 1'},
    value: {trainingSource: {program: {}}, claims: {}, relatedPeople: [], statements: {firstDegree: true, salariedWhileStudying: true}},
  };
  const html = render(DeclarationSummary, props);
  assert.doesNotMatch(html, /Dữ liệu học tập từ Đào tạo|Đang hưởng lương khi đi học/);
  for (const label of ['Diện miễn giảm', 'M3', 'Đợt 1', 'Học kỳ 1', 'Đang học văn bằng thứ nhất', 'Đã hưởng cùng trình độ']) assert.ok(html.includes(label));
  assert.match(render(DeclarationSummary, {...props, staffIntake: false}), /Đang hưởng lương khi đi học/);
});

function reviewMarkup(withLegacyPaper = false) {
  let index = 0;
  const review = {documents: withLegacyPaper ? [{id: '30', submissionId: '20', requirementId: '40', fileId: '50', checks: [
    {id: '31', kind: 'content', result: 'pass'}, {id: '32', kind: 'validity', result: 'needs_verification'},
  ]}] : [], evaluations: [], onlineChecklist: null, comparisons: [
    {field: 'fullName', declaredValue: 'Nguyễn Văn An', sourceValue: 'Nguyễn Văn Bình', status: 'khac_biet'},
    {field: 'studentCode', declaredValue: '102210188', sourceValue: '102210188', status: 'trung_khop'},
    {field: 'permanentAddress', declaredValue: '34 Phạm Như Xương', sourceValue: null, status: 'khong_co_nguon'},
    {field: 'phoneNumber', declaredValue: '0900000000', sourceValue: null, status: null},
  ]};
  const react = {...React, useState(initial) {index++; return [index === 1 ? review : index === 11 ? '"v1"' : typeof initial === 'function' ? initial() : initial, () => {}];}};
  const {StaffDossierReview} = component('StaffDossierReview.tsx', {
    react, './review-model.mjs': reviewModel, '../presentation.mjs': presentation,
    '../api/MghpPermissions': {useMghpCan: () => true}, '../../../shared/auth/auth-client.mjs': {ApiError: class extends Error {}},
    '../../../shared/api/error-message': {errorMessage: String}, '../../../shared/ui/Alert': {Alert: () => null},
    '../../../shared/ui/pdf': {PdfViewer: () => null}, './OnlineChecklist': {OnlineChecklist: () => null},
    './checklist-model.mjs': {checklistReady: () => false, checklistRequest: () => ({})},
  });
  return render(StaffDossierReview, {client: {}, application: {id: '1', onlineStatus: 'pending', allowedActions: ['review_online'],
    submittedVersions: withLegacyPaper ? [{id: '20'}] : [], supplementRequests: []}, rootTag: '"v1"', refresh() {}, onSupplement() {},
    section: withLegacyPaper ? 'review' : 'info', onSectionChange() {}, overview: React.createElement('h3', null, 'Diện và học kỳ')});
}

test('Staff information is open, labels discrepancies separately and removes redundant paper controls', () => {
  const html = reviewMarkup();
  assert.match(html, /<details[^>]*open[^>]*><summary>Thông tin sinh viên/);
  assert.match(html, /<tr[^>]*data-comparison="different"[^>]*><th>Họ và tên/);
  assert.match(html, /<tr[^>]*data-comparison="matching"[^>]*><th>Mã sinh viên/);
  assert.match(html, /Cần đối chiếu/);
  assert.doesNotMatch(html, /Kiểm tra điều kiện giấy tờ khác/);
});

test('Missing source and unknown results receive the same attention style as differences', () => {
  const html = reviewMarkup();
  assert.match(html, /<tr class="comparisonDifference" data-comparison="unavailable"><th>Địa chỉ thường trú/);
  assert.match(html, /<tr class="comparisonDifference" data-comparison="unavailable"><th>Số điện thoại/);
  assert.doesNotMatch(html, /<tr class="comparisonDifference" data-comparison="matching"/);
});

test('Overview has two subpages and does not mount the PDF workspace before it is opened', () => {
  const html = reviewMarkup();
  assert.match(html, /aria-label="Các phần tổng quan"/);
  assert.match(html, />Thông tin hồ sơ<\/button>/);
  assert.match(html, />Kiểm tra PDF &amp; kết luận<\/button>/);
  assert.ok(html.indexOf('<summary>Thông tin sinh viên') < html.indexOf('<h3>Diện và học kỳ'));
  assert.doesNotMatch(html, /<h3>Kiểm tra PDF<\/h3>|<h3>Kết luận hồ sơ online<\/h3>/);
});

test('Staff summary puts related people before the policy and semester and retains an empty state', () => {
  const {DeclarationSummary} = component('DeclarationSummary.tsx', {
    '../presentation.mjs': presentation, '../source/TrainingSourcePanel': {TrainingSourcePanel: () => null},
  });
  const props = {staffIntake: true, showClaims: false, application: {},
    value: {claims: {}, statements: {}, relatedPeople: [{relation: 'cha', fullName: 'Nguyễn Văn An'}]}};
  const html = render(DeclarationSummary, props);
  assert.ok(html.indexOf('Người liên quan đã kê khai') < html.indexOf('Diện và học kỳ'));
  assert.match(html, /Nguyễn Văn An/);
  assert.match(render(DeclarationSummary, {...props, value: {...props.value, relatedPeople: []}}), /Không có người liên quan được kê khai/);
});

test('A legacy unresolved check stays pending and its Agree PDF action remains available', () => {
  const html = reviewMarkup(true);
  assert.match(html, /data-review-state="pending"/);
  assert.match(html, /0 \/ 1 giấy tờ/);
  assert.match(html, /<button type="button" class="primary">Đồng ý PDF<\/button>/);
});

function fixture({failKind, checks = [], concurrentCheck = null} = {}) {
  let version = 1;
  const writes = [];
  return {writes, client: {async request(path, options = {}) {
    if (options.method === 'POST') {
      assert.equal(options.headers['If-Match'], '"v' + version + '"');
      const body = JSON.parse(options.body);
      writes.push(body);
      if (body.kind === failKind) throw new Error('Check failed');
      version++;
    }
    return {headers: new Headers({ETag: '"v' + version + '"'}), async json() {
      return {documents: [{id: '2', checks: [...checks, ...(concurrentCheck ? [concurrentCheck] : [])]}]};
    }};
  }}};
}

test('Agree PDF resolves existing blocking paper checks with fresh tags, then confirms content', async () => {
  const checks = [
    {id: '11', kind: 'form', result: 'pass'}, {id: '12', kind: 'validity', result: 'needs_verification'},
    {id: '13', kind: 'subject', result: 'fail'}, {id: '14', kind: 'content', result: 'fail'},
  ];
  const f = fixture({checks});
  await reviewModel.acceptPdfReview(f.client, '1', {id: '2', checks}, '"v1"');
  assert.deepEqual(f.writes.map(w => w.kind), ['validity', 'subject', 'content']);
  assert.deepEqual(f.writes.map(w => w.replacesCheckId), ['12', '13', '14']);
  assert.ok(f.writes.every(w => w.result === 'pass' && w.note === null));
});

test('A paper without old failed checks uses the existing single content check; never checks hard copy', async () => {
  const f = fixture();
  await reviewModel.acceptPdfReview(f.client, '1', {id: '2', checks: [{id: '15', kind: 'hard_copy', result: 'not_received'}]}, '"v1"');
  assert.deepEqual(f.writes.map(w => w.kind), ['content']);
});

test('Failed check stops the combined action, without confirming content or silently retrying', async () => {
  const f = fixture({failKind: 'validity'});
  await assert.rejects(reviewModel.acceptPdfReview(f.client, '1', {id: '2', checks: [{id: '12', kind: 'validity', result: 'fail'}]}, '"v1"'), /Check failed/);
  assert.equal(f.writes.length, 1);
  assert.equal(f.writes[0].kind, 'validity');
});

test('Another specialist changing content between checks stops instead of adopting their new version', async () => {
  const checks = [{id: '12', kind: 'validity', result: 'fail'}];
  const f = fixture({checks, concurrentCheck: {id: '99', kind: 'content', result: 'fail'}});
  await assert.rejects(reviewModel.acceptPdfReview(f.client, '1', {id: '2', checks}, '"v1"'), error => error.status === 412);
  assert.deepEqual(f.writes.map(w => w.kind), ['validity']);
});

test('A later failed check preserves earlier writes and never proceeds to content approval', async () => {
  const checks = [{id: '11', kind: 'form', result: 'fail'}, {id: '12', kind: 'validity', result: 'fail'}];
  const f = fixture({checks, failKind: 'validity'});
  await assert.rejects(reviewModel.acceptPdfReview(f.client, '1', {id: '2', checks}, '"v1"'), /Check failed/);
  assert.deepEqual(f.writes.map(w => w.kind), ['form', 'validity']);
});
