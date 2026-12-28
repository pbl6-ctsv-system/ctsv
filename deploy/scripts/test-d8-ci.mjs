// Static release policy. The runner itself must still execute the workflows.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {test} from 'node:test'

for (const repo of ['ctsv','daotao']) {
  test(repo+' CI gates before image build',()=>{
    const file=new URL('../../../'+repo+'/.github/workflows/ci.yml',import.meta.url)
    const yaml=readFileSync(file,'utf8')
    assert.match(yaml,/permissions:\s+contents: read\s+jobs:/)
    assert.doesNotMatch(yaml,/pull_request_target|write-all|:\s*write\b|secrets\.|docker (push|login)|--push|self-hosted|continue-on-error|skipTests|test\.skip/)
    const uses=yaml.match(/uses: .+/g)
    assert(uses.length>=2 && uses.every(line=>/^uses: actions\/[a-z-]+@[a-f0-9]{40}$/.test(line)))
    assert.match(yaml,/persist-credentials: false/)
    const gates=['bash mvnw -B -ntp test','failIfNoTests=true']
    if(repo==='ctsv'){
      gates.push('npm run build','npm run typecheck','test-contexts.ps1 -CtsvOnly','test-compose.ps1','test-d5-build.mjs','bash deploy/scripts/test-runtime.sh')
      const steps=yaml.split(/^      - /m)
      for(const directory of ['frontend','mobile']){
        const step=steps.find(s=>s.includes('working-directory: '+directory))
        assert.match(step,/npm ci [^\n]*\n\s+npm test\s/)
      }
      assert.match(yaml,/test-compose\.ps1\s+exit 0/)
    }
    const build=yaml.indexOf('docker build --platform linux/amd64')
    for(const gate of gates)assert(yaml.includes(gate) && yaml.indexOf(gate)<build,gate)
    assert.equal(yaml.match(/docker build --platform linux\/amd64/g).length,repo==='ctsv'?2:1)
  })
}
