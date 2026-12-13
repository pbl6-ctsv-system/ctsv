import test from 'node:test';import assert from 'node:assert/strict';
import * as nav from '../src/features/hocbong/api/grouped-navigation.mjs';
test('HBSCREEN-N01 a validated round opens one screen; old run links retain their run',()=>{
 assert.equal(nav.groupedLocation('?hocKyId=7&dotXetId=21').screen,'overview');
 assert.equal(nav.groupedLocation('?hocKyId=7&dotXetId=21&manHinh=pham-vi-cau-hinh').screen,'pham-vi-cau-hinh');
 assert.equal(nav.groupedLocation('?hocKyNguonId=7&dotXetId=21&lanXetId=9').screen,'chay-xet');
});
test('HBSCREEN-N02 invalid/duplicate screens or orphan run IDs are rejected',()=>{
 for(const q of ['?manHinh=quy-nhom','?dotXetId=21&manHinh=other','?dotXetId=21&manHinh=quy-nhom&manHinh=chay-xet','?dotXetId=21&lanXetId=01','?lanXetId=9'])assert.notEqual(nav.groupedLocation(q).error,'',q);
});
test('HBSCREEN-N03 navigation retains Foundation IDs, clears run on overview and preserves exact runs',()=>{
 const base='?hocKyNguonId=9007199254740993&dotXetId=21&lanXetId=9';
 const q=new URLSearchParams(nav.roundScreenSearch(base,'quy-nhom'));assert.equal(q.get('hocKyId'),'9007199254740993');assert.equal(q.get('dotXetId'),'21');assert.equal(q.get('lanXetId'),null);assert.equal(q.get('manHinh'),'quy-nhom');
 const run=new URLSearchParams(nav.roundScreenSearch(base,'chay-xet','9223372036854775807'));assert.equal(run.get('lanXetId'),'9223372036854775807');assert.equal(run.get('manHinh'),'chay-xet');
 const overview=new URLSearchParams(nav.roundScreenSearch(base,'overview'));assert.equal(overview.get('manHinh'),null);assert.equal(overview.get('lanXetId'),null);
 assert.throws(()=>nav.roundScreenSearch('?dotXetId=21','wrong'));
});
test('HBREMOVE-N01 removed data screen is absent and old links return to the same round overview',()=>{
 assert(!Object.hasOwn(nav.roundScreens,'du-lieu-sinh-vien'));
 const old=nav.groupedLocation('?hocKyId=7&dotXetId=21&manHinh=du-lieu-sinh-vien');assert.equal(old.error,'');assert.equal(old.screen,'overview');assert.equal(old.roundId,'21');assert.equal(old.semesterId,'7');
 assert.throws(()=>nav.roundScreenSearch('?hocKyId=7&dotXetId=21','du-lieu-sinh-vien'));
});
test('HBREMOVE-N02 removed screen links retain ID/duplicate validation',()=>{
 for(const q of ['?hocKyId=07&dotXetId=21&manHinh=du-lieu-sinh-vien','?dotXetId=21&manHinh=du-lieu-sinh-vien&manHinh=quy-nhom','?manHinh=du-lieu-sinh-vien'])assert.notEqual(nav.groupedLocation(q).error,'',q);
});
test('HB063-N01 export screen retains the exact run in both directions',()=>{
 const base='?hocKyId=7&dotXetId=21&manHinh=chay-xet&lanXetId=9';
 const next=nav.roundScreenSearch(base,'xuat-truoc-hoi-dong','9');assert.equal(nav.groupedLocation(next).screen,'xuat-truoc-hoi-dong');assert.equal(new URLSearchParams(next).get('lanXetId'),'9');assert.equal(new URLSearchParams(nav.roundScreenSearch(next,'chay-xet','9')).get('lanXetId'),'9');assert.equal(new URLSearchParams(nav.roundScreenSearch(next,'overview')).get('lanXetId'),null);
});

test('HB083-N01 Council URL keeps exact run and existing round breadcrumbs',()=>{const q=nav.roundScreenSearch('?hocKyId=7&dotXetId=21','ket-qua-hoi-dong','9');assert.equal(nav.groupedLocation(q).screen,'ket-qua-hoi-dong');assert.equal(new URLSearchParams(q).get('lanXetId'),'9');});
