import assert from 'node:assert/strict'
import {session,send,json,check,csrf,logoutAll} from './demo-https.mjs'

try {
  const head=await session('D4CB01')
  const headers={...head,...csrf,'content-type':'application/json'}
  const root='/api/shcn/khoa/phan-cong'
  const query='?maKhoa=D4DV01&namHoc=2026-2027'
  const list=json(await send(root+query,'GET',head))
  assert(list.totalElements<=1 && list.soLopHoatDong===1)
  const body={maKhoa:'D4DV01',namHoc:'2026-2027',maDanhSachTruoc:null,lyDoDieuChinh:null}
  const id=list.items[0]?.id??JSON.parse(check(await send(root,'POST',headers,JSON.stringify(body)),201).body).id
  const path=root+'/'+id
  const detail=json(await send(path,'GET',head))
  if(!detail.cacPhanCong.length){
    const edit={expectedVersion:detail.version,lyDoDieuChinh:null,
      cacPhanCong:[{maLop:'D4LOP01',maGiaoVien:'D4CB01',ghiChu:'D6 synthetic'}]}
    check(await send(path,'PUT',headers,JSON.stringify(edit)),200)
    check(await send(path,'PUT',headers,JSON.stringify(edit)),409)
  }
  const saved=json(await send(path,'GET',head))
  assert(saved.cacPhanCong.length===1 && JSON.stringify(saved.cacPhanCong).includes('D4CB01'))
  console.log('SHCN assignment verified',saved.trangThai)
}finally{await logoutAll()}
