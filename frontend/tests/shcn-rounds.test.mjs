import test from 'node:test';
import assert from 'node:assert/strict';
import {roundInput,roundWritable,validateRound,sameRound,roundError} from '../src/features/shcn/model/round.mjs';
import {visibleNavigation,resolveRoute} from '../src/app/navigation/modules.mjs';
const input=()=>({maHocKy:'0010',tenDot:'Đợt thực hành',tietUuTienDau:11,tietUuTienCuoi:12,doiTuongApDung:[{loaiDoiTuong:'KHOA_HOC',maDoiTuong:'2023',hinhThuc:'OFFLINE',tuNgay:'2026-12-01',denNgay:'2026-12-07'}]});

test('new round defaults to priority 11–12 and sends only approved configuration',()=>{assert.equal(roundInput(null).tietUuTienDau,11);assert.equal(roundInput(null).tietUuTienCuoi,12);assert.deepEqual(validateRound({...input(),id:'7',version:'v',hanChotDangKyLich:'old',maDanhSachPhanCongTongHop:'4'}),input());});
test('payload owns audience copies',()=>{const d=input(),out=roundInput(d);out.doiTuongApDung[0].hinhThuc='ONLINE';assert.equal(d.doiTuongApDung[0].hinhThuc,'OFFLINE');});
for(const patch of [{maHocKy:''},{tietUuTienDau:0},{tietUuTienCuoi:17},{tietUuTienDau:13},{tietUuTienDau:1.5},{tenDot:'   '}])test('invalid configuration '+JSON.stringify(patch),()=>assert.throws(()=>validateRound({...input(),...patch})));
test('priority accepts both boundaries',()=>assert.doesNotThrow(()=>validateRound({...input(),tietUuTienDau:1,tietUuTienCuoi:16})));
test('dirty detection tracks priority and audience changes',()=>{assert(sameRound(input(),input()));assert(!sameRound(input(),{...input(),tietUuTienCuoi:13}));});
test('only draft and returned rounds are writable, blocked while scheduling',()=>{for(const trangThai of ['NHAP','BI_TRA_LAI']){assert(roundWritable({trangThai}));assert(!roundWritable({trangThai,trangThaiXepLichTongHop:'DANG_XEP_LICH'}));}for(const trangThai of ['CHO_PHO_PHONG_DUYET_KY','DA_DUYET_KY','DA_PHAT_HANH','DA_HUY'])assert(!roundWritable({trangThai}));});
test('specific missing classes and scheduling guidance survive error formatting',()=>{assert.match(roundError({code:'SHCN_PHAN_CONG_THIEU_LOP',missingClasses:['L1','L2']}),/L1, L2/);assert.match(roundError({code:'SHCN_DANG_XEP_LICH'}),/vui lòng đợi/);});
test('Auth permission names alone do not expose rounds without verified global probe',()=>{assert.equal(resolveRoute('/shcn/dot-sinh-hoat',[{code:'shcn.dot.prepare',active:true}],null).kind,'denied');assert.equal(resolveRoute('/shcn/dot-sinh-hoat',[],{student:false,mghpSpecialist:true,ctsvRoleAdmin:true}).kind,'denied');});
test('verified round access uses same guard for menu and direct route, preserves faculty menu independently',()=>{const a={student:false,mghpSpecialist:false,ctsvRoleAdmin:false,shcnRoundRead:true};assert.equal(resolveRoute('/shcn/dot-sinh-hoat',[],a).entry.view,'rounds');assert.equal(resolveRoute('/shcn/phan-cong-gvcn',[],a).kind,'denied');assert.deepEqual(visibleNavigation([],{...a,shcnFacultyRead:true}).filter(v=>v.feature==='shcn').map(v=>v.id),['shcn-rounds','shcn-assignments']);});
