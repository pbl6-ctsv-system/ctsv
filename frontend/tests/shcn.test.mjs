import test from 'node:test';
import assert from 'node:assert/strict';
import {saveBody,createBody,matchingContent,vietnamInput,inheritedStatuses,statusLabels,statusTones,submitReadiness,yearOptions,listActionLabel} from '../src/features/shcn/model/draft.mjs';
import {visibleNavigation,resolveRoute} from '../src/app/navigation/modules.mjs';
const cls=code=>({id:code,maLop:code,coTheChon:true});
const row=code=>({id:code,maLop:code,maGiaoVien:'GV1',ghiChu:null,lopHienTai:cls(code),giangVienHienTai:{coTheChon:true}});
const draft={version:'AAAAAAAAAAE=',trangThai:'NHAP',hieuLucTu:'2026-08-01T00:00:00+07:00',hieuLucDen:null,lyDoDieuChinh:null,cacPhanCong:[row('001'),row('002')],lopChuaPhanCong:[]};
const faculty={duocLapNhap:true,duocGuiChuyenVien:true,soLopHoatDong:2};
test('save sends the complete working copy and only writable fields',()=>{
 const body=saveBody(draft);assert.deepEqual(Object.keys(body).sort(),['cacPhanCong','expectedVersion','lyDoDieuChinh']);
 assert.equal(body.cacPhanCong.length,2);assert.deepEqual(body.cacPhanCong[0],{maLop:'001',maGiaoVien:'GV1',ghiChu:null});assert.equal(body.expectedVersion,draft.version);
});
test('save rejects duplicates and limits but allows one teacher for several classes and empty drafts',()=>{
 assert.throws(()=>saveBody({...draft,cacPhanCong:[row('001'),row('001')]}));assert.throws(()=>saveBody({...draft,lyDoDieuChinh:'x'.repeat(4001)}));
 assert.throws(()=>saveBody({...draft,cacPhanCong:[{...row('001'),ghiChu:'x'.repeat(4001)}]}));assert.throws(()=>saveBody({...draft,cacPhanCong:Array.from({length:2001},(_,i)=>row(String(i)))}));
 assert.equal(saveBody(draft).cacPhanCong.length,2);assert.deepEqual(saveBody({...draft,cacPhanCong:[]}).cacPhanCong,[]);
});
test('reconciliation ignores server fields and row order while preserving editable content',()=>{
 assert(matchingContent(draft,{...draft,hieuLucTu:'2027-01-01T00:00:00Z',version:'different',cacPhanCong:[...draft.cacPhanCong].reverse()}));
 assert(!matchingContent(draft,{...draft,cacPhanCong:[{...row('001'),maGiaoVien:'GV2'},row('002')]}));assert.equal(vietnamInput('2026-07-31T17:00:00Z'),'2026-08-01T00:00:00');
});
test('v2 has exactly three states, consistent badge tones and locked inheritance sources',()=>{
 assert.deepEqual(Object.keys(statusLabels),['NHAP','DA_GUI_CHUYEN_VIEN','DA_THAY_THE']);assert.deepEqual([...inheritedStatuses],['DA_GUI_CHUYEN_VIEN','DA_THAY_THE']);
 assert.deepEqual(statusTones,{NHAP:'neutral',DA_GUI_CHUYEN_VIEN:'success',DA_THAY_THE:'history'});assert.equal(listActionLabel(draft,faculty),'Chỉnh sửa');assert.equal(listActionLabel({...draft,trangThai:'DA_GUI_CHUYEN_VIEN'},faculty),'Xem chi tiết');
});
test('create accepts configured years and same-year inheritance with no client version/dates',()=>{
 for(const source of [null,'9'])assert.deepEqual(createBody('K','2026-2027',source,'',['2026-2027']),{maKhoa:'K',namHoc:'2026-2027',maDanhSachTruoc:source,lyDoDieuChinh:null});
 assert.throws(()=>createBody('K','invented',null,'',['2026-2027']));assert.throws(()=>createBody('K','2026-2027',null,'x'.repeat(4001),['2026-2027']));
 assert.deepEqual(yearOptions(['2025-2026','2026-2027','2025-2026']),['2026-2027','2025-2026']);assert.deepEqual(yearOptions([]),[]);
});
test('submit requires independent permission, a saved draft and complete valid coverage',()=>{
 assert(submitReadiness(draft,draft,faculty,false).ready);assert.match(submitReadiness(draft,draft,faculty,true).blockingReason,/Lưu nháp/);
 assert(!submitReadiness(draft,draft,{...faculty,duocGuiChuyenVien:false},false).ready);assert(submitReadiness(draft,draft,{...faculty,duocLapNhap:false},false).ready);
 assert(!submitReadiness({...draft,trangThai:'DA_THAY_THE'},draft,faculty,false).ready);
});
test('submit rejects missing, extra, duplicate and invalid assignments even if counts match',()=>{
 const missing={...draft,cacPhanCong:[row('001')],lopChuaPhanCong:[cls('002')]};assert.equal(submitReadiness(missing,missing,faculty,false).missingCount,1);
 for(const invalid of [[row('001'),row('001')],[row('001'),{...row('002'),giangVienHienTai:null}],[row('001'),row('002'),row('OLD')]])assert(!submitReadiness({...draft,cacPhanCong:invalid},draft,faculty,false).ready);
 const empty={...draft,cacPhanCong:[]};assert(!submitReadiness(empty,empty,{...faculty,soLopHoatDong:0},false).ready);
});
test('missing classes use the complete server snapshot rather than a displayed page',()=>{
 const full={...draft,lopChuaPhanCong:[cls('003')]};const result=submitReadiness(full,full,{...faculty,soLopHoatDong:3},false);
 assert.equal(result.requiredCount,3);assert.equal(result.missingCount,1);assert.deepEqual(result.missingCodes,['003']);
});
test('a refreshed faculty count blocks sending an outdated detail snapshot',()=>{
 const result=submitReadiness(draft,draft,{...faculty,soLopHoatDong:3},false);
 assert.equal(result.ready,false);assert.equal(result.requiredCount,3);assert.equal(result.missingCount,1);
});
test('menu and direct route both require verified faculty scope',()=>{
 const deny={student:false,mghpSpecialist:false,ctsvRoleAdmin:false};assert.equal(resolveRoute('/shcn/phan-cong-gvcn',[{code:'shcn.phanCongKhoa.prepare',active:true}],deny).kind,'denied');
 const allow={...deny,shcnFacultyRead:true};assert(visibleNavigation([],allow).some(v=>v.id==='shcn-assignments'));assert.equal(resolveRoute('/shcn/phan-cong-gvcn',[],allow).kind,'page');
});
