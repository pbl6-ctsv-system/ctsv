import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

// Vite resolves extensionless TypeScript imports. Node's native test loader needs the suffix.
const model = await importTs('../src/features/drl/forms/formModel.ts');
const api = await importTs('../src/features/drl/api/forms.ts');
const { formChanges, groupBalance } = await importTs('../src/features/drl/forms/formChanges.ts');

test('BM compares by stable keys and uses tenths without rounding', () => {
  const before = model.newForm();
  before.maxScore = '20';
  before.groups[0].maxScore = '20,0';
  const draft = structuredClone(before);
  draft.maxScore = '20.0';
  assert.deepEqual(formChanges(before, draft), []);
  draft.groups[0].maxScore = '17.7';
  draft.groups[0].criteria[0].content = 'Đã sửa';
  assert.equal(groupBalance(draft).difference, -23);
  assert.equal(formChanges(before, draft).length, 2);
  draft.groups[0].maxScore = '17.70';
  assert.equal(groupBalance(draft).difference, undefined);
  draft.groups = [model.emptyGroup('1')];
  assert.deepEqual(formChanges(before,draft).map(c=>c.kind).sort(),['Bỏ','Thêm']);
});


test('a blank form starts with one scoring row and threshold zero without sharing changes', () => {
  const draft = model.newForm();
  assert.match(draft.formCode, /^RL-[0-9A-F]{12}$/);
  assert.equal(draft.groups[0].criteria[0].criterionCode, 'D001');
  assert.equal(draft.groups.length, 1);
  assert.equal(draft.groups[0].criteria.length, 1);
  assert.equal(draft.groups[0].criteria[0].kind, 'SCORING');
  assert.equal(typeof draft.groups[0].key, 'string');
  assert.equal(typeof draft.groups[0].criteria[0].key, 'string');
  assert.equal(draft.ratingThresholds.length, 1);
  assert.equal(draft.ratingThresholds[0].minScore, '0,0');
  assert.equal(draft.ratingThresholds[0].label, '');
  assert.equal(typeof draft.ratingThresholds[0].key, 'string');
  draft.groups[0].criteria[0].content = 'Chuyên cần';
  const second = model.newForm();
  assert.notEqual(second.formCode, draft.formCode);
  assert.equal(second.groups[0].criteria[0].content, '');
  assert.notEqual(second.groups[0].key, draft.groups[0].key);
});


test('adding a group starts its row order at one independently of appended siblings', () => {
  const siblingOrders = [{ displayOrder: '1' }, { displayOrder: '18' }];
  assert.equal(model.nextOrder(siblingOrders), '19');
  assert.equal(model.nextOrder([...siblingOrders, { displayOrder: '2147483647' }]), '2');
  const group = model.emptyGroup('7');
  assert.equal(group.displayOrder, '7');
  assert.equal(group.criteria.length, 1);
  assert.equal(group.criteria[0].displayOrder, '1');
  const row = model.emptyRow('4', [{ criterionCode: 'd004' }, { criterionCode: 'D005' }]);
  assert.equal(row.criterionCode, 'D006');
  assert.equal(row.displayOrder, '4');
  assert.equal(row.kind, 'SCORING');
  assert.equal(row.parentCriterionCode, '');
});

const detail = {
  formVersionId: '9007199254740993', formCode: 'RL', title: 'Bản thử', formVersion: 2,
  baseFormVersionId: '1', baseFormVersion: 1, maxScore: '7.2', allowedActions: ['adjust'], generalInstructions: null,
  groups: [{
    groupId: '3', name: 'Học tập', displayOrder: 10, maxScore: '7.2',
    criteria: [
      { criterionCode: 'G', criterionId: '9007199254740992', kind: 'GUIDANCE', displayOrder: 2,
        content: '  Giải thích\nđiểm  ', outlineLabel: null, maxScore: null, parentCriterionId: '9007199254740993' },
      { criterionCode: 'A', criterionId: '9007199254740993', kind: 'SCORING', displayOrder: 4,
        content: 'Chuyên cần', outlineLabel: 'a)', maxScore: '7.2', parentCriterionId: null },
    ],
  }],
  ratingThresholds: [{ minScore: '0.0', label: 'Đạt' }],
};

test('deriving resolves parent IDs losslessly, including a later parent, and detaches the original tree', () => {
  const draft = model.deriveForm(detail);
  assert.equal(draft.formCode, 'RL');
  assert.equal(draft.generalInstructions, '');
  assert.equal(draft.groups[0].displayOrder, '10');
  const { key: rowKey, ...rowFields } = draft.groups[0].criteria[0];
  assert.ok(rowKey.startsWith('row-'));
  assert.deepEqual(rowFields, {
    criterionCode: 'G', kind: 'GUIDANCE', displayOrder: '2', content: '  Giải thích\nđiểm  ',
    outlineLabel: '', maxScore: '', parentCriterionCode: 'A',
  });
  draft.groups[0].criteria[1].content = 'Đã đổi';
  draft.ratingThresholds[0].label = 'Mới';
  assert.equal(detail.groups[0].criteria[1].content, 'Chuyên cần');
  assert.equal(detail.ratingThresholds[0].label, 'Đạt');
});

test('preparing a derivative preserves content and order but emits no IDs, versions or source code', () => {
  const draft = model.deriveForm(detail);
  draft.groups[0].criteria[1].maxScore = '7,2';
  draft.groups[0].criteria[1].criterionCode = ' A ';
  const { body, errors } = model.prepareForm(draft, true);
  assert.deepEqual(errors, {});
  assert.deepEqual(body, {
    title: 'Bản thử', maxScore: '7.2', generalInstructions: null,
    groups: [{
      name: 'Học tập', maxScore: '7.2', displayOrder: 10,
      criteria: [
        { criterionCode: 'G', kind: 'GUIDANCE', displayOrder: 2, content: '  Giải thích\nđiểm  ',
          outlineLabel: null, maxScore: null, parentCriterionCode: 'A' },
        { criterionCode: 'A', kind: 'SCORING', displayOrder: 4, content: 'Chuyên cần',
          outlineLabel: 'a)', maxScore: '7.2', parentCriterionCode: null },
      ],
    }],
    ratingThresholds: [{ minScore: '0.0', label: 'Đạt' }],
  });
  assert.equal(draft.groups[0].criteria[1].maxScore, '7,2');
  draft.formCode = '  RL\u0085';
  assert.deepEqual(model.prepareForm(draft, false).body, { formCode: 'RL', ...body });
});

function expectInvalid(draft, path) {
  const { body, errors } = model.prepareForm(draft, false);
  assert.ok(errors[path], 'Missing error at ' + path);
  assert.equal(body, undefined, 'invalid forms must never be submitted');
}

test('required fields and length limits point at the original row, including UTF-16 code lengths', () => {
  const draft = model.deriveForm(detail);
  draft.title = ' \n ';
  draft.formCode = '😄'.repeat(33);
  draft.groups[0].name = 'x'.repeat(513);
  draft.groups[0].criteria[1].criterionCode = '';
  draft.groups[0].criteria[1].outlineLabel = 'a'.repeat(33);
  draft.groups[0].criteria[0].content = ' ';
  draft.ratingThresholds[0].label = '';
  for (const path of ['title', 'formCode', 'groups[0].name', 'groups[0].criteria[1].criterionCode',
    'groups[0].criteria[1].outlineLabel', 'groups[0].criteria[0].content', 'ratingThresholds[0].label']) {
    expectInvalid(draft, path);
  }
  draft.groups = [];
  expectInvalid(draft, 'groups');
});

test('groups and rows keep independent positive integer order and local parent codes', () => {
  const draft = model.deriveForm(detail);
  draft.groups.push(structuredClone(draft.groups[0]));
  draft.maxScore = '14.4';
  expectInvalid(draft, 'groups[1].displayOrder');
  draft.groups[1].displayOrder = '12';
  assert.deepEqual(model.prepareForm(draft, false).errors, {});
  for (const order of ['2', '-1', '0', '2.5', '2e1', '2147483648']) {
    draft.groups[1].criteria[1].displayOrder = order;
    expectInvalid(draft, 'groups[1].criteria[1].displayOrder');
  }
  draft.groups[1].criteria[1].displayOrder = '3';
  draft.groups[1].criteria[1].criterionCode = ' G ';
  expectInvalid(draft, 'groups[1].criteria[1].criterionCode');
  draft.groups[1].criteria[1].criterionCode = 'B';
  expectInvalid(draft, 'groups[1].criteria[0].parentCriterionCode');
  draft.groups[1].criteria.pop();
  expectInvalid(draft, 'groups[1].criteria');
});

test('extra decimal places are rejected at each score field without changing the input', () => {
  for (const score of ['2.30', '2.35', '2,30', '2,35', '2.301']) {
    const draft = model.deriveForm(detail);
    draft.maxScore = score;
    draft.groups[0].maxScore = score;
    draft.groups[0].criteria[1].maxScore = score;
    draft.ratingThresholds.push(model.emptyRating(score, 'Tốt'));
    const before = structuredClone(draft);
    const { body, errors } = model.prepareForm(draft, false);
    assert.deepEqual(Object.keys(errors), [
      'maxScore', 'groups[0].maxScore', 'groups[0].criteria[1].maxScore', 'ratingThresholds[1].minScore',
    ], score);
    assert.equal(body, undefined);
    assert.deepEqual(draft, before);
  }
});

test('direct submit normalizes both separators and whole scores in range without relying on blur', () => {
  const draft = model.deriveForm(detail);
  draft.maxScore = '999,9';
  draft.groups[0].maxScore = '999.9';
  draft.groups[0].criteria[1].maxScore = '2';
  draft.ratingThresholds[0].minScore = '0';
  draft.ratingThresholds.push(model.emptyRating('2,3', 'Tốt'));
  const { body, errors } = model.prepareForm(draft, false);
  assert.deepEqual(errors, {});
  assert.equal(body.maxScore, '999.9');
  assert.equal(body.groups[0].maxScore, '999.9');
  assert.equal(body.groups[0].criteria[1].maxScore, '2.0');
  assert.deepEqual(body.ratingThresholds.map(row => row.minScore), ['0.0', '2.3']);
  for (const score of ['1000', '999.99', '2.', '.3', '2,3.4', '+2', ' 2', '2 ']) {
    draft.groups[0].criteria[1].maxScore = score;
    expectInvalid(draft, 'groups[0].criteria[1].maxScore');
  }
});

test('tenths add exactly across groups, each scoring cap fits, and row totals may exceed their group', () => {
  const draft = model.deriveForm(detail);
  draft.maxScore = '0,3';
  draft.groups[0].maxScore = '0.1';
  draft.groups[0].criteria[1].maxScore = '0.1';
  draft.groups[0].criteria.push({ ...draft.groups[0].criteria[1], criterionCode: 'B', displayOrder: '5' });
  draft.groups.push({ ...structuredClone(draft.groups[0]), displayOrder: '11', maxScore: '0.2' });
  assert.deepEqual(model.prepareForm(draft, true).errors, {});
  draft.maxScore = '0.4';
  expectInvalid(draft, 'maxScore');
  draft.maxScore = '0.3';
  for (const score of ['-1', '0.001', '0.2', '1e-2', '']) {
    draft.groups[0].criteria[1].maxScore = score;
    expectInvalid(draft, 'groups[0].criteria[1].maxScore');
  }
  draft.groups[1].maxScore = '1000';
  expectInvalid(draft, 'groups[1].maxScore');
});

test('a malformed zero threshold points to its field before checking for missing zero or duplicates', () => {
  const draft = model.deriveForm(detail);
  draft.ratingThresholds[0].minScore = '0.00';
  const invalid = model.prepareForm(draft, true);
  assert.equal(invalid.body, undefined);
  assert.deepEqual(Object.keys(invalid.errors), ['ratingThresholds[0].minScore']);
  draft.ratingThresholds.push(model.emptyRating('0,00', 'Tốt'));
  const { errors } = model.prepareForm(draft, true);
  assert.deepEqual(Object.keys(errors), ['ratingThresholds[0].minScore', 'ratingThresholds[1].minScore']);
  assert.equal(errors['ratingThresholds[1].minScore'], errors['ratingThresholds[0].minScore']);
});

test('rating thresholds require numeric uniqueness and zero, can equal the cap and keep their indexes', () => {
  const draft = model.deriveForm(detail);
  draft.ratingThresholds.unshift({ minScore: '7,2', label: 'Tốt' });
  assert.equal(model.prepareForm(draft, true).body.ratingThresholds[0].minScore, '7.2');
  draft.ratingThresholds[0].minScore = '7.3';
  expectInvalid(draft, 'ratingThresholds[0].minScore');
  draft.ratingThresholds[0].minScore = '0';
  expectInvalid(draft, 'ratingThresholds[1].minScore');
  draft.ratingThresholds = [{ minScore: '1', label: 'Đạt' }];
  expectInvalid(draft, 'ratingThresholds');
});

const path = '/api/ctsv/drl/quan-ly/bieu-mau';

test('listing encodes an exact code without injecting query params, keeps paging and allows cancellation', async () => {
  const requests = [];
  const signal = new AbortController().signal;
  const empty = {
    items: [], page: { number: 2, size: 20, totalPages: 0, totalElements: 0 },
    allowedActions: ['create'], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
  };
  const client = {
    request: async (url, options) => {
      requests.push([new URL(url, 'https://ctsv.test'), options]);
      return Response.json(empty);
    },
  };
  assert.deepEqual(await api.listForms(client, ' RL &page=99 ', 2, signal), empty);
  await api.listForms(client, '  ', 2, signal);
  const [[url, options], [unfiltered]] = requests;
  assert.equal(options.method, 'GET');
  assert.equal(options.signal, signal);
  assert.equal(url.pathname, path);
  assert.deepEqual([...url.searchParams.getAll('page')], ['2']);
  assert.equal(url.searchParams.get('size'), '20');
  assert.equal(url.searchParams.get('formCode'), 'RL &page=99');
  assert.equal(unfiltered.searchParams.has('formCode'), false);
});

test('detail requests use an exact bigint ID and reject results for a different selection', async () => {
  const signal = new AbortController().signal;
  const urls = [];
  const client = {
    request: async (url, options) => {
      urls.push(url);
      assert.equal(options.signal, signal);
      return Response.json(detail);
    },
  };
  assert.deepEqual(await api.getForm(client, '9007199254740993', signal), detail);
  await assert.rejects(api.getForm(client, '9007199254740992', signal));
  await assert.rejects(api.getForm(client, '../2', signal));
  assert.deepEqual(urls, [path + '/9007199254740993', path + '/9007199254740992']);
});

const key = 'f33fcd78-f6ac-4752-b8d8-8575ede20999';
const created = { formVersionId: '41', formCode: 'RL', formVersion: 1, baseFormVersionId: null };
const derived = { formVersionId: '53', formCode: 'RL', formVersion: 3, baseFormVersionId: '41' };

function accepted(receipt, replay = false, location = path + '/' + receipt.formVersionId) {
  return Response.json(receipt, {
    status: 201, headers: { Location: location, 'Idempotency-Replayed': String(replay) },
  });
}

test('create and derive send exact snapshots and the supplied key once, without an update precondition', async () => {
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url, ...options });
      return requests.length === 1 ? accepted(created) : accepted(derived, true);
    },
  };
  const draft = model.deriveForm(detail);
  const createBody = model.prepareForm(draft, false).body;
  const deriveBody = model.prepareForm(draft, true).body;
  assert.deepEqual(await api.saveForm(client, null, key, createBody), created);
  assert.deepEqual(await api.saveForm(client, '41', key, deriveBody), derived);
  assert.deepEqual(requests.map(row => row.url), [path, path + '/41/phien-ban']);
  assert.deepEqual(requests.map(row => JSON.parse(row.body)), [createBody, deriveBody]);
  for (const { method, headers } of requests) {
    assert.equal(method, 'POST');
    assert.equal(headers['Content-Type'], 'application/json');
    assert.equal(headers['Idempotency-Key'], key);
    assert.equal(headers['If-Match'], undefined);
  }
});

test('do not navigate on a missing or inconsistent receipt after a successful HTTP response', async () => {
  const draft = model.deriveForm(detail);
  const body = model.prepareForm(draft, true).body;
  for (const response of [
    Response.json(derived),
    accepted({}),
    accepted({ ...derived, formVersionId: 53 }),
    accepted({ ...derived, formVersionId: '41' }),
    accepted({ ...derived, formVersionId: '9223372036854775808' }),
    accepted({ ...derived, formVersion: 1 }),
    accepted({ ...derived, formVersion: '3' }),
    accepted({ ...derived, formCode: '' }),
    accepted({ ...derived, baseFormVersionId: '42' }),
    accepted(derived, true, path + '/54'),
    Response.json(derived, { status: 201, headers: { 'Idempotency-Replayed': 'false' } }),
    Response.json(derived, { status: 201, headers: { Location: path + '/53' } }),
    Response.json(derived, { status: 201, headers: { Location: path + '/53', 'Idempotency-Replayed': 'yes' } }),
    Response.json(null, { status: 201, headers: { Location: path + '/53', 'Idempotency-Replayed': 'false' } }),
  ]) {
    await assert.rejects(
      api.saveForm({ request: async () => response }, '41', key, body),
      { name: 'Error', message: 'Chưa xác minh được biên nhận tạo biểu mẫu.' },
    );
  }
  const createBody = model.prepareForm(draft, false).body;
  for (const receipt of [{ ...created, formCode: 'ZZ' }, { ...created, formVersion: 2 }]) {
    await assert.rejects(
      api.saveForm({ request: async () => accepted(receipt) }, null, key, createBody),
      { name: 'Error', message: 'Chưa xác minh được biên nhận tạo biểu mẫu.' },
    );
  }
});

test('partial read responses reject into the retry path before showing actions or an incomplete tree', async () => {
  const signal = new AbortController().signal;
  const response = value => ({ request: async () => Response.json(value) });
  await assert.rejects(api.listForms(response({ items: [] }), '', 0, signal));
  const partial = { ...detail, groups: [{ ...detail.groups[0], criteria: null }] };
  await assert.rejects(api.getForm(response(partial), detail.formVersionId, signal));
  await assert.rejects(api.getForm(response({ ...detail, title: undefined }), detail.formVersionId, signal));
  await assert.rejects(api.getForm(response({ ...detail, ratingThresholds: [{ minScore: '0.0' }] }), detail.formVersionId, signal));
  for (const key of ['name', 'groupId', 'displayOrder']) {
    const incomplete = structuredClone(detail);
    delete incomplete.groups[0][key];
    await assert.rejects(api.getForm(response(incomplete), detail.formVersionId, signal), 'missing group.' + key);
  }
  for (const key of ['maxScore', 'outlineLabel', 'displayOrder', 'criterionCode', 'content']) {
    const incomplete = structuredClone(detail);
    delete incomplete.groups[0].criteria[1][key];
    await assert.rejects(api.getForm(response(incomplete), detail.formVersionId, signal), 'missing criterion.' + key);
  }
  const invalidId = structuredClone(detail);
  invalidId.groups[0].criteria[0].criterionId = '0';
  await assert.rejects(api.getForm(response(invalidId), detail.formVersionId, signal));
  const missingParent = structuredClone(detail);
  missingParent.groups[0].criteria[0].parentCriterionId = '1000';
  await assert.rejects(api.getForm(response(missingParent), detail.formVersionId, signal));
  await assert.rejects(api.getForm(response({ ...detail, allowedActions: 'adjust' }), detail.formVersionId, signal));
  await assert.rejects(api.getForm(response({ ...detail, ratingThresholds: null }), detail.formVersionId, signal));
});
