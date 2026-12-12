import test from 'node:test';
import assert from 'node:assert/strict';
import {preparationSummary} from '../src/features/hocbong/api/preparation.mjs';
import {round} from './fixtures/hocbong-grouped.mjs';
import {list,version,roundTag} from './fixtures/hocbong-funds.mjs';
const observed=value=>({status:'current',value}),none={status:'not-read',value:null};
const funds=()=>({...list,groups:list.groups.map(g=>({...g,fund:{...g.fund,current:structuredClone(version)}}))});
const summarize=(fund=none,r=round,tag=roundTag)=>preparationSummary(r,tag,fund);

test('HB038-U01 fund overview does not invent data checks or run capability',()=>{const s=summarize();assert.equal(s.funds.status,'not-read');assert(!Object.hasOwn(s,'data'));assert(!Object.hasOwn(s,'canStart'));});
test('HB038-U04 fund metadata requires all groups and source opening, missing is not zero',()=>{const f=funds();f.groups[0].fund.sourceOpeningBalance=null;assert.equal(summarize(observed(f)).funds.status,'missing');f.groups[0].fund.sourceOpeningBalance='0';f.groups[0].fund.current=null;const s=summarize(observed(f));assert.equal(s.funds.status,'unconfirmed');assert.equal(s.funds.unconfirmedCount,1);});
test('HB038-U05 negative budget is not a new business block',()=>{const f=funds(),g=f.groups[0];g.fund.sourceOpeningBalance=g.fund.current.openingBalance=g.fund.current.basis.openingBalance='-3000000';g.fund.current.budget='-599999.99012345688';assert.equal(summarize(observed(f)).funds.status,'stored');});
test('HB038-U06 changed opening/programme basis needs review without changing history',()=>{const f=funds();f.groups[0].fund.sourceOpeningBalance='1000001';assert.equal(summarize(observed(f)).funds.status,'changed');f.groups[0].fund.sourceOpeningBalance=version.openingBalance;f.groups[0].fund.current.basis.programmeIds=['499'];assert.equal(summarize(observed(f)).funds.status,'changed');assert.deepEqual(f.groups[0].fund.current.basis.programmeIds,['499']);});
test('HB038-U07 opening comparison remains exact beyond JS precision',()=>{const f=funds(),g=f.groups[0];g.fund.sourceOpeningBalance='9007199254740993.123456789';g.fund.current.openingBalance='9007199254740993.123456788';assert.equal(summarize(observed(f)).funds.status,'changed');g.fund.current.openingBalance=g.fund.sourceOpeningBalance;assert.equal(summarize(observed(f)).funds.status,'stored');});
test('HB038-U08 unknown/error/pending funds never retain stored success',()=>{for(const status of ['unknown','error','loading','blocked'])assert.equal(summarize({status,value:funds()}).funds.status,status);});
test('HB038-U09 fund observations from another context are never adopted',()=>{assert.equal(summarize(observed(funds()),round,'"new-context"').funds.status,'not-read');});
test('HB038-U10 incomplete/mismatched metadata cannot look like all groups have funds',()=>{const f=funds();f.groups=[];assert.equal(summarize(observed(f)).funds.status,'error');const g=funds();g.groups[0].fund.groupId='999';assert.equal(summarize(observed(g)).funds.status,'error');});
test('HB038-U11 multiple groups remain distinct; one missing version is not all prepared',()=>{const f=funds(),g=structuredClone(f.groups[0]);g.group.groupId='402';g.group.programmes=[{...g.group.programmes[0],id:'503'}];g.fund={...g.fund,rootId:'999',groupId:'402',current:null};f.groups.push(g);const r=structuredClone(round);r.scope.groups.push(g.group);const s=summarize(observed(f),r);assert.equal(s.funds.storedCount,1);assert.equal(s.funds.totalCount,2);assert.equal(s.funds.unconfirmedCount,1);});
test('HB038-U14 stale fund context stays blocked until root is reloaded',()=>{const s=summarize({status:'blocked',value:funds()});assert.equal(s.funds.status,'blocked');assert.equal(s.funds.storedCount,0);});

test('NCTDT membership revision keeps fund stale when programme IDs return to the old set',()=>{
 const changed={...round,scope:{...round.scope,groups:round.scope.groups.map(g=>({...g,membershipRevision:3,currentMembershipRevision:3}))}};
 const data={...list,groups:list.groups.map(g=>({...g,group:changed.scope.groups[0],fund:{...g.fund,current:version}}))};
 assert.equal(preparationSummary(changed,roundTag,observed(data)).funds.status,'changed');
});
