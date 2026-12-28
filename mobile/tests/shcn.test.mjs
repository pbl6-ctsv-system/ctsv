import {test} from 'node:test';
import assert from 'node:assert/strict';
import {schedule} from '../src/shcn/schedule.ts';

const meeting={
  lichHopId:'7',tenDot:'Sinh hoạt đầu kỳ',maHocKy:'2610',tenHocKy:'Học kỳ 1',namHoc:'2026–2027',
  trangThaiDot:'DA_PHAT_HANH',maLop:'L1',tenLop:'Lớp 1',tenGiaoVien:'GVCN A',hinhThuc:'OFFLINE',
  ngayHop:'2026-12-20',tietDau:11,tietCuoi:12,phongHienThi:'F101',laLopTruong:false,
  loaiHienThiGvcn:null,cheDoBanGiao:false,duocKyBienBan:false,
};
const page={items:[meeting],page:0,size:25,totalElements:1,thongBao:null};
const reader=value=>({get:async()=>value});

test('SHCN requests only the caller’s published schedule, preserving semester and pagination',async()=>{
  const online={...meeting,laLopTruong:true,hinhThuc:'ONLINE',phongHienThi:'Trực tuyến / Ms Teams'};
  const result=await schedule({get:async path=>{
    assert.equal(path,'/api/shcn/lich-cua-toi?page=1&size=25&maHocKy=2610');
    return {...page,page:1,totalElements:26,items:[online]};
  }},'2610',1);
  assert.equal(result.items[0].laLopTruong,true);
  assert.equal(result.items[0].phongHienThi,'Trực tuyến / Ms Teams');
  assert.equal(result.totalElements,26);
  assert.equal((await schedule(reader(page),'',0)).items[0].ngayHop,'2026-12-20');
});

test('SHCN distinguishes empty and removed pages from denied access',async()=>{
  const empty={...page,items:[],page:1,totalElements:0};
  assert.deepEqual((await schedule(reader(empty),'',1)).items,[]);
  await assert.rejects(schedule({get:async()=>{throw {status:403}}},'',0),{status:403});
});

test('SHCN discards a whole response containing staff, draft or wrong-semester information',async()=>{
  for(const change of [{loaiHienThiGvcn:'DANG_PHU_TRACH'},{cheDoBanGiao:true},{duocKyBienBan:true},
    {trangThaiDot:'DA_DUYET_KY'},{maHocKy:'2620'},{ngayHop:'2026-02-29'},{tietCuoi:9},{tenDot:null}]){
    await assert.rejects(schedule(reader({...page,items:[{...meeting,...change}]}),'2610',0),/INVALID_SCHEDULE/);
  }
});

test('SHCN rejects inconsistent totals, duplicate IDs, stale pages and invalid filters',async()=>{
  for(const change of [{items:[meeting,meeting],totalElements:2},{page:1},{size:10},{totalElements:0},{items:null}]){
    await assert.rejects(schedule(reader({...page,...change}),'',0),/INVALID_SCHEDULE/);
  }
  for(const [term,n] of [['26 10',0],['x'.repeat(33),0],['',-1],['',4001]]){
    await assert.rejects(schedule(reader(page),term,n),/INVALID_FILTER/);
  }
});
