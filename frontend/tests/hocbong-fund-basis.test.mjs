import test from 'node:test';import assert from 'node:assert/strict';
import {fundBasisDescription} from '../src/features/hocbong/api/data-presentation.mjs';
test('HBFUNDVIEW-N01 source text and synthetic JSON keep human descriptions without mutating evidence',()=>{
 assert.equal(fundBasisDescription('SYN nguồn số dư'),'SYN nguồn số dư');
 const value='{"kind":"SYNTHETIC","marker":"SYN-private","note":"Chưa phải quyết toán\\/Hội đồng thực tế."}';
 assert.equal(fundBasisDescription(value),'Dữ liệu mô phỏng. Chưa phải quyết toán/Hội đồng thực tế.');
 assert.equal(JSON.parse(value).marker,'SYN-private');
 assert.equal(fundBasisDescription('{"note":"Căn cứ nguồn đã xác nhận"}'),'Căn cứ nguồn đã xác nhận');
});
test('HBFUNDVIEW-N02 missing or unsupported structured basis has a readable fallback',()=>{
 assert.equal(fundBasisDescription(null),'Nguồn chưa cung cấp mô tả căn cứ.');
 for(const value of ['{}','[]','{"note":42}','{"note":" "}','{broken'])assert.equal(fundBasisDescription(value),'Căn cứ đã được lưu nhưng chưa có mô tả đọc được.');
});
