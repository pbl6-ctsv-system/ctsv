import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import * as model from '../src/features/foundation/authz/authzAdminModel.ts';
import * as visibility from '../src/features/foundation/authz/permissionVisibility.mjs';

function component(name) {
  const file = new URL('../src/features/foundation/authz/' + name, import.meta.url);
  const code = ts.transpileModule(readFileSync(file, 'utf8'), {
    compilerOptions: {module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX},
  }).outputText;
  const module = {exports: {}}, load = createRequire(file);
  const stubs = {
    './permissionVisibility.mjs': visibility,
    './authzAdminModel': model,
    './authzAdminApi': {},
    './AuthzAdminComponents': {},
    '../../../shared/ui/kit': {kitStyles: {}},
    '../../../shared/ui/Icon': {Icon: () => null},
    '../../../shared/api/error-message': {errorMessage: () => ''},
  };
  vm.runInNewContext(code, {module, exports: module.exports,
    require: id => id in stubs ? stubs[id] : id.endsWith('.css') ? {default: {}} : load(id)});
  return module.exports;
}

const permissions = [
  {permissionCode: 'ctsv.users.manage', granted: true, locked: false, permissionActive: true, requiredScope: 'GLOBAL'},
  {permissionCode: 'ctsv.signing.support', granted: true, locked: false, permissionActive: true, requiredScope: 'GLOBAL'},
];

test('grant preview renders only visible permissions without changing the complete template', () => {
  const {GrantPermissionPreview} = component('GrantFormSections.tsx');
  const template = {permissions};
  const html = renderToStaticMarkup(React.createElement(GrantPermissionPreview, {
    roleActive: true, template, uncheckedCodes: new Set(), busy: false,
    permissionsOpen: true, setPermissionsOpen() {}, togglePermission() {}, onRetry() {},
  }));
  assert.match(html, /ctsv.users.manage/);
  assert.doesNotMatch(html, /ctsv.signing.support|Hỗ trợ ký số/);
  assert.equal((html.match(/type="checkbox"/g) ?? []).length, 1);
  assert.equal(template.permissions.length, 2);
  assert.deepEqual(model.buildCreateGrantDeniedCodes(template.permissions, []), []);
});

test('matrix totals exclude the hidden permission while the full allowed snapshot is preserved', () => {
  const {MatrixTable} = component('MatrixTable.tsx');
  const key = model.matrixPairKey('admin_ctsv', 'CTSV');
  const allowed = new Set(permissions.map(p => p.permissionCode));
  const noop = () => {};
  const html = renderToStaticMarkup(React.createElement(MatrixTable, {
    activeModules: ['CTSV'], directRoles: [{roleCode: 'admin_ctsv', name: 'Admin', active: true, supportedModuleCodes: ['CTSV']}], assignedRoles: [],
    pairs: {[key]: {permissions}}, allowedByPair: {[key]: allowed}, moduleStatus: {CTSV: 'loaded'}, moduleErrors: {},
    expandedModules: {}, filteredModuleRows: {CTSV: [{code: 'ctsv.users.manage'}]}, editingRoles: {admin_ctsv: true},
    hasActiveFilters: false, moduleFilter: 'ALL', dirtyByModule: {}, dirtyByRole: {}, dirtyPairMap: new Map(),
    onToggleRoleEdit: noop, allExpanded: false, onToggleAllModules: noop, onToggleModule: noop,
    onRetryModule: noop, onTogglePairAll: noop, onToggleCell: noop, readOnly: false,
  }));
  assert.match(html, /1\/1/);
  assert.doesNotMatch(html, /2\/2|ctsv.signing.support|Hỗ trợ ký số/);
  assert.equal(allowed.has('ctsv.signing.support'), true);
});
