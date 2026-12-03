import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/shared/api/ApiClient.ts';
test('Header helper không phân biệt hoa thường, UUID đúng v4, reason trim 5..500', () => {
  assert.equal(typeof api.readHeader, 'function');
  assert.equal(api.readHeader({ ETag: '\"v1\"', 'Idempotency-Replayed':'true' }, 'etag'), '\"v1\"');
  assert.equal(api.readHeader(new Headers({ ETAG:'\"v2\"' }), 'ETag'), '\"v2\"');
  assert.match(api.createIdempotencyKey(), /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  assert.equal(api.validateReason('  abcde  '), '');
  assert.ok(api.validateReason(' abcd ')); assert.ok(api.validateReason('x'.repeat(501)));
});
