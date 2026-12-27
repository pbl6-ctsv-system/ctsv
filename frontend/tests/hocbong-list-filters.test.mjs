import test from 'node:test';
import assert from 'node:assert/strict';
import {listFilterParams} from '../src/features/hocbong/api/list-filters.mjs';

test('optional filters omit empty values, trim search and preserve literal special characters',()=>{
 assert.equal(listFilterParams().toString(),'');
 const p=listFilterParams({academicYear:'2026-2027',state:'completed',q:'  A&B + 100%  ',entryType:'adjustment'});
 assert.equal(p.get('academicYear'),'2026-2027');assert.equal(p.get('state'),'completed');
 assert.equal(p.get('q'),'A&B + 100%');assert.equal(p.get('entryType'),'adjustment');
 assert.equal(new URLSearchParams(p.toString()).get('q'),'A&B + 100%');
 assert.equal(listFilterParams({q:'   '}).has('q'),false);
});
test('invalid years and fabricated signing or ledger states are rejected before requests',()=>{
 for(const academicYear of ['2026','2026-2028','0000-0001','2026/2027'])assert.throws(()=>listFilterParams({academicYear}));
 for(const state of ['published','signed','<script>'])assert.throws(()=>listFilterParams({state}));
 assert.throws(()=>listFilterParams({entryType:'pending'}));assert.throws(()=>listFilterParams({q:'a'.repeat(201)}));
 for(const state of ['unprepared','waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed','stopped'])assert.equal(listFilterParams({state}).get('state'),state);
});
