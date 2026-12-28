import assert from 'node:assert/strict'
import {session,send,check,json,logoutAll} from './demo-https.mjs'
import {checkShcnAccess} from './d6-shcn.mjs'

assert.equal(process.env.D7_TARGET,'d7solo')
try {
  const {head}=await checkShcnAccess({send,session,json,check})
  const path='/api/shcn/khoa/phan-cong'
  const assignments=json(await send(path+'?maKhoa=D4DV01&namHoc=2026-2027','GET',head))
  assert.equal(assignments.totalElements,1)
  const prior=json(await send(path+'/'+assignments.items[0].id,'GET',head))
  assert(prior.maKhoa==='D4DV01' && prior.cacPhanCong.length===1)
  assert(prior.cacPhanCong[0].maLop==='D4LOP01' && prior.cacPhanCong[0].maGiaoVien==='D4CB01')
  console.log('Restored SHCN assignment OK')
} finally {
  await logoutAll()
}
