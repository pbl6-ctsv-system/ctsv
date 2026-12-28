import {digest} from './demo-https.mjs'
import assert from 'node:assert/strict'

// Fixed operation for this one synthetic document, including after a lost acknowledgement.
export async function files({send,session,json,check,csrf,grant}){
  const specialist=await grant('MGHP')
  const root='/api/ctsv/mghp/quan-ly/tep/'
  const pdf=check(await send(root+'1/noi-dung','GET',specialist),200).body
  assert(digest(pdf)==='338fb25bdc9b491737175b9592603b0f697bf2af73ad4eb6978be021352b3588')
  const operation='1340984f-feb0-48d0-86a9-ebba07dc1d66'
  const headers={...specialist,...csrf,'content-type':'multipart/form-data; boundary=D6test','idempotency-key':operation}
  const post=data=>send(root+'van-ban','POST',headers,Buffer.concat([
    Buffer.from('--D6test\r\nContent-Disposition: form-data; name="file"; filename="D6.pdf"\r\nContent-Type: application/pdf\r\n\r\n'),
    data,Buffer.from('\r\n--D6test--\r\n')]))
  const first=await post(pdf)
  assert([201,200].includes(first.status),'upload status '+first.status)
  // Ignore the initial response body, then resolve the operation through the ledger.
  const status=json(await send(root+'luot-tai/'+operation,'GET',specialist))
  assert(JSON.stringify(status).includes(digest(pdf)))
  const conflict=check(await post(Buffer.concat([pdf,Buffer.from('\n')])),409)
  assert(conflict.body.includes('KEY_REUSED'))
  const retry=check(await post(pdf),200)
  assert.equal(retry.headers['idempotency-replayed'],'true')
  const location=retry.headers.location
  assert(location.startsWith(root) && location===first.headers.location)
  assert(digest(check(await send(location,'GET',specialist),200).body)===digest(pdf))
  const denied=check(await send(location,'GET',await session('D4SV01')),403)
  assert(!denied.body.includes('%PDF'))
  console.log('PDF',first.status,'ledger OK, conflict 409, replay 200, hash OK, student 403')
}
