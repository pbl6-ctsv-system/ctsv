import test from 'node:test';
import assert from 'node:assert/strict';
import {groupedLocation} from '../src/features/hocbong/api/grouped-navigation.mjs';
import {exactDecimal,dataDiagnostic} from '../src/features/hocbong/api/data-presentation.mjs';
test('HSI07-NAV01 legacy source URL retains same Foundation ID and round deep link',()=>{
 assert.deepEqual(groupedLocation('?hocKyNguonId=9007199254740993&dotXetId=21'),{semesterId:'9007199254740993',roundId:'21',screen:'overview',error:''});
 assert.equal(groupedLocation('?hocKyId=7&hocKyNguonId=7').error,'');
 for(const q of ['hocKyId=7&hocKyNguonId=8','hocKyId=7&hocKyId=8','hocKyNguonId=01','dotXetId=0'])assert.notEqual(groupedLocation('?'+q).error,'');
});
test('HSI07-DISPLAY01 exact decimal and zero remain distinct from missing',()=>{
 assert.equal(exactDecimal('30000000.123456789'),'30.000.000,123456789');assert.equal(exactDecimal('0'),'0');assert.equal(exactDecimal(null),'Thiếu dữ liệu');assert.equal(exactDecimal('9007199254740993.1234567890'),'9.007.199.254.740.993,1234567890');
});
test('HSI07-DISPLAY02 real diagnostic messages explain the source correction',()=>{
 assert.equal(dataDiagnostic('graduationEligible','MISSING_VALUE'),'Điều kiện tốt nghiệp: Thiếu dữ liệu');
 assert.match(dataDiagnostic('tuition','AMBIGUOUS_TUITION'),/nhiều dòng học phí/);assert.match(dataDiagnostic('programId','MISSING_PERIOD_PROGRAM'),/CTĐT.*kỳ xét/);assert.equal(dataDiagnostic('unexpected','UNKNOWN'),'Dữ liệu nguồn: Cần đối chiếu dữ liệu tại nguồn');
});
