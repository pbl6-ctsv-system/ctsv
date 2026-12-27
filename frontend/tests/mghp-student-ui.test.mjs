import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import {randomUUID} from 'node:crypto';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import {mghpPersonalMenus} from '../src/features/mghp/api/navigation.mjs';
import * as declarationModel from '../src/features/mghp/intake/declaration-model.mjs';
import * as evidenceModel from '../src/features/mghp/evidence/model.mjs';
import * as presentation from '../src/features/mghp/presentation.mjs';

function component(relativePath, stubs) {
  const file = new URL('../src/features/mghp/' + relativePath, import.meta.url);
  const code = ts.transpileModule(readFileSync(file, 'utf8'), {
    compilerOptions: {module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX},
  }).outputText;
  const module = {exports: {}}, load = createRequire(file);
  vm.runInNewContext(code, {
    module, exports: module.exports, crypto: {randomUUID},
    require: id => id.endsWith('/shared/ui/Feedback') ? {ActionFeedback: () => null} : id in stubs ? stubs[id] : id.endsWith('.css') ? {default: {}} : load(id),
  });
  return module.exports;
}

const render = (Component, props) => renderToStaticMarkup(React.createElement(Component, props));
const nullComponent = () => null;
const sourceStub = ({source}) => React.createElement('section', {'aria-label': 'Dữ liệu học tập từ Đào tạo'}, source?.program?.name);
const context = {
  student: {studentCode: '102210188'}, sourceStatus: 'ready', sourceMode: 'sis', sourceReference: 'source-1',
  trainingSource: {program: {name: 'Công nghệ thông tin'}}, studyProcesses: [],
  round: {id: '1', name: 'Đợt tiếp nhận', semesterId: '2'}, suggestedClaims: {studentCode: '102210188', managementUnitId: '8'},
  policyVersions: [{id: '3', policyId: '4', name: 'M6', documentGroups: [{id: '5', name: 'Cư trú', minimumRequired: 1,
    documents: [{id: '6', name: 'Giấy cư trú cha hoặc mẹ', evidenceSubject: 'cha_hoac_me'}]}]}],
};

function declaration() {
  return component('intake/DeclarationForm.tsx', {
    '../source/model.mjs': {declarationIdentity: () => ({sourceReference: 'source-1'})},
    '../source/TrainingSourcePanel': {TrainingSourcePanel: sourceStub},
    './declaration-model.mjs': declarationModel,
    '../presentation.mjs': presentation,
    '../../../shared/api/error-message': {errorMessage: String},
    '../../../shared/ui/Alert': {Alert: ({children}) => React.createElement('p', {role: 'alert'}, children)},
    '../../../shared/auth/auth-client.mjs': {ApiError: class extends Error {}},
    '../../../shared/ui/DirectoryPicker': {DirectoryPicker: ({label, value, required}) => React.createElement('label', null, label,
      React.createElement('select', {defaultValue: value, required}, React.createElement('option', {value}, 'Danh mục')))},
  }).DeclarationForm;
}

test('Student navigation keeps every personal destination and identifies the active page', () => {
  const {StudentWorkspace} = component('components/StudentWorkspace.tsx', {
    '../../../shared/ui/kit': {SplitWorkspace: ({children}) => children},
    '../../../shared/ui/Icon': {Icon: nullComponent},
    '../api/navigation.mjs': {mghpPersonalMenus},
  });
  const html = render(StudentWorkspace, {selectedSlug: 'minh-chung', historyOnly: true, onNavigate() {}, children: 'Nội dung'});
  for (const menu of mghpPersonalMenus) assert.ok(html.includes('href="/ca-nhan/mghp/' + menu.slug + '"'));
  assert.equal((html.match(/aria-current="page"/g) ?? []).length, 1);
  assert.match(html, /role="status"/);
  assert.match(html, /Nội dung/);
});

test('Student declaration retains all identity, directory, policy and statement controls', () => {
  const html = render(declaration(), {context, initial: null, existing: [], target: null, busy: false, client: {}, onUpload() {}, onSubmit() {}, onCancel() {}});
  for (const label of ['Họ tên', 'CCCD', 'Ngày sinh', 'Nơi sinh', 'Giới tính', 'Dân tộc', 'Lớp', 'Mã sinh viên', 'Khóa học', 'Địa chỉ thường trú', 'Số điện thoại',
    'Bạn thuộc diện miễn giảm nào?', 'Đang học văn bằng thứ nhất', 'Đang hưởng lương khi đi học', 'Đọc lại dữ liệu Đào tạo', 'Hủy kê khai', 'Tiếp tục']) assert.ok(html.includes(label), label);
  assert.doesNotMatch(html, /aria-label="Quá trình học"/);
  assert.match(html, /readOnly=""/);
  assert.match(html, /Tôi cam kết lời khai đúng sự thật/);
  assert.match(html, /data-form-step="0"/);
  assert.match(html, /data-form-step="1"/);
  assert.match(html, /data-form-step="2"/);
});

test('Prefilled supplement keeps old PDF, parent links, and optional workplace information', () => {
  const html = render(declaration(), {
    context, initial: {claims: {fullName: 'Nguyễn Văn An'}, statements: {firstDegree: true}, requestedSemesters: [{semesterId: '2'}],
      relatedPeople: [{relation: 'cha', fullName: 'Nguyễn Văn Bình'}, {relation: 'me', fullName: 'Trần Thị Mai'}]},
    existing: [{requirementId: '6', fileId: '77', relatedPersonIndex: 1}], target: {studyProcessId: null, policyVersionId: '3'},
    busy: false, client: {}, onUpload() {}, onSubmit() {}, onCancel() {},
  });
  for (const value of ['Nguyễn Văn An', 'Nguyễn Văn Bình', 'Trần Thị Mai', 'value="77"', 'PDF cho Giấy cư trú cha hoặc mẹ',
    'Cha hoặc mẹ trên Giấy cư trú cha hoặc mẹ', 'Tên nơi công tác', 'Tình trạng công tác', 'Đơn vị công tác', 'Thêm người liên quan', 'Bỏ người liên quan 1']) assert.ok(html.includes(value), value);
});

test('Compact dossier keeps submitted claims and source accessible in disclosures', () => {
  const {DeclarationSummary} = component('intake/DeclarationSummary.tsx', {
    '../presentation.mjs': presentation, '../source/TrainingSourcePanel': {TrainingSourcePanel: sourceStub},
  });
  const html = render(DeclarationSummary, {
    compact: true, application: {id: '1', policyCode: 'M2', policyName: 'Khuyết tật', roundName: 'Đợt 1', semesterName: 'Học kỳ 1'},
    value: {claims: {fullName: 'Nguyễn Văn An'}, relatedPeople: [], statements: {firstDegree: true}, trainingSource: context.trainingSource},
  });
  assert.match(html, /<details[^>]*><summary>Thông tin đã kê khai/);
  assert.match(html, /Nguyễn Văn An/);
  assert.match(html, /Công nghệ thông tin/);
  assert.ok(html.indexOf('Diện và học kỳ') < html.indexOf('Thông tin đã kê khai'));
});

test('Student response preview permits two supplied PDFs and one missing paper, without satisfying it', () => {
  let index = 0;
  const values = {1: {a: {mode: 'provided', fileId: '7', name: 'Giấy X.pdf'}, b: {mode: 'provided', fileId: '8', name: 'Giấy Y.pdf'}}, 2: true};
  const react = {...React, useState(initial) {index++; return [index in values ? values[index] : typeof initial === 'function' ? initial() : initial, () => {}];}};
  const {EvidenceStudentResponse} = component('evidence/EvidenceStudentResponse.tsx', {
    react, './model.mjs': evidenceModel, '../api/MghpPermissions': {useMghpCan: () => true},
    '../../../shared/ui/pdf': {PdfViewer: nullComponent}, '../signing/SigningDialog': {SigningDialog: ({children}) => React.createElement('div', {role: 'dialog'}, children)},
  });
  const items = ['a', 'b', 'c'].map((id, i) => ({id, duty: {typeName: ['Giấy X', 'Giấy Y', 'Giấy Z'][i], reason: 'Cập nhật theo yêu cầu'}}));
  const html = render(EvidenceStudentResponse, {api: {}, client: {}, resource: {data: {status: 'open', canRespond: true, items}}, busy: false, run() {}, changed() {}});
  assert.match(html, /2 \/ 3 giấy đã chuẩn bị/);
  assert.match(html, /Còn 1 giấy chưa cung cấp/);
  assert.match(html, /Giấy Z: Chưa cung cấp/);
  assert.match(html, /Gửi chính thức/);
  assert.doesNotMatch(html, /type="file"[^>]*required/);
  assert.match(html, /Sau khi gửi, bạn không thể sửa/);
});

test('Student response already sent is read-only and cannot upload or resubmit', () => {
  const {EvidenceStudentResponse} = component('evidence/EvidenceStudentResponse.tsx', {
    './model.mjs': evidenceModel, '../api/MghpPermissions': {useMghpCan: () => true},
    '../../../shared/ui/pdf': {PdfViewer: nullComponent}, '../signing/SigningDialog': {SigningDialog: nullComponent},
  });
  const html = render(EvidenceStudentResponse, {resource: {data: {status: 'responded', canRespond: false, items: []}}});
  assert.match(html, /Nội dung đã gửi không thể sửa/);
  assert.doesNotMatch(html, /type="file"|<button/);
});

test('Personal request cards preserve deadline, semester, document count and processing outcome', () => {
  let index = 0;
  const react = {...React, useState(initial) {index++; return [index === 1 ? {totalElements: 1, items: [{id: '1', applicationCode: 'HS-001',
    reason: 'Bổ sung giấy xác nhận', policyCode: 'M4', status: 'completed', semesterName: 'Học kỳ 1', academicYear: '2026–2027',
    deadline: '2026-12-28T10:00:00Z', itemCount: 2, outcome: 'partly_unsatisfied'}]} : index === 3 ? false : typeof initial === 'function' ? initial() : initial, () => {}];}};
  const {EvidenceDashboard} = component('evidence/EvidenceDashboard.tsx', {
    react, '../api/MghpPermissions': {useMghpCan: () => false}, '../presentation.mjs': presentation, './model.mjs': evidenceModel,
    '../../../shared/api/error-message': {errorMessage: String},
    './EvidenceShared': {Badge: ({state}) => React.createElement('span', null, evidenceModel.stateLabels[state]), day: String},
  });
  const html = render(EvidenceDashboard, {api: {}, own: true, go() {}, run() {}, failed() {}, busy: false});
  for (const value of ['HS-001', 'M4', 'Bổ sung giấy xác nhận', 'Học kỳ 1', '2026–2027', '2 loại giấy', '28/12/26', 'còn giấy chưa đáp ứng', 'Xem yêu cầu']) assert.ok(html.includes(value), value);
  assert.doesNotMatch(html, /Ghi nhận cập nhật giấy|Rà soát giấy đến kỳ|MSSV hoặc họ tên/);
});
