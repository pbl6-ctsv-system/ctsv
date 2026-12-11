import test from 'node:test';
import assert from 'node:assert/strict';
import { buildPageRange } from '../src/shared/ui/kit/paginationRange.ts';

test('buildPageRange handles 0..5 pages without ellipsis and clamps out-of-range current', () => {
  assert.deepEqual(buildPageRange(0, 0), [0]);
  assert.deepEqual(buildPageRange(-3, 1), [0]);
  assert.deepEqual(buildPageRange(2, 5), [0, 1, 2, 3, 4]);
  assert.deepEqual(buildPageRange(99, 4), [0, 1, 2, 3]);
});

test('buildPageRange avoids single-page ellipsis and places start/end ellipses symmetrically', () => {
  assert.deepEqual(buildPageRange(0, 10), [0, 1, 'ellipsis-end', 9]);
  assert.deepEqual(buildPageRange(2, 10), [0, 1, 2, 3, 'ellipsis-end', 9]);
  assert.deepEqual(buildPageRange(3, 10), [0, 1, 2, 3, 4, 'ellipsis-end', 9]);
  assert.deepEqual(buildPageRange(4, 10), [0, 'ellipsis-start', 3, 4, 5, 'ellipsis-end', 9]);
  assert.deepEqual(buildPageRange(6, 10), [0, 'ellipsis-start', 5, 6, 7, 8, 9]);
  assert.deepEqual(buildPageRange(9, 10), [0, 'ellipsis-start', 8, 9]);
});
