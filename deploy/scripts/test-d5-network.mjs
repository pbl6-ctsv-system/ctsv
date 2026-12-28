// DEP-053, DEP-056. Run on the Integration clients network with the public root mounted read-only.
import assert from 'node:assert/strict'
import { resolve4 } from 'node:dns/promises'
import { readFileSync } from 'node:fs'
import http from 'node:http'
import https from 'node:https'
import { connect } from 'node:net'
import test from 'node:test'

const host = 'ctsv.home.arpa'
const ca = readFileSync('/ca.crt')
const [address] = await resolve4('ctsv-web')
assert.deepEqual(await resolve4(host), [address], 'Docker DNS must resolve the demo alias to Caddy')

function request(path, transport = https) {
  return new Promise((resolve, reject) => {
    transport.get({ host, path, ca, agent: false, signal: AbortSignal.timeout(5000) }, res => {
      const certificate = res.socket.getPeerCertificate?.()
      res.resume()
      res.on('error', reject)
      res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, certificate }))
    }).on('error', reject)
  })
}

test('HTTPS trusts the demo root and names the DNS alias in SAN', async () => {
  const { status, headers, certificate } = await request('/')
  assert.equal(status, 200)
  assert.match(headers['content-type'], /^text\/html/)
  assert.ok(certificate.subjectaltname.split(', ').includes(`DNS:${host}`))
})

test('HTTP redirects to HTTPS preserving path and query', async () => {
  const path = '/login?probe=d5'
  const { status, headers } = await request(path, http)
  assert.equal(status, 308)
  assert.equal(headers.location, `https://${host}${path}`)
})

for (const prefix of ['/internal', '/actuator', '/api/dao-tao', '/api/internal', '/api/actuator']) {
  for (const path of [prefix, prefix + '/health']) {
    test(`Caddy hides ${path}`, async () => {
      const { status, headers } = await request(path)
      assert.equal(status, 404)
      assert.doesNotMatch(headers['content-type'] ?? '', /text\/html/)
    })
  }
}

for (const port of [1433, 8080, 9443, 2019]) {
  test(`Caddy refuses TCP port ${port}`, async () => {
    await assert.rejects(new Promise((resolve, reject) => {
      const socket = connect({ host: address, port })
      socket.setTimeout(3000, () => socket.destroy(new Error('TCP probe timed out')))
      socket.on('error', reject)
      socket.once('connect', () => {
        socket.destroy()
        resolve()
      })
    }), { code: 'ECONNREFUSED' })
  })
}

for (const name of ['sqlserver', 'ctsv-api', 'daotao-api']) {
  test(`Docker DNS hides ${name} from clients`, async () => {
    await assert.rejects(resolve4(name), { code: 'ENOTFOUND' })
  })
}

// Optional IPs come only from the active Integration containers via docker inspect.
for (const endpoint of process.argv.slice(2)) {
  assert.match(endpoint, /^172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}:(?:1433|8080|9443)$/)
  const [ip,port]=endpoint.split(':')
  test('clients cannot reach Integration backend '+ip+' port '+port, async ()=>{
    await assert.rejects(new Promise((resolve,reject)=>{
      const socket=connect({host:ip,port:Number(port)})
      socket.setTimeout(3000,()=>socket.destroy(Object.assign(new Error('timeout'),{code:'ETIMEDOUT'})))
      socket.on('error',reject)
      socket.once('connect',()=>{socket.destroy();resolve()})
    }), error=>['ETIMEDOUT','ECONNREFUSED','EHOSTUNREACH','ENETUNREACH'].includes(error.code))
  })
}
