import assert from 'node:assert/strict'

export async function hocbong({send,session,check,grant}){
  const student=await session('D4SV01')
  const staff=await session('D4CB03')
  const read=async(path,actor,status,media)=>{
    const accept=media?'application/vnd.ctsv.hocbong.'+media+'+json':'application/json'
    const response=await send('/api/ctsv/hoc-bong/'+path,'GET',{...actor,accept})
    console.log(path,response.status)
    check(response,status)
    assert(response.headers['content-type'].includes('json'))
    return JSON.parse(response.body)
  }
  const rounds='quan-ly/kkht/dot-xet'
  const groups='configured-groups-2'
  await read(rounds,staff,403,groups)
  await read(rounds,student,403,groups)
  await read('ca-nhan/tai-tro/ho-so',student,200,'sponsored-applications-1')
  await read('ca-nhan/tai-tro/ho-so',staff,403,'sponsored-applications-1')
  await read('ca-nhan/kkht/ket-qua-cong-bo',student,200,'awards-signing-1')
  const manager=await grant('HOC_BONG')
  await read('quan-ly/hoc-ky-nguon',manager,200)
  await read(rounds,manager,200,groups)
}
